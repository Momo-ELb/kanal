package be.kanal.files.ui.explorer

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import be.kanal.files.data.ArchiveFormat
import be.kanal.files.data.Archives
import be.kanal.files.data.ArchiveEntry
import be.kanal.files.data.Categories
import be.kanal.files.data.Category
import be.kanal.files.data.Compression
import be.kanal.files.data.FileItem
import be.kanal.files.data.FileOps
import be.kanal.files.data.Kind
import be.kanal.files.data.TrashStore
import be.kanal.files.util.DeviceTrash
import be.kanal.files.util.MediaScan
import be.kanal.files.data.Kinds
import be.kanal.files.data.Origin
import be.kanal.files.data.PasswordNeededException
import be.kanal.files.data.Prefs
import be.kanal.files.data.SmbRepo
import be.kanal.files.data.SmbServer
import be.kanal.files.data.SortBy
import be.kanal.files.data.Storage
import be.kanal.files.data.Volume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Ce que l'explorateur affiche : un dossier du téléphone, une catégorie, l'intérieur d'une archive ou un partage SMB. */
sealed interface Source {
    data class Folder(val dir: File) : Source
    data class Cat(val category: Category) : Source
    data class Archive(val file: File, val inner: String = "") : Source
    data class Smb(val serverId: String, val path: String = "") : Source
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
    val servers: List<SmbServer> = emptyList(),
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
    val isSmb: Boolean get() = source is Source.Smb
    val server: SmbServer? get() = (source as? Source.Smb)?.let { s -> servers.firstOrNull { it.id == s.serverId } }

    /** On peut coller ici : un dossier du téléphone, ou un dossier à l'intérieur d'un partage SMB. */
    val canPasteHere: Boolean
        get() = when (val s = source) {
            is Source.Folder -> true
            is Source.Smb -> s.path.isNotEmpty()
            else -> false
        }

    val canCreateFolder: Boolean get() = canPasteHere

    val title: String
        get() = when (val s = source) {
            is Source.Cat -> s.category.label
            is Source.Folder -> volumes.firstOrNull { it.root == s.dir }?.label ?: s.dir.name.ifEmpty { "/" }
            is Source.Archive -> if (s.inner.isEmpty()) s.file.name else s.inner.substringAfterLast('/')
            is Source.Smb -> if (s.path.isEmpty()) server?.label ?: "Serveur" else s.path.substringAfterLast('/')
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
            is Source.Smb -> {
                val out = arrayListOf(
                    Crumb("Réseau", null, CrumbKind.NETWORK),
                    Crumb(server?.label ?: "Serveur", Source.Smb(s.serverId, ""), CrumbKind.SERVER),
                )
                var acc = ""
                s.path.split('/').filter { it.isNotEmpty() }.forEach { part ->
                    acc = if (acc.isEmpty()) part else "$acc/$part"
                    out += Crumb(part, Source.Smb(s.serverId, acc), CrumbKind.FOLDER)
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

class ExplorerViewModel(app: Application) : AndroidViewModel(app) {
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
            servers = prefs.smbServers,
            favorites = prefs.favorites.toSet(),
        )
    )
    val ui: StateFlow<ExplorerUi> = _ui.asStateFlow()

    init {
        refreshVolumes()
        load()
    }

    fun refreshVolumes() {
        viewModelScope.launch {
            val v = withContext(Dispatchers.IO) { Storage.volumes(getApplication()) }
            _ui.update { it.copy(volumes = v, servers = prefs.smbServers) }
        }
    }

    private fun server(id: String): SmbServer? = prefs.smbServers.firstOrNull { it.id == id }

    // --- Chargement -------------------------------------------------------------------------------

    fun load(showSpinner: Boolean = true) {
        loadJob?.cancel()
        val s = _ui.value
        _ui.update { it.copy(loading = showSpinner || it.items.isEmpty(), error = null, servers = prefs.smbServers, favorites = prefs.favorites.toSet()) }
        loadJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    when (val src = s.source) {
                        is Source.Folder -> FileOps.list(src.dir, s.showHidden)
                        is Source.Cat -> Categories.list(getApplication(), src.category)
                        is Source.Archive -> archiveItems(src, s.showHidden)
                        is Source.Smb -> smbItems(src, s.showHidden)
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
                _ui.update { cur -> if (cur.source != s.source) cur else cur.copy(items = emptyList(), loading = false, error = e.message ?: e.javaClass.simpleName) }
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

    private fun smbItems(src: Source.Smb, showHidden: Boolean): List<FileItem> {
        val s = server(src.serverId) ?: throw IllegalStateException("Serveur introuvable")
        return SmbRepo.list(s, src.path)
            .filter { showHidden || !it.name.startsWith(".") }
            .map { e ->
                FileItem(
                    file = File("/smb/${s.id}/${e.path}"),
                    name = e.name, isDir = e.isDir, size = e.size, modified = e.modified,
                    kind = Kinds.of(e.name, e.isDir), childCount = 0, hidden = e.name.startsWith("."),
                    origin = Origin.SMB, ref = e.path,
                )
            }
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

    fun openSmb(serverId: String) {
        history.clear()
        _ui.update { it.copy(servers = prefs.smbServers) }
        go(Source.Smb(serverId, ""), push = false)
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
            Origin.SMB -> {
                val src = s.source as? Source.Smb ?: return
                if (item.isDir) go(Source.Smb(src.serverId, item.ref)) else openFromSmb(src.serverId, item)
            }
        }
    }

    fun consumeOpenFile() = _ui.update { it.copy(openFile = null, openSiblings = emptyList()) }

    // --- Favoris ----------------------------------------------------------------------------------

    fun toggleFavorite(item: FileItem) {
        if (item.origin != Origin.LOCAL || !item.isDir) return
        if (prefs.isFavorite(item.path)) {
            prefs.removeFavorite(item.path)
            toast("« ${item.name} » retiré des favoris")
        } else {
            prefs.addFavorite(item.path)
            toast("« ${item.name} » épinglé sur l’accueil")
        }
        _ui.update { it.copy(favorites = prefs.favorites.toSet()) }
    }

    private fun cacheDir(name: String): File = File(getApplication<Application>().cacheDir, name).apply { mkdirs() }

    private fun openFromArchive(archive: File, item: FileItem) = runOp("Ouverture", archive) { progress ->
        val dest = cacheDir("archive-open/${archive.name.hashCode()}")
        Archives.extract(archive, dest, passwords[archive.absolutePath], only = setOf(item.ref), onProgress = progress)
        _ui.update { it.copy(openFile = File(dest, item.ref)) }
        null
    }

    private fun openFromSmb(serverId: String, item: FileItem) = runOp("Téléchargement") { progress ->
        val s = server(serverId) ?: error("Serveur introuvable")
        val dest = cacheDir("smb-open/${s.id}")
        File(dest, item.name).delete()
        var done = 0L
        val f = SmbRepo.download(s, item.ref, false, dest) { n, name -> done += n; progress(done, item.size.coerceAtLeast(1), name) }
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
            is Source.Smb -> if (src.path.isNotEmpty()) {
                go(Source.Smb(src.serverId, src.path.substringBeforeLast('/', "")), push = false)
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
                is Source.Smb -> true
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
        _ui.update { it.copy(clip = Clip(items, s.source, move && canMove, s.title, items.sumOf { i -> i.size }), selection = emptySet()) }
        if (s.source is Source.Folder || s.source is Source.Cat) {
            viewModelScope.launch {
                val total = withContext(Dispatchers.IO) { FileOps.totalSize(items.map { it.file }) }
                _ui.update { cur -> cur.clip?.let { c -> if (c.items == items) cur.copy(clip = c.copy(totalSize = total)) else cur } ?: cur }
            }
        }
    }

    /** « Extraire vers… » : l'archive entière part dans le presse-papiers, on choisit ensuite le dossier. */
    fun extractTo(archive: File) {
        _ui.update {
            it.copy(clip = Clip(emptyList(), Source.Archive(archive), move = false, fromName = archive.name, totalSize = archive.length(), extractAll = archive))
        }
    }

    fun cancelClip() = _ui.update { it.copy(clip = null) }

    fun paste() {
        val s = _ui.value
        val clip = s.clip ?: return
        if (!s.canPasteHere) { toast("Ouvre un dossier pour y coller"); return }
        val dest = s.source
        val verb = when {
            clip.extractAll != null || clip.source is Source.Archive -> "Extraction"
            clip.source is Source.Smb && dest is Source.Folder -> "Téléchargement"
            dest is Source.Smb && clip.source !is Source.Smb -> "Envoi"
            clip.move -> "Déplacement"
            else -> "Copie"
        }
        _ui.update { it.copy(clip = null) }
        runOp(verb, (clip.source as? Source.Archive)?.file) { progress ->
            val n = when (val from = clip.source) {
                is Source.Archive -> {
                    val target = (dest as? Source.Folder)?.dir ?: error("Extrais l’archive dans un dossier du téléphone")
                    val pw = passwords[from.file.absolutePath]
                    if (clip.extractAll != null) {
                        val out = FileOps.uniqueTarget(target, ArchiveFormat.baseName(from.file.name))
                        Archives.extract(from.file, out, pw, onProgress = progress)
                    } else {
                        Archives.extract(from.file, target, pw, only = clip.items.map { it.ref }.toSet(), stripPrefix = from.inner, onProgress = progress)
                    }
                }
                is Source.Smb -> {
                    val srv = server(from.serverId) ?: error("Serveur introuvable")
                    when (dest) {
                        is Source.Folder -> {
                            val total = clip.items.sumOf { if (it.isDir) SmbRepo.size(srv, it.ref) else it.size }.coerceAtLeast(1)
                            var done = 0L
                            clip.items.forEach { item ->
                                SmbRepo.download(srv, item.ref, item.isDir, dest.dir) { b, name -> done += b; progress(done, total, name) }
                                if (clip.move) SmbRepo.delete(srv, item.ref, item.isDir)
                            }
                            clip.items.size
                        }
                        is Source.Smb -> {
                            if (dest.serverId != from.serverId) error("Copie entre deux serveurs : passe par le téléphone")
                            clip.items.forEachIndexed { i, item ->
                                if (clip.move) SmbRepo.moveWithin(srv, item.ref, dest.path, item.isDir)
                                else SmbRepo.copyWithin(srv, item.ref, dest.path, item.isDir)
                                progress((i + 1).toLong(), clip.items.size.toLong(), item.name)
                            }
                            clip.items.size
                        }
                        else -> 0
                    }
                }
                else -> { // éléments du téléphone (dossier ou catégorie)
                    when (dest) {
                        is Source.Folder -> FileOps.copyOrMove(clip.items.map { it.file }, dest.dir, clip.move, progress)
                        is Source.Smb -> {
                            val srv = server(dest.serverId) ?: error("Serveur introuvable")
                            val total = FileOps.totalSize(clip.items.map { it.file }).coerceAtLeast(1)
                            var done = 0L
                            clip.items.forEach { item ->
                                SmbRepo.upload(srv, item.file, dest.path) { b, name -> done += b; progress(done, total, name) }
                                if (clip.move) item.file.deleteRecursively()
                            }
                            clip.items.size
                        }
                        else -> 0
                    }
                }
            }
            when (verb) {
                "Extraction" -> "${plural(n, "fichier")} extrait${if (n > 1) "s" else ""}"
                "Téléchargement" -> "${plural(n)} téléchargé${if (n > 1) "s" else ""}"
                "Envoi" -> "${plural(n)} envoyé${if (n > 1) "s" else ""} sur le serveur"
                "Déplacement" -> "${plural(n)} déplacé${if (n > 1) "s" else ""}"
                else -> "${plural(n)} copié${if (n > 1) "s" else ""}"
            }
        }
    }

    /** Extrait une archive du téléphone dans un dossier du même nom, à côté d'elle. */
    fun extractHere(archive: File) = runOp("Extraction", archive) { progress ->
        val out = FileOps.uniqueTarget(archive.parentFile ?: Storage.internalRoot, ArchiveFormat.baseName(archive.name))
        val n = Archives.extract(archive, out, passwords[archive.absolutePath], onProgress = progress)
        "${plural(n, "fichier")} extrait${if (n > 1) "s" else ""} dans « ${out.name} »"
    }

    fun compress(items: List<FileItem>, name: String, format: ArchiveFormat, level: Compression, password: String?) {
        val dir = _ui.value.currentDir ?: run { toast("Ouvre un dossier du téléphone pour compresser"); return }
        _ui.update { it.copy(selection = emptySet()) }
        runOp("Compression") { progress ->
            val dest = FileOps.uniqueTarget(dir, "${name.trim().ifEmpty { "archive" }}.${format.extension}")
            Archives.create(items.map { it.file }, dest, format, level, password?.ifEmpty { null }, progress)
            "Archive « ${dest.name} » créée"
        }
    }

    /**
     * Lance une opération longue avec barre de progression et annulation.
     * [block] reçoit la fonction de progression et renvoie le message final (ou null).
     */
    private fun runOp(label: String, archive: File? = null, block: suspend (progress: (Long, Long, String) -> Unit) -> String?) {
        if (opJob?.isActive == true) { toast("Une opération est déjà en cours"); return }
        _ui.update { it.copy(op = OpProgress(label, 0f, "")) }
        opJob = viewModelScope.launch {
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
            result.onSuccess { msg -> msg?.let { toast(it) } }
                .onFailure { e ->
                    when (e) {
                        is CancellationException -> Unit
                        is PasswordNeededException -> {
                            val target = archive ?: (_ui.value.source as? Source.Archive)?.file
                            if (target != null) askPassword(target, e.wrong) { runOp(label, archive, block) }
                            else toast(e.message ?: "Mot de passe requis")
                        }
                        else -> toast("Échec : ${e.message ?: e.javaClass.simpleName}")
                    }
                }
            load(showSpinner = false)
        }
    }

    fun cancelOp() {
        opJob?.cancel()
        _ui.update { it.copy(op = null) }
        toast("Opération annulée")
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
        viewModelScope.launch {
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
     * Supprime [items]. Les fichiers du téléphone vont à la corbeille Kanal (30 jours), sauf si [permanent].
     * Les éléments d'un partage SMB sont toujours supprimés pour de bon.
     */
    fun delete(items: List<FileItem>, permanent: Boolean = false) {
        val src = _ui.value.source
        val app = getApplication<Application>()
        viewModelScope.launch {
            val toTrash = !permanent && src !is Source.Smb && items.all { it.origin == Origin.LOCAL }
            val n = withContext(Dispatchers.IO) {
                runCatching {
                    when {
                        src is Source.Smb -> {
                            val srv = server(src.serverId) ?: error("Serveur introuvable")
                            items.count { runCatching { SmbRepo.delete(srv, it.ref, it.isDir) }.isSuccess }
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
            val what = if (n > 1) "$n éléments" else "1 élément"
            toast(
                when {
                    n == 0 -> "Rien n’a pu être supprimé"
                    n < items.size -> "$n sur ${items.size} supprimés"
                    toTrash -> "$what mis à la corbeille"
                    else -> "${plural(n)} supprimé${if (n > 1) "s" else ""}"
                }
            )
            refreshAfterChange()
        }
    }

    fun rename(item: FileItem, newName: String) {
        val src = _ui.value.source
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    if (src is Source.Smb) {
                        val clean = newName.trim()
                        if (clean.isEmpty() || clean.contains('/')) return@runCatching false
                        SmbRepo.rename(server(src.serverId) ?: error("Serveur introuvable"), item.ref, clean, item.isDir)
                        true
                    } else FileOps.rename(item.file, newName) != null
                }.getOrDefault(false)
            }
            if (!ok) toast("Impossible de renommer : ce nom existe déjà ou n'est pas valide")
            _ui.update { it.copy(selection = emptySet()) }
            refreshAfterChange()
        }
    }

    fun mkdir(name: String) {
        val src = _ui.value.source
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    when (src) {
                        is Source.Folder -> FileOps.mkdir(src.dir, name) != null
                        is Source.Smb -> {
                            val clean = name.trim()
                            if (clean.isEmpty() || clean.contains('/') || src.path.isEmpty()) return@runCatching false
                            SmbRepo.mkdir(server(src.serverId) ?: error("Serveur introuvable"), "${src.path}/$clean")
                            true
                        }
                        else -> false
                    }
                }.getOrDefault(false)
            }
            if (!ok) toast("Impossible de créer ce dossier") else load(showSpinner = false)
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
        searchJob = viewModelScope.launch {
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

    private fun plural(n: Int, word: String = "élément") = if (n > 1) "$n ${word}s" else "$n $word"
}
