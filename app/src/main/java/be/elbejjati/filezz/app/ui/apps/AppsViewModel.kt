package be.elbejjati.filezz.app.ui.apps

import be.elbejjati.filezz.app.util.tr

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import be.elbejjati.filezz.app.data.ApkExport
import be.elbejjati.filezz.app.data.InstalledApp
import be.elbejjati.filezz.app.data.Storage
import be.elbejjati.filezz.app.util.MediaScan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Collator
import java.util.Locale

enum class AppFilter(private val labelSrc: () -> String) { USER({ tr("Par toi") }), SYSTEM({ tr("Système") });
    val label: String get() = labelSrc()
}
enum class AppSort(private val labelSrc: () -> String) { NAME({ tr("Nom") }), SIZE({ tr("Taille") }), DATE({ tr("Date d’installation") });
    val label: String get() = labelSrc()
}

data class AppsUi(
    val loading: Boolean = true,
    val all: List<InstalledApp> = emptyList(),
    val filter: AppFilter = AppFilter.USER,
    val sort: AppSort = AppSort.NAME,
    val query: String = "",
    val searching: Boolean = false,
    val busy: String? = null,
    val message: String? = null,
    /** APK prêt à partager (exporté dans le cache). */
    val share: File? = null,
) {
    val userCount: Int get() = all.count { !it.system }
    val systemCount: Int get() = all.count { it.system }
    val shown: List<InstalledApp>
        get() {
            val base = all.filter { (it.system == (filter == AppFilter.SYSTEM)) && (query.isBlank() || it.label.contains(query.trim(), true) || it.packageName.contains(query.trim(), true)) }
            val collator = Collator.getInstance(Locale.FRENCH).apply { strength = Collator.PRIMARY }
            return when (sort) {
                AppSort.NAME -> base.sortedWith { a, b -> collator.compare(a.label, b.label) }
                AppSort.SIZE -> base.sortedByDescending { it.apkSize }
                AppSort.DATE -> base.sortedByDescending { it.installedAt }
            }
        }
}

object AppsRepo {
    /** Apps installées (avec QUERY_ALL_PACKAGES). Bloquant : à appeler sur Dispatchers.IO. */
    fun load(pm: PackageManager): List<InstalledApp> {
        @Suppress("DEPRECATION")
        val packages = if (Build.VERSION.SDK_INT >= 33) pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0)) else pm.getInstalledPackages(0)
        return packages.mapNotNull { p ->
            val ai = p.applicationInfo ?: return@mapNotNull null
            val src = ai.sourceDir ?: return@mapNotNull null
            val system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 && (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            InstalledApp(
                packageName = p.packageName,
                label = runCatching { ai.loadLabel(pm).toString() }.getOrDefault(p.packageName),
                versionName = p.versionName ?: "",
                versionCode = PackageInfoCompat.getLongVersionCode(p),
                apk = File(src),
                splits = ai.splitSourceDirs?.map { File(it) } ?: emptyList(),
                system = system,
                installedAt = p.firstInstallTime,
                updatedAt = p.lastUpdateTime,
            )
        }
    }

    fun exportDir(): File = File(Storage.internalRoot, "${Environment.DIRECTORY_DOWNLOADS}/Filezz")
}

class AppsViewModel(app: Application) : AndroidViewModel(app) {
    private val _ui = MutableStateFlow(AppsUi())
    val ui: StateFlow<AppsUi> = _ui.asStateFlow()

    fun load() {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { runCatching { AppsRepo.load(getApplication<Application>().packageManager) }.getOrDefault(emptyList()) }
            _ui.update { it.copy(loading = false, all = list) }
        }
    }

    fun setFilter(f: AppFilter) = _ui.update { it.copy(filter = f) }
    fun setSort(s: AppSort) = _ui.update { it.copy(sort = s) }
    fun setQuery(q: String) = _ui.update { it.copy(query = q) }
    fun setSearching(on: Boolean) = _ui.update { it.copy(searching = on, query = if (on) it.query else "") }
    fun consumeMessage() = _ui.update { it.copy(message = null) }
    fun consumeShare() = _ui.update { it.copy(share = null) }

    private fun name(a: InstalledApp) = ApkExport.fileName(a.label, a.versionName, a.splits.isNotEmpty())

    /** Copie l'APK dans Download/Filezz. */
    fun extract(a: InstalledApp) {
        if (_ui.value.busy != null) return
        _ui.update { it.copy(busy = tr("Extraction de %1\$s…", a.label)) }
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching { ApkExport.export(a.apk, a.splits, AppsRepo.exportDir(), name(a)).also { MediaScan.scan(getApplication(), listOf(it.absolutePath)) } }
            }
            _ui.update { s ->
                s.copy(busy = null, message = r.fold({ tr("Enregistré dans Download/Filezz/%1\$s", it.name) }, { tr("Extraction impossible : %1\$s", it.message) }))
            }
        }
    }

    /** Prépare l'APK dans le cache pour le partager. */
    fun share(a: InstalledApp) {
        if (_ui.value.busy != null) return
        _ui.update { it.copy(busy = tr("Préparation de %1\$s…", a.label)) }
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(getApplication<Application>().cacheDir, "apk-share").apply { deleteRecursively(); mkdirs() }
                    ApkExport.export(a.apk, a.splits, dir, name(a))
                }
            }
            _ui.update { s -> r.fold({ s.copy(busy = null, share = it) }, { s.copy(busy = null, message = tr("Partage impossible : %1\$s", it.message)) }) }
        }
    }
}
