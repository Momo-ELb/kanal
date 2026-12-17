package be.elbejjati.filezz.app.ui.tools

import be.elbejjati.filezz.app.util.tr

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import be.elbejjati.filezz.app.data.Analysis
import be.elbejjati.filezz.app.data.Analyzer
import be.elbejjati.filezz.app.data.DupGroup
import be.elbejjati.filezz.app.data.Duplicates
import be.elbejjati.filezz.app.data.FileItem
import be.elbejjati.filezz.app.data.Junk
import be.elbejjati.filezz.app.data.JunkGroup
import be.elbejjati.filezz.app.data.JunkKind
import be.elbejjati.filezz.app.data.KeepPolicy
import be.elbejjati.filezz.app.data.Storage
import be.elbejjati.filezz.app.data.Volume
import be.elbejjati.filezz.app.util.Fmt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Derniers résultats connus, affichés sur les tuiles de l'accueil. */
object ToolsCache {
    @Volatile var duplicatesWasted: Long? = null
    @Volatile var junkBytes: Long? = null
}

// ---------------------------------------------------------------------------------------------

data class AnalysisUi(
    val scanning: Boolean = false,
    val files: Int = 0,
    val current: String = "",
    val result: Analysis? = null,
    val volume: Volume? = null,
    val message: String? = null,
)

class AnalysisViewModel(app: Application) : AndroidViewModel(app) {
    private val _ui = MutableStateFlow(AnalysisUi())
    val ui: StateFlow<AnalysisUi> = _ui.asStateFlow()
    private var job: Job? = null

    fun start() {
        job?.cancel()
        _ui.update { it.copy(scanning = true, files = 0, current = "") }
        job = viewModelScope.launch {
            val vol = withContext(Dispatchers.IO) { Storage.volumes(getApplication()).firstOrNull() }
            val r = withContext(Dispatchers.IO) {
                Analyzer.scan(Storage.internalRoot) { n, cur -> _ui.update { it.copy(files = n, current = cur) } }
            }
            _ui.update { it.copy(scanning = false, result = r, volume = vol) }
        }
    }

    fun delete(item: FileItem) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { item.file.delete() }
            if (ok) {
                _ui.update { s ->
                    val r = s.result ?: return@update s
                    s.copy(
                        result = r.copy(largest = r.largest.filterNot { it.path == item.path }, scannedBytes = r.scannedBytes - item.size),
                        message = tr("« %1\$s » supprimé · %2\$s libérés", item.name, Fmt.size(item.size)),
                    )
                }
            } else _ui.update { it.copy(message = tr("Impossible de supprimer « %1\$s »", item.name)) }
        }
    }

    fun consumeMessage() = _ui.update { it.copy(message = null) }
}

// ---------------------------------------------------------------------------------------------

data class DuplicatesUi(
    val scanning: Boolean = false,
    val phase: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val groups: List<DupGroup>? = null,
    val selected: Set<String> = emptySet(),
    val policy: KeepPolicy = KeepPolicy.OLDEST,
    val deleting: Boolean = false,
    val message: String? = null,
) {
    val selectedBytes: Long
        get() = groups.orEmpty().sumOf { g -> g.size * g.files.count { it.path in selected } }
    val extraCopies: Int get() = groups.orEmpty().sumOf { it.files.size - 1 }
}

class DuplicatesViewModel(app: Application) : AndroidViewModel(app) {
    private val _ui = MutableStateFlow(DuplicatesUi())
    val ui: StateFlow<DuplicatesUi> = _ui.asStateFlow()
    private var job: Job? = null

    fun start() {
        job?.cancel()
        _ui.update { it.copy(scanning = true, phase = tr("Inventaire"), done = 0, total = 0) }
        job = viewModelScope.launch {
            val groups = withContext(Dispatchers.IO) {
                Duplicates.find(Storage.internalRoot) { phase, done, total -> _ui.update { it.copy(phase = phase, done = done, total = total) } }
            }
            ToolsCache.duplicatesWasted = groups.sumOf { it.wasted }
            _ui.update { it.copy(scanning = false, groups = groups, selected = Duplicates.selectToDelete(groups, it.policy)) }
        }
    }

    fun setPolicy(p: KeepPolicy) = _ui.update { it.copy(policy = p, selected = Duplicates.selectToDelete(it.groups.orEmpty(), p)) }

    fun toggle(path: String) = _ui.update { s ->
        val group = s.groups?.firstOrNull { g -> g.files.any { it.path == path } } ?: return@update s
        val next = if (path in s.selected) s.selected - path else s.selected + path
        // Toujours garder au moins une copie par groupe.
        if (group.files.all { it.path in next }) s.copy(message = tr("Garde au moins une copie de chaque fichier")) else s.copy(selected = next)
    }

    fun deleteSelected() {
        val s = _ui.value
        val paths = s.selected
        if (paths.isEmpty()) return
        _ui.update { it.copy(deleting = true) }
        viewModelScope.launch {
            val freed = s.selectedBytes
            val deleted = withContext(Dispatchers.IO) { paths.filter { File(it).delete() }.toSet() }
            val groups = s.groups.orEmpty()
                .map { g -> g.copy(files = g.files.filterNot { it.path in deleted }) }
                .filter { it.files.size > 1 }
            ToolsCache.duplicatesWasted = groups.sumOf { it.wasted }
            _ui.update {
                it.copy(
                    deleting = false, groups = groups, selected = Duplicates.selectToDelete(groups, it.policy),
                    message = tr("%1\$s copie%2\$s supprimée%3\$s · %4\$s libérés", deleted.size, if (deleted.size > 1) "s" else "", if (deleted.size > 1) "s" else "", Fmt.size(freed)),
                )
            }
        }
    }

    fun consumeMessage() = _ui.update { it.copy(message = null) }
}

// ---------------------------------------------------------------------------------------------

data class CleanerUi(
    val scanning: Boolean = false,
    val groups: List<JunkGroup>? = null,
    val checked: Set<JunkKind> = JunkKind.entries.toSet() - JunkKind.LOGS,
    val expanded: Set<JunkKind> = emptySet(),
    val cleaning: Boolean = false,
    val message: String? = null,
) {
    val checkedBytes: Long get() = groups.orEmpty().filter { it.kind in checked }.sumOf { it.bytes }
    val checkedCount: Int get() = groups.orEmpty().filter { it.kind in checked }.sumOf { it.files.size }
}

class CleanerViewModel(app: Application) : AndroidViewModel(app) {
    private val _ui = MutableStateFlow(CleanerUi())
    val ui: StateFlow<CleanerUi> = _ui.asStateFlow()
    private var job: Job? = null

    fun start() {
        job?.cancel()
        _ui.update { it.copy(scanning = true) }
        job = viewModelScope.launch {
            val checker = Junk.installedChecker(getApplication())
            val groups = try {
                withContext(Dispatchers.IO) { Junk.scan(Storage.internalRoot, checker) }
            } catch (e: CancellationException) {
                throw e
            }
            ToolsCache.junkBytes = groups.filter { it.kind != JunkKind.LOGS }.sumOf { it.bytes }
            _ui.update { it.copy(scanning = false, groups = groups) }
        }
    }

    fun toggle(kind: JunkKind) = _ui.update { it.copy(checked = if (kind in it.checked) it.checked - kind else it.checked + kind) }

    fun expand(kind: JunkKind) = _ui.update { it.copy(expanded = if (kind in it.expanded) it.expanded - kind else it.expanded + kind) }

    fun clean() {
        val s = _ui.value
        val chosen = s.groups.orEmpty().filter { it.kind in s.checked }
        if (chosen.isEmpty()) return
        _ui.update { it.copy(cleaning = true) }
        viewModelScope.launch {
            val freed = s.checkedBytes
            val n = withContext(Dispatchers.IO) { Junk.clean(chosen) }
            _ui.update { it.copy(cleaning = false, message = tr("%1\$s supprimé%2\$s · %3\$s libérés", Fmt.count(n), if (n > 1) "s" else "", Fmt.size(freed))) }
            start()
        }
    }

    fun consumeMessage() = _ui.update { it.copy(message = null) }
}
