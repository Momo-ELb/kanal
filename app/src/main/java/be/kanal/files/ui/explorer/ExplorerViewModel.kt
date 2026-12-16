package be.kanal.files.ui.explorer

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import be.kanal.files.data.Categories
import be.kanal.files.data.Category
import be.kanal.files.data.FileItem
import be.kanal.files.data.FileOps
import be.kanal.files.data.Prefs
import be.kanal.files.data.SortBy
import be.kanal.files.data.Storage
import be.kanal.files.data.Volume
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

sealed interface Source {
    data class Folder(val dir: File) : Source
    data class Cat(val category: Category) : Source
}

data class Clip(val files: List<File>, val move: Boolean, val fromName: String, val totalSize: Long)

data class OpProgress(val label: String, val fraction: Float, val current: String)

data class Crumb(val label: String, val dir: File, val isVolume: Boolean)

data class ExplorerUi(
    val source: Source,
    val items: List<FileItem> = emptyList(),
    val loading: Boolean = false,
    val selection: Set<String> = emptySet(),
    val sortBy: SortBy = SortBy.NAME,
    val asc: Boolean = true,
    val grid: Boolean = false,
    val showHidden: Boolean = false,
    val foldersFirst: Boolean = true,
    val volumes: List<Volume> = emptyList(),
    val clip: Clip? = null,
    val op: OpProgress? = null,
    val searching: Boolean = false,
    val query: String = "",
    val results: List<FileItem>? = null,
    val message: String? = null,
) {
    val selectionMode: Boolean get() = selection.isNotEmpty()
    val shown: List<FileItem> get() = results ?: items
    val currentDir: File? get() = (source as? Source.Folder)?.dir
    val selectedItems: List<FileItem> get() = shown.filter { it.path in selection }

    val title: String
        get() = when (val s = source) {
            is Source.Cat -> s.category.label
            is Source.Folder -> {
                val v = volumes.firstOrNull { it.root == s.dir }
                v?.label ?: s.dir.name.ifEmpty { "/" }
            }
        }

    val crumbs: List<Crumb>
        get() {
            val dir = currentDir ?: return emptyList()
            val vol = Storage.volumeOf(volumes, dir)
            val out = ArrayList<Crumb>()
            if (vol != null) {
                out += Crumb(Storage.shortLabel(vol), vol.root, true)
                val rel = dir.absolutePath.removePrefix(vol.root.absolutePath).trim('/')
                var cur = vol.root
                if (rel.isNotEmpty()) rel.split('/').forEach { part ->
                    cur = File(cur, part)
                    out += Crumb(part, cur, false)
                }
            } else {
                var cur: File? = dir
                val parts = ArrayList<File>()
                while (cur != null) { parts += cur; cur = cur.parentFile }
                parts.reversed().forEach { out += Crumb(it.name.ifEmpty { "/" }, it, false) }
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

    private val _ui = MutableStateFlow(
        ExplorerUi(
            source = Source.Folder(Storage.internalRoot),
            sortBy = prefs.sortBy,
            asc = prefs.sortAsc,
            grid = prefs.grid,
            showHidden = prefs.showHidden,
            foldersFirst = prefs.foldersFirst,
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
            _ui.update { it.copy(volumes = v) }
        }
    }

    /** Recharge le contenu courant (dossier ou catégorie). */
    fun load(showSpinner: Boolean = true) {
        loadJob?.cancel()
        val s = _ui.value
        if (showSpinner) _ui.update { it.copy(loading = true) }
        loadJob = viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                when (val src = s.source) {
                    is Source.Folder -> FileOps.list(src.dir, s.showHidden)
                    is Source.Cat -> Categories.list(getApplication(), src.category)
                }
            }
            val sorted = when (s.source) {
                is Source.Cat -> if (s.sortBy == SortBy.DATE && !s.asc) items else FileOps.sort(items, s.sortBy, s.asc, false)
                is Source.Folder -> FileOps.sort(items, s.sortBy, s.asc, s.foldersFirst)
            }
            _ui.update { cur ->
                if (cur.source != s.source) cur
                else cur.copy(items = sorted, loading = false, selection = cur.selection.intersect(sorted.map { it.path }.toSet()))
            }
        }
    }

    private fun go(source: Source, push: Boolean = true) {
        val cur = _ui.value.source
        if (push && cur != source) history.addLast(cur)
        closeSearchInternal()
        _ui.update { it.copy(source = source, items = emptyList(), selection = emptySet()) }
        load()
    }

    fun openDir(dir: File) = go(Source.Folder(dir))

    /** Ouvre un dossier depuis l'accueil : l'historique repart de la racine de son volume. */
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

    fun openCrumb(crumb: Crumb) = go(Source.Folder(crumb.dir))

    /** Retour : sélection → recherche → historique → dossier parent. Renvoie false si rien à faire. */
    fun back(): Boolean {
        val s = _ui.value
        if (s.selectionMode) { clearSelection(); return true }
        if (s.searching) { closeSearch(); return true }
        val prev = history.removeLastOrNull()
        if (prev != null) { go(prev, push = false); return true }
        val dir = s.currentDir ?: return false
        val vol = Storage.volumeOf(s.volumes, dir)
        if (vol != null && dir != vol.root) {
            dir.parentFile?.let { go(Source.Folder(it), push = false); return true }
        }
        return false
    }

    val canGoBack: Boolean
        get() {
            val s = _ui.value
            if (history.isNotEmpty()) return true
            val dir = s.currentDir ?: return false
            val vol = Storage.volumeOf(s.volumes, dir)
            return vol != null && dir != vol.root
        }

    // --- Sélection -------------------------------------------------------------------------

    fun toggleSelect(item: FileItem) = _ui.update {
        val sel = if (item.path in it.selection) it.selection - item.path else it.selection + item.path
        it.copy(selection = sel)
    }

    fun selectAll() = _ui.update { s ->
        val all = s.shown.map { it.path }.toSet()
        s.copy(selection = if (s.selection.size == all.size) emptySet() else all)
    }

    fun clearSelection() = _ui.update { it.copy(selection = emptySet()) }

    // --- Copier / déplacer / coller ----------------------------------------------------------

    fun putInClip(items: List<FileItem>, move: Boolean) {
        val s = _ui.value
        val files = items.map { it.file }
        val from = when (val src = s.source) {
            is Source.Folder -> s.title
            is Source.Cat -> src.category.label
        }
        _ui.update { it.copy(clip = Clip(files, move, from, items.sumOf { i -> i.size }), selection = emptySet()) }
        viewModelScope.launch {
            val total = withContext(Dispatchers.IO) { FileOps.totalSize(files) }
            _ui.update { cur -> cur.clip?.let { c -> if (c.files == files) cur.copy(clip = c.copy(totalSize = total)) else cur } ?: cur }
        }
    }

    fun cancelClip() = _ui.update { it.copy(clip = null) }

    fun paste() {
        val s = _ui.value
        val clip = s.clip ?: return
        val dest = s.currentDir ?: run { toast("Ouvre un dossier pour y coller"); return }
        if (opJob?.isActive == true) return
        val verb = if (clip.move) "Déplacement" else "Copie"
        _ui.update { it.copy(clip = null, op = OpProgress(verb, 0f, "")) }
        opJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    var last = 0L
                    FileOps.copyOrMove(clip.files, dest, clip.move) { done, total, name ->
                        val now = System.currentTimeMillis()
                        if (now - last > 120 || done == total) {
                            last = now
                            _ui.update { it.copy(op = OpProgress(verb, done.toFloat() / total, name)) }
                        }
                    }
                }
            }
            _ui.update { it.copy(op = null) }
            result.onSuccess { n ->
                toast(if (clip.move) "${plural(n)} déplacé${if (n > 1) "s" else ""}" else "${plural(n)} copié${if (n > 1) "s" else ""}")
            }.onFailure { e ->
                if (e !is kotlinx.coroutines.CancellationException) toast("Échec : ${e.message}")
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

    // --- Autres opérations -------------------------------------------------------------------

    fun delete(items: List<FileItem>) {
        viewModelScope.launch {
            val n = withContext(Dispatchers.IO) { FileOps.delete(items.map { it.file }) }
            _ui.update { it.copy(selection = emptySet()) }
            toast(if (n == items.size) "${plural(n)} supprimé${if (n > 1) "s" else ""}" else "$n sur ${items.size} supprimés")
            refreshAfterChange()
        }
    }

    fun rename(item: FileItem, newName: String) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { FileOps.rename(item.file, newName) } != null
            if (!ok) toast("Impossible de renommer : ce nom existe déjà ou n'est pas valide")
            _ui.update { it.copy(selection = emptySet()) }
            refreshAfterChange()
        }
    }

    fun mkdir(name: String) {
        val dir = _ui.value.currentDir ?: return
        viewModelScope.launch {
            val created = withContext(Dispatchers.IO) { FileOps.mkdir(dir, name) }
            if (created == null) toast("Impossible de créer ce dossier") else load(showSpinner = false)
        }
    }

    private fun refreshAfterChange() {
        if (_ui.value.searching) runSearch(_ui.value.query) else load(showSpinner = false)
    }

    // --- Tri et affichage --------------------------------------------------------------------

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

    // --- Recherche ---------------------------------------------------------------------------

    fun openSearch() = _ui.update { it.copy(searching = true, query = "", results = null, selection = emptySet()) }

    fun closeSearch() {
        closeSearchInternal()
    }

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
                    is Source.Cat -> s.items.filter { it.name.contains(q.trim(), ignoreCase = true) }
                }
            }
            _ui.update { it.copy(results = FileOps.sort(found, it.sortBy, it.asc, it.foldersFirst), loading = false) }
        }
    }

    // --- Messages ----------------------------------------------------------------------------

    private fun toast(text: String) = _ui.update { it.copy(message = text) }

    fun consumeMessage() = _ui.update { it.copy(message = null) }

    private fun plural(n: Int) = if (n > 1) "$n éléments" else "$n élément"
}
