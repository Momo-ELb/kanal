package be.elbejjati.filezz.app.ui.explorer

import be.elbejjati.filezz.app.util.tr
import be.elbejjati.filezz.app.util.trn

import android.app.Application
import be.elbejjati.filezz.app.data.ArchiveFormat
import be.elbejjati.filezz.app.data.Archives
import be.elbejjati.filezz.app.data.ArchiveEntry
import be.elbejjati.filezz.app.data.Categories
import be.elbejjati.filezz.app.data.Category
import be.elbejjati.filezz.app.data.Compression
import be.elbejjati.filezz.app.data.FileItem
import be.elbejjati.filezz.app.data.FileOps
import be.elbejjati.filezz.app.data.Kind
import be.elbejjati.filezz.app.data.TrashStore
import be.elbejjati.filezz.app.util.DeviceTrash
import be.elbejjati.filezz.app.util.Fmt
import be.elbejjati.filezz.app.util.MediaScan
import be.elbejjati.filezz.app.data.Kinds
import be.elbejjati.filezz.app.data.Origin
import be.elbejjati.filezz.app.data.PasswordNeededException
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.data.ConnRef
import be.elbejjati.filezz.app.data.ConnType
import be.elbejjati.filezz.app.data.RemoteFs
import be.elbejjati.filezz.app.data.Remotes
import be.elbejjati.filezz.app.data.SortBy
import be.elbejjati.filezz.app.data.Storage
import be.elbejjati.filezz.app.data.Volume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Ce que l'explorateur affiche : un dossier du téléphone, une catégorie, l'intérieur d'une archive
 * ou un dossier d'une connexion (partage SMB, serveur FTP / SFTP, WebDAV).
 */
sealed interface Source {
    data class Folder(val dir: File) : Source
    data class Cat(val category: Category) : Source
    data class Archive(val file: File, val inner: String = "") : Source
    /** [path] est relatif au dossier de départ de la connexion ("" : départ ; pour SMB, la liste des partages). */
    data class Remote(val connId: String, val path: String = "") : Source
}

/** Presse-papiers commun à tous les onglets et aux deux volets. */
object KClipboard {
    val clip = MutableStateFlow<Clip?>(null)
}

/** Prévient les autres onglets qu'un dossier a changé (copie, déplacement, suppression…). */
object FilesBus {
    val changed = MutableSharedFlow<Int>(extraBufferCapacity = 16)
}

/** Presse-papiers : éléments copiés (ou à déplacer) et leur provenance. [extractAll] : « Extraire vers… » d'une archive entière. */
data class Clip(
    val items: List<FileItem>,
    val source: Source,
    val move: Boolean,
    val fromName: String,
    val totalSize: Long,
    val extractAll: File? = null,
)

data class OpProgress(val label: String, val fraction: Float, val current: String)

enum class CrumbKind { VOLUME, FOLDER, ARCHIVE, NETWORK, SERVER }

data class Crumb(val label: String, val target: Source?, val kind: CrumbKind)

data class ExplorerUi(
    val source: Source,
    val items: List<FileItem> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val selection: Set<String> = emptySet(),
    val sortBy: SortBy = SortBy.NAME,
    val asc: Boolean = true,
    val grid: Boolean = false,
    val showHidden: Boolean = false,
    val foldersFirst: Boolean = true,
    val volumes: List<Volume> = emptyList(),
    /** Connexions enregistrées (SMB, FTP, SFTP, WebDAV). */
    val conns: List<ConnRef> = emptyList(),
    val clip: Clip? = null,
    val op: OpProgress? = null,
    val searching: Boolean = false,
    val query: String = "",
    val results: List<FileItem>? = null,
    val message: String? = null,
    /** Nom de l'archive pour laquelle demander un mot de passe (et s'il était faux). */
    val passwordFor: String? = null,
    val passwordWrong: Boolean = false,
    /** Fichier (local, extrait d'une archive ou téléchargé) à ouvrir dans une autre app. */
    val openFile: File? = null,
    /** Pour la visionneuse d'images : les images du dossier, dans l'ordre affiché. */
    val openSiblings: List<File> = emptyList(),
    /** Dossiers épinglés sur l'accueil (chemins). */
    val favorites: Set<String> = emptySet(),
) {
    val selectionMode: Boolean get() = selection.isNotEmpty()
    val shown: List<FileItem> get() = results ?: items
    val currentDir: File? get() = (source as? Source.Folder)?.dir
    val selectedItems: List<FileItem> get() = shown.filter { it.path in selection }
    val isArchive: Boolean get() = source is Source.Archive
    val isRemote: Boolean get() = source is Source.Remote
    val conn: ConnRef? get() = (source as? Source.Remote)?.let { s -> conns.firstOrNull { it.id == s.connId } }

    /** Racine d'un serveur SMB : la liste des partages (on ne peut rien y créer). */
    val isShareList: Boolean get() = (source as? Source.Remote)?.let { it.path.isEmpty() && conn?.type == ConnType.SMB } == true

    /** On peut coller ici : un dossier du téléphone, ou un dossier d'une connexion (pas la liste des partages SMB). */
    val canPasteHere: Boolean
        get() = when (source) {
            is Source.Folder -> true
            is Source.Remote -> !isShareList
            else -> false
        }

    val canCreateFolder: Boolean get() = canPasteHere

    val title: String
        get() = when (val s = source) {
            is Source.Cat -> s.category.label
            is Source.Folder -> volumes.firstOrNull { it.root == s.dir }?.label ?: s.dir.name.ifEmpty { "/" }
            is Source.Archive -> if (s.inner.isEmpty()) s.file.name else s.inner.substringAfterLast('/')
            is Source.Remote -> if (s.path.isEmpty()) conn?.label ?: tr("Serveur") else s.path.substringAfterLast('/')
        }

    val crumbs: List<Crumb>
        get() = when (val s = source) {
            is Source.Cat -> emptyList()
            is Source.Folder -> folderCrumbs(s.dir)
            is Source.Archive -> {
                val parent = s.file.parentFile
                val out = ArrayList<Crumb>()
                if (parent != null) out += Crumb(volumes.firstOrNull { it.root == parent }?.let { Storage.shortLabel(it) } ?: parent.name, Source.Folder(parent), CrumbKind.FOLDER)
                out += Crumb(s.file.name, Source.Archive(s.file, ""), CrumbKind.ARCHIVE)
                var acc = ""
                s.inner.split('/').filter { it.isNotEmpty() }.forEach { part ->
                    acc = if (acc.isEmpty()) part else "$acc/$part"
                    out += Crumb(part, Source.Archive(s.file, acc), CrumbKind.FOLDER)
                }
                out
            }
            is Source.Remote -> {
                val out = arrayListOf(
                    Crumb(tr("Connexions"), null, CrumbKind.NETWORK),
                    Crumb(conn?.label ?: tr("Serveur"), Source.Remote(s.connId, ""), CrumbKind.SERVER),
                )
                var acc = ""
                s.path.split('/').filter { it.isNotEmpty() }.forEach { part ->
                    acc = if (acc.isEmpty()) part else "$acc/$part"
                    out += Crumb(part, Source.Remote(s.connId, acc), CrumbKind.FOLDER)
                }
                out
            }
        }

    private fun folderCrumbs(dir: File): List<Crumb> {
        val vol = Storage.volumeOf(volumes, dir)
        val out = ArrayList<Crumb>()
        if (vol != null) {
            out += Crumb(Storage.shortLabel(vol), Source.Folder(vol.root), CrumbKind.VOLUME)
            var cur = vol.root
            dir.absolutePath.removePrefix(vol.root.absolutePath).trim('/').split('/').filter { it.isNotEmpty() }.forEach { part ->
                cur = File(cur, part)
                out += Crumb(part, Source.Folder(cur), CrumbKind.FOLDER)
            }
        } else {
            generateSequence(dir) { it.parentFile }.toList().reversed().forEach {
                out += Crumb(it.name.ifEmpty { "/" }, Source.Folder(it), CrumbKind.FOLDER)
            }
        }
        return out
    }
}

/**
 * État d'un onglet de l'explorateur. Ce n'est pas un ViewModel Android : chaque onglet (et chaque volet)
 * a le sien, créé et libéré par [WorkspaceViewModel] ; [dispose] arrête ses tâches.
 */
class ExplorerViewModel(private val app: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val instance = nextInstance++
    private val prefs = Prefs(app)
    private val history = ArrayDeque<Source>()
    private var loadJob: Job? = null
    private var searchJob: Job? = null
    private var opJob: Job? = null
    private val archiveCache = HashMap<String, List<ArchiveEntry>>()
    private val passwords = HashMap<String, String>()
    private var pendingWithPassword: (() -> Unit)? = null

    private val _ui = MutableStateFlow(
        ExplorerUi(
            source = Source.Folder(Storage.internalRoot),
            sortBy = prefs.sortBy,
            asc = prefs.sortAsc,
            grid = prefs.grid,
            showHidden = prefs.showHidden,
            foldersFirst = prefs.foldersFirst,
            conns = prefs.connections(),
            favorites = prefs.favorites.toSet(),
            clip = KClipboard.clip.value,
        )
    )
    val ui: StateFlow<ExplorerUi> = _ui.asStateFlow()

    init {
        refreshVolumes()
        load()
        scope.launch { KClipboard.clip.collect { c -> _ui.update { it.copy(clip = c) } } }
        scope.launch {
            FilesBus.changed.collect { from ->
                if (from != instance && _ui.value.op == null && _ui.value.source !is Source.Cat) load(showSpinner = false)
            }
        }
    }

    fun dispose() = scope.cancel()

    private fun changed() { FilesBus.changed.tryEmit(instance) }

    fun refreshVolumes() {
        scope.launch {
            val v = withContext(Dispatchers.IO) { Storage.volumes(app) }
            _ui.update { it.copy(volumes = v, conns = prefs.connections()) }
        }
    }

    private fun fs(id: String): RemoteFs = prefs.remoteFs(id) ?: error(tr("Connexion introuvable"))

    // --- Chargement -------------------------------------------------------------------------------

    fun load(showSpinner: Boolean = true) {
        loadJob?.cancel()
        val s = _ui.value
        _ui.update { it.copy(loading = showSpinner || it.items.isEmpty(), error = null, conns = prefs.connections(), favorites = prefs.favorites.toSet()) }
        loadJob = scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    when (val src = s.source) {
                        is Source.Folder -> FileOps.list(src.dir, s.showHidden)
                        is Source.Cat -> Categories.list(app, src.category)
                        is Source.Archive -> archiveItems(src, s.showHidden)
                        is Source.Remote -> remoteItems(src, s.showHidden)
                    }
                }
            }
            result.onFailure { e ->
                if (e is CancellationException) return@launch
                if (e is PasswordNeededException && s.source is Source.Archive) {
                    askPassword(s.source.file, e.wrong) { load() }
                    _ui.update { it.copy(loading = false) }
                    return@launch
                }
                val msg = if (s.source is Source.Remote) Remotes.describe(e) else e.message ?: e.javaClass.simpleName
                _ui.update { cur -> if (cur.source != s.source) cur else cur.copy(items = emptyList(), loading = false, error = msg) }
                return@launch
            }
            val items = result.getOrThrow()
            val sorted = when (s.source) {
                is Source.Cat -> if (s.sortBy == SortBy.DATE && !s.asc) items else FileOps.sort(items, s.sortBy, s.asc, false)
                else -> FileOps.sort(items, s.sortBy, s.asc, s.foldersFirst)
            }
            _ui.update { cur ->
                if (cur.source != s.source) cur
                else cur.copy(items = sorted, loading = false, selection = cur.selection.intersect(sorted.map { it.path }.toSet()))
            }
        }
    }

    private fun archiveEntries(file: File): List<ArchiveEntry> {
        val key = file.absolutePath + ":" + file.lastModified()
        return archiveCache.getOrPut(key) { Archives.list(file, passwords[file.absolutePath]) }
    }

    private fun archiveItems(src: Source.Archive, showHidden: Boolean): List<FileItem> =
        Archives.children(archiveEntries(src.file), src.inner)
            .filter { (e, _) -> showHidden || !e.name.startsWith(".") }
            .map { (e, count) ->
                FileItem(
                    file = File(src.file.absolutePath + "!/" + e.path),
                    name = e.name, isDir = e.isDir, size = e.size, modified = e.modified,
                    kind = Kinds.of(e.name, e.isDir), childCount = count, hidden = e.name.startsWith("."),
                    origin = Origin.ARCHIVE, ref = e.path,
                )
            }

    private fun remoteItems(src: Source.Remote, showHidden: Boolean): List<FileItem> =
        fs(src.connId).list(src.path)
            .filter { showHidden || !it.name.startsWith(".") }
            .map { e ->
                FileItem(
                    file = File("/remote/${src.connId}/${e.path}"),
                    name = e.name, isDir = e.isDir, size = e.size, modified = e.modified,
                    kind = Kinds.of(e.name, e.isDir), childCount = 0, hidden = e.name.startsWith("."),
                    origin = Origin.REMOTE, ref = e.path,
                )
            }

    // --- Navigation -------------------------------------------------------------------------------

    private fun go(source: Source, push: Boolean = true) {
        val cur = _ui.value.source
        if (push && cur != source) history.addLast(cur)
        closeSearchInternal()
        _ui.update { it.copy(source = source, items = emptyList(), selection = emptySet(), error = null) }
        load()
    }

    fun openDir(dir: File) = go(Source.Folder(dir))

    fun openFromHome(dir: File) {
        history.clear()
        val vol = Storage.volumeOf(_ui.value.volumes, dir)
        if (vol != null && vol.root != dir) history.addLast(Source.Folder(vol.root))
        go(Source.Folder(dir), push = false)
    }

    fun openCategory(category: Category) {
        history.clear()
        go(Source.Cat(category), push = false)
    }

    fun openArchive(file: File) = go(Source.Archive(file, ""))

    fun openRemote(connId: String) {
        history.clear()
        _ui.update { it.copy(conns = prefs.connections()) }
        go(Source.Remote(connId, ""), push = false)
    }

    /** Ouvre directement [source] (onglet dupliqué, autre volet…). */
    fun openSource(source: Source) {
        history.clear()
        go(source, push = false)
    }

    fun openCrumb(crumb: Crumb) {
        crumb.target?.let { go(it) }
    }

    /** Ouvre un élément : dossier, archive parcourue comme un dossier, ou fichier dans une autre app. */
    fun open(item: FileItem) {
        val s = _ui.value
        if (s.selectionMode) { toggleSelect(item); return }
        when (item.origin) {
            Origin.LOCAL ->
                when {
                    item.isDir -> openDir(item.file)
                    Archives.isArchive(item.name) -> openArchive(item.file)
                    else -> {
                        val siblings = if (item.kind == Kind.IMAGE) s.shown.filter { !it.isDir && it.kind == Kind.IMAGE }.map { it.file } else emptyList()
                        _ui.update { it.copy(openFile = item.file, openSiblings = siblings) }
                    }
                }
            Origin.ARCHIVE -> {
                val src = s.source as? Source.Archive ?: return
                if (item.isDir) go(Source.Archive(src.file, item.ref)) else openFromArchive(src.file, item)
            }
            Origin.REMOTE -> {
                val src = s.source as? Source.Remote ?: return
                if (item.isDir) go(Source.Remote(src.connId, item.ref)) else openFromRemote(src.connId, item)
            }
        }
    }

    fun consumeOpenFile() = _ui.update { it.copy(openFile = null, openSiblings = emptyList()) }

    // --- Favoris ----------------------------------------------------------------------------------

    fun toggleFavorite(item: FileItem) {
        if (item.origin != Origin.LOCAL || !item.isDir) return
        if (prefs.isFavorite(item.path)) {
            prefs.removeFavorite(item.path)
            toast(tr("« %1\$s » retiré des favoris", item.name))
        } else {
            prefs.addFavorite(item.path)
            toast(tr("« %1\$s » épinglé sur l’accueil", item.name))
        }
        _ui.update { it.copy(favorites = prefs.favorites.toSet()) }
    }

    private fun cacheDir(name: String): File = File(app.cacheDir, name).apply { mkdirs() }

    private fun openFromArchive(archive: File, item: FileItem) = runOp(tr("Ouverture"), archive) { progress ->
        val dest = cacheDir("archive-open/${archive.name.hashCode()}")
        Archives.extract(archive, dest, passwords[archive.absolutePath], only = setOf(item.ref), onProgress = progress)
        _ui.update { it.copy(openFile = File(dest, item.ref)) }
        null
    }

    private fun openFromRemote(connId: String, item: FileItem) = runOp(tr("Téléchargement")) { progress ->
        val dest = cacheDir("remote-open/$connId")
        File(dest, item.name).delete()
        var done = 0L
        val f = fs(connId).download(item.ref, false, dest) { n, name -> done += n; progress(done, item.size.coerceAtLeast(1), name) }
        _ui.update { it.copy(openFile = f) }
        null
    }

    /** Retour : sélection → recherche → historique → dossier parent. Renvoie false si rien à faire. */
    fun back(): Boolean {
        val s = _ui.value
        if (s.selectionMode) { clearSelection(); return true }
        if (s.searching) { closeSearch(); return true }
        val prev = history.removeLastOrNull()
        if (prev != null) { go(prev, push = false); return true }
        when (val src = s.source) {
            is Source.Folder -> {
                val vol = Storage.volumeOf(s.volumes, src.dir)
                if (vol != null && src.dir != vol.root) {
                    src.dir.parentFile?.let { go(Source.Folder(it), push = false); return true }
                }
            }
            is Source.Archive -> {
                if (src.inner.isNotEmpty()) go(Source.Archive(src.file, src.inner.substringBeforeLast('/', "")), push = false)
                else go(Source.Folder(src.file.parentFile ?: Storage.internalRoot), push = false)
                return true
            }
            is Source.Remote -> if (src.path.isNotEmpty()) {
                go(Source.Remote(src.connId, src.path.substringBeforeLast('/', "")), push = false)
                return true
            }
            is Source.Cat -> Unit
        }
        return false
    }

    val canGoBack: Boolean
        get() {
            val s = _ui.value
            if (history.isNotEmpty()) return true
            return when (val src = s.source) {
                is Source.Folder -> Storage.volumeOf(s.volumes, src.dir)?.let { src.dir != it.root } ?: false
                is Source.Archive -> true
                is Source.Remote -> true
                is Source.Cat -> false
            }
        }

    // --- Sélection --------------------------------------------------------------------------------

    fun toggleSelect(item: FileItem) = _ui.update {
        val sel = if (item.path in it.selection) it.selection - item.path else it.selection + item.path
        it.copy(selection = sel)
    }

    fun selectAll() = _ui.update { s ->
        val all = s.shown.map { it.path }.toSet()
        s.copy(selection = if (s.selection.size == all.size) emptySet() else all)
    }

    fun clearSelection() = _ui.update { it.copy(selection = emptySet()) }

    // --- Copier / déplacer / coller / extraire ------------------------------------------------------

    fun putInClip(items: List<FileItem>, move: Boolean) {
        val s = _ui.value
        val canMove = s.source !is Source.Archive
        KClipboard.clip.value = Clip(items, s.source, move && canMove, s.title, items.sumOf { i -> i.size })
        _ui.update { it.copy(selection = emptySet()) }
        if (s.source is Source.Folder || s.source is Source.Cat) {
            scope.launch {
                val total = withContext(Dispatchers.IO) { FileOps.totalSize(items.map { it.file }) }
                KClipboard.clip.update { c -> if (c != null && c.items == items) c.copy(totalSize = total) else c }
            }
        }
    }

    /** « Extraire vers… » : l'archive entière part dans le presse-papiers, on choisit ensuite le dossier. */
    fun extractTo(archive: File) {
        KClipboard.clip.value = Clip(emptyList(), Source.Archive(archive), move = false, fromName = archive.name, totalSize = archive.length(), extractAll = archive)
    }

    fun cancelClip() { KClipboard.clip.value = null }

    /** Colle le presse-papiers ici. */
    fun paste() {
        val clip = KClipboard.clip.value ?: return
        if (!_ui.value.canPasteHere) { toast(tr("Ouvre un dossier pour y coller")); return }
        KClipboard.clip.value = null
        receive(clip)
    }

    /**
     * Reçoit des éléments dans le dossier affiché : collage, glisser-déposer depuis l'autre volet ou « Vers l'autre volet ».
     * Toutes les combinaisons : téléphone ↔ connexion, archive → téléphone, connexion ↔ même connexion,
     * connexion → autre connexion (en passant par un dossier temporaire du téléphone).
     */
    fun receive(clip: Clip) {
        val s = _ui.value
        if (!s.canPasteHere) { toast(tr("Ouvre un dossier pour y déposer des éléments")); return }
        val dest = s.source
        if (dest == clip.source && clip.move) { toast(tr("Les éléments sont déjà dans ce dossier")); return }
        val verb = when {
            clip.extractAll != null || clip.source is Source.Archive -> tr("Extraction")
            clip.source is Source.Remote && dest is Source.Folder -> tr("Téléchargement")
            dest is Source.Remote && clip.source !is Source.Remote -> tr("Envoi")
            clip.move -> tr("Déplacement")
            else -> tr("Copie")
        }
        runOp(verb, (clip.source as? Source.Archive)?.file) { progress ->
            val n = when (val from = clip.source) {
                is Source.Archive -> {
                    val target = (dest as? Source.Folder)?.dir ?: error(tr("Extrais l’archive dans un dossier du téléphone"))
                    val pw = passwords[from.file.absolutePath]
                    if (clip.extractAll != null) {
                        val out = FileOps.uniqueTarget(target, ArchiveFormat.baseName(from.file.name))
                        Archives.extract(from.file, out, pw, onProgress = progress)
                    } else {
                        Archives.extract(from.file, target, pw, only = clip.items.map { it.ref }.toSet(), stripPrefix = from.inner, onProgress = progress)
                    }
                }
                is Source.Remote -> {
                    val src = fs(from.connId)
                    when (dest) {
                        is Source.Folder -> {
                            val total = clip.items.sumOf { if (it.isDir) src.size(it.ref) else it.size }.coerceAtLeast(1)
                            var done = 0L
                            clip.items.forEach { item ->
                                src.download(item.ref, item.isDir, dest.dir) { b, name -> done += b; progress(done, total, name) }
                                if (clip.move) src.delete(item.ref, item.isDir)
                            }
                            clip.items.size
                        }
                        is Source.Remote -> if (dest.connId == from.connId) {
                            clip.items.forEachIndexed { i, item ->
                                if (clip.move) src.moveWithin(item.ref, dest.path, item.isDir)
                                else src.copyWithin(item.ref, dest.path, item.isDir)
                                progress((i + 1).toLong(), clip.items.size.toLong(), item.name)
                            }
                            clip.items.size
                        } else {
                            // D'un serveur à un autre : téléchargement dans un dossier temporaire, puis envoi.
                            val target = fs(dest.connId)
                            val total = 2 * clip.items.sumOf { if (it.isDir) src.size(it.ref) else it.size }.coerceAtLeast(1)
                            var done = 0L
                            val tmp = cacheDir("relay/${System.nanoTime()}")
                            try {
                                clip.items.forEach { item ->
                                    val local = src.download(item.ref, item.isDir, tmp) { b, name -> done += b; progress(done, total, name) }
                                    target.upload(local, dest.path) { b, name -> done += b; progress(done, total, name) }
                                    local.deleteRecursively()
                                    if (clip.move) src.delete(item.ref, item.isDir)
                                }
                            } finally {
                                tmp.deleteRecursively()
                            }
                            clip.items.size
                        }
                        else -> 0
                    }
                }
                else -> { // éléments du téléphone (dossier ou catégorie)
                    when (dest) {
                        is Source.Folder -> FileOps.copyOrMove(clip.items.map { it.file }, dest.dir, clip.move, progress)
                        is Source.Remote -> {
                            val target = fs(dest.connId)
                            val total = FileOps.totalSize(clip.items.map { it.file }).coerceAtLeast(1)
                            var done = 0L
                            clip.items.forEach { item ->
                                target.upload(item.file, dest.path) { b, name -> done += b; progress(done, total, name) }
                                if (clip.move) item.file.deleteRecursively()
                            }
                            clip.items.size
                        }
                        else -> 0
                    }
                }
            }
            when (verb) {
                tr("Extraction") -> tr("%1\$s extrait%2\$s", plural(n, files = true), if (n > 1) "s" else "")
                tr("Téléchargement") -> tr("%1\$s téléchargé%2\$s", plural(n), if (n > 1) "s" else "")
                tr("Envoi") -> tr("%1\$s envoyé%2\$s sur « %3\$s »", plural(n), if (n > 1) "s" else "", s.title)
                tr("Déplacement") -> tr("%1\$s déplacé%2\$s", plural(n), if (n > 1) "s" else "")
                else -> tr("%1\$s copié%2\$s", plural(n), if (n > 1) "s" else "")
            }
        }
    }

    /** Filezz Link : envoie des éléments du téléphone dans « Download/Filezz » d'un appareil appairé. */
    fun sendTo(conn: be.elbejjati.filezz.app.data.RemoteConn, items: List<FileItem>) {
        _ui.update { it.copy(selection = emptySet()) }
        runOp(tr("Envoi")) { progress ->
            val n = be.elbejjati.filezz.app.data.LinkSender.sendFiles(conn, items.map { it.file }) { p -> progress(p.done, p.total, p.name) }
            tr("%1\$s envoyé%2\$s à « %3\$s »", plural(n), if (n > 1) "s" else "", conn.label)
        }
    }

    /** Extrait une archive du téléphone dans un dossier du même nom, à côté d'elle. */
    fun extractHere(archive: File) = runOp(tr("Extraction"), archive) { progress ->
        val out = FileOps.uniqueTarget(archive.parentFile ?: Storage.internalRoot, ArchiveFormat.baseName(archive.name))
        val n = Archives.extract(archive, out, passwords[archive.absolutePath], onProgress = progress)
        tr("%1\$s extrait%2\$s dans « %3\$s »", plural(n, files = true), if (n > 1) "s" else "", out.name)
    }

    fun compress(items: List<FileItem>, name: String, format: ArchiveFormat, level: Compression, password: String?) {
        val dir = _ui.value.currentDir ?: run { toast(tr("Ouvre un dossier du téléphone pour compresser")); return }
        _ui.update { it.copy(selection = emptySet()) }
        runOp(tr("Compression")) { progress ->
            val dest = FileOps.uniqueTarget(dir, "${name.trim().ifEmpty { "archive" }}.${format.extension}")
            Archives.create(items.map { it.file }, dest, format, level, password?.ifEmpty { null }, progress)
            tr("Archive « %1\$s » créée", dest.name)
        }
    }

    /**
     * Lance une opération longue avec barre de progression et annulation.
     * [block] reçoit la fonction de progression et renvoie le message final (ou null).
     */
    private fun runOp(label: String, archive: File? = null, block: suspend (progress: (Long, Long, String) -> Unit) -> String?) {
        if (opJob?.isActive == true) { toast(tr("Une opération est déjà en cours")); return }
        _ui.update { it.copy(op = OpProgress(label, 0f, "")) }
        opJob = scope.launch {
            var last = 0L
            val progress: (Long, Long, String) -> Unit = { done, total, name ->
                val now = System.currentTimeMillis()
                if (now - last > 120 || done >= total) {
                    last = now
                    _ui.update { it.copy(op = OpProgress(label, (done.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f), name)) }
                }
            }
            val result = withContext(Dispatchers.IO) { runCatching { block(progress) } }
            _ui.update { it.copy(op = null) }
            changed()
            result.onSuccess { msg -> msg?.let { toast(it) } }
                .onFailure { e ->
                    when (e) {
                        is CancellationException -> Unit
                        is PasswordNeededException -> {
                            val target = archive ?: (_ui.value.source as? Source.Archive)?.file
                            if (target != null) askPassword(target, e.wrong) { runOp(label, archive, block) }
                            else toast(e.message ?: tr("Mot de passe requis"))
                        }
                        else -> toast(tr("Échec : %1\$s", e.message ?: e.javaClass.simpleName))
                    }
                }
            load(showSpinner = false)
        }
    }

    fun cancelOp() {
        opJob?.cancel()
        _ui.update { it.copy(op = null) }
        toast(tr("Opération annulée"))
        load(showSpinner = false)
    }

    // --- Mot de passe d'archive ---------------------------------------------------------------------

    private var passwordTarget: File? = null

    private fun askPassword(file: File, wrong: Boolean, retry: () -> Unit) {
        passwordTarget = file
        pendingWithPassword = retry
        _ui.update { it.copy(passwordFor = file.name, passwordWrong = wrong) }
    }

    /** Demande un mot de passe pour extraire une archive vue depuis un dossier (feuille d'actions). */
    fun extractHereWithPasswordCheck(archive: File) {
        scope.launch {
            val encrypted = withContext(Dispatchers.IO) { Archives.isEncrypted(archive) }
            if (encrypted && passwords[archive.absolutePath] == null) {
                passwordTarget = archive
                pendingWithPassword = { extractHere(archive) }
                _ui.update { it.copy(passwordFor = archive.name, passwordWrong = false) }
            } else {
                extractHere(archive)
            }
        }
    }

    fun providePassword(password: String) {
        val file = passwordTarget ?: return
        passwords[file.absolutePath] = password
        archiveCache.keys.removeAll { it.startsWith(file.absolutePath + ":") }
        _ui.update { it.copy(passwordFor = null, passwordWrong = false) }
        val retry = pendingWithPassword
        pendingWithPassword = null
        retry?.invoke()
    }

    fun dismissPassword() {
        pendingWithPassword = null
        _ui.update { it.copy(passwordFor = null, passwordWrong = false) }
        if (_ui.value.source is Source.Archive && _ui.value.items.isEmpty()) back()
    }

    // --- Autres opérations ------------------------------------------------------------------------

    /**
     * Supprime [items]. Les fichiers du téléphone vont à la corbeille Filezz (30 jours), sauf si [permanent].
     * Les éléments d'une connexion (SMB, FTP, SFTP, WebDAV) sont toujours supprimés pour de bon.
     */
    fun delete(items: List<FileItem>, permanent: Boolean = false) {
        val src = _ui.value.source
        scope.launch {
            val toTrash = !permanent && src !is Source.Remote && items.all { it.origin == Origin.LOCAL }
            val n = withContext(Dispatchers.IO) {
                runCatching {
                    when {
                        src is Source.Remote -> {
                            val remote = fs(src.connId)
                            items.count { runCatching { remote.delete(it.ref, it.isDir) }.isSuccess }
                        }
                        else -> {
                            val files = items.map { it.file }
                            val paths = MediaScan.filesUnder(files)
                            val done = if (toTrash) DeviceTrash.get(app).moveToTrash(files).size + files.count { TrashStore.isInsideTrash(it) }
                            else FileOps.delete(files)
                            MediaScan.scan(app, paths)
                            done
                        }
                    }
                }.getOrElse { 0 }
            }
            _ui.update { it.copy(selection = emptySet()) }
            val what = trn(n, tr("1 élément"), tr("%1\$s éléments", n))
            toast(
                when {
                    n == 0 -> tr("Rien n’a pu être supprimé")
                    n < items.size -> tr("%1\$s sur %2\$s supprimés", n, items.size)
                    toTrash -> tr("%1\$s mis à la corbeille", what)
                    else -> tr("%1\$s supprimé%2\$s", plural(n), if (n > 1) "s" else "")
                }
            )
            refreshAfterChange()
            changed()
        }
    }

    fun rename(item: FileItem, newName: String) {
        val src = _ui.value.source
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    if (src is Source.Remote) {
                        val clean = newName.trim()
                        if (clean.isEmpty() || clean.contains('/')) return@runCatching false
                        fs(src.connId).rename(item.ref, clean, item.isDir)
                        true
                    } else FileOps.rename(item.file, newName) != null
                }.getOrDefault(false)
            }
            if (!ok) toast(tr("Impossible de renommer : ce nom existe déjà ou n'est pas valide"))
            _ui.update { it.copy(selection = emptySet()) }
            refreshAfterChange()
            changed()
        }
    }

    fun mkdir(name: String) {
        val src = _ui.value.source
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    when (src) {
                        is Source.Folder -> FileOps.mkdir(src.dir, name) != null
                        is Source.Remote -> {
                            val clean = name.trim()
                            if (clean.isEmpty() || clean.contains('/') || _ui.value.isShareList) return@runCatching false
                            fs(src.connId).mkdir(be.elbejjati.filezz.app.data.RemotePaths.join(src.path, clean))
                            true
                        }
                        else -> false
                    }
                }.getOrDefault(false)
            }
            if (!ok) toast(tr("Impossible de créer ce dossier")) else { load(showSpinner = false); changed() }
        }
    }

    private fun refreshAfterChange() {
        if (_ui.value.searching) runSearch(_ui.value.query) else load(showSpinner = false)
    }

    // --- Tri et affichage -------------------------------------------------------------------------

    fun setSort(by: SortBy) {
        val s = _ui.value
        val asc = if (s.sortBy == by) !s.asc else (by == SortBy.NAME || by == SortBy.TYPE)
        prefs.sortBy = by
        prefs.sortAsc = asc
        _ui.update { it.copy(sortBy = by, asc = asc) }
        load(showSpinner = false)
    }

    fun setGrid(grid: Boolean) {
        prefs.grid = grid
        _ui.update { it.copy(grid = grid) }
    }

    fun setShowHidden(show: Boolean) {
        prefs.showHidden = show
        _ui.update { it.copy(showHidden = show) }
        load(showSpinner = false)
    }

    fun setFoldersFirst(first: Boolean) {
        prefs.foldersFirst = first
        _ui.update { it.copy(foldersFirst = first) }
        load(showSpinner = false)
    }

    // --- Recherche --------------------------------------------------------------------------------

    fun openSearch() = _ui.update { it.copy(searching = true, query = "", results = null, selection = emptySet()) }

    fun closeSearch() = closeSearchInternal()

    private fun closeSearchInternal() {
        searchJob?.cancel()
        _ui.update { it.copy(searching = false, query = "", results = null) }
    }

    fun setQuery(q: String) {
        _ui.update { it.copy(query = q) }
        runSearch(q)
    }

    private fun runSearch(q: String) {
        searchJob?.cancel()
        if (q.isBlank()) {
            _ui.update { it.copy(results = null) }
            return
        }
        searchJob = scope.launch {
            delay(250)
            val s = _ui.value
            _ui.update { it.copy(loading = true) }
            val found = withContext(Dispatchers.IO) {
                when (val src = s.source) {
                    is Source.Folder -> FileOps.search(src.dir, q, s.showHidden)
                    else -> s.items.filter { it.name.contains(q.trim(), ignoreCase = true) }
                }
            }
            _ui.update { it.copy(results = FileOps.sort(found, it.sortBy, it.asc, it.foldersFirst), loading = false) }
        }
    }

    // --- Messages ---------------------------------------------------------------------------------

    private fun toast(text: String) = _ui.update { it.copy(message = text) }

    fun consumeMessage() = _ui.update { it.copy(message = null) }

    private fun plural(n: Int, files: Boolean = false) = if (files) Fmt.files(n) else Fmt.count(n)

    private companion object {
        var nextInstance = 1
    }
}
