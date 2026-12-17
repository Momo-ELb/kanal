package be.elbejjati.filezz.app.data

import be.elbejjati.filezz.app.util.tr

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Locale
import java.util.PriorityQueue

// ---------------------------------------------------------------------------------------------
// Analyse du stockage
// ---------------------------------------------------------------------------------------------

data class FolderSize(val dir: File, val bytes: Long, val files: Int)

data class Analysis(
    val root: File,
    val scannedBytes: Long,
    val fileCount: Int,
    val byKind: Map<Kind, Long>,
    val topFolders: List<FolderSize>,
    val largest: List<FileItem>,
)

object Analyzer {
    /**
     * Parcourt tout [root] : taille par type de fichier, par dossier de premier niveau, et les [topN] plus gros fichiers.
     * [onProgress] reçoit (fichiers vus, dossier de premier niveau en cours).
     */
    suspend fun scan(root: File, topN: Int = 50, onProgress: (Int, String) -> Unit = { _, _ -> }): Analysis {
        val byKind = HashMap<Kind, Long>()
        val folderBytes = HashMap<String, Long>()
        val folderFiles = HashMap<String, Int>()
        val heap = PriorityQueue<FileItem>(topN + 1, compareBy { it.size })
        var count = 0
        var total = 0L
        val rootPath = root.absolutePath.trimEnd('/')
        val ctx = currentCoroutineContext()
        for (f in root.walkTopDown().onFail { _, _ -> }) {
            ctx.ensureActive()
            if (!f.isFile) continue
            val len = f.length()
            count++
            total += len
            val kind = Kinds.of(f.name, false)
            byKind[kind] = (byKind[kind] ?: 0L) + len
            val rel = f.absolutePath.removePrefix(rootPath).trimStart('/')
            val top = if (rel.contains('/')) rel.substringBefore('/') else ""
            folderBytes[top] = (folderBytes[top] ?: 0L) + len
            folderFiles[top] = (folderFiles[top] ?: 0) + 1
            if (heap.size < topN) heap.add(FileItem.of(f, countChildren = false))
            else if (len > heap.peek()!!.size) { heap.poll(); heap.add(FileItem.of(f, countChildren = false)) }
            if (count % 400 == 0) onProgress(count, top)
        }
        onProgress(count, "")
        val folders = folderBytes.filterKeys { it.isNotEmpty() }
            .map { (name, bytes) -> FolderSize(File(root, name), bytes, folderFiles[name] ?: 0) }
            .sortedByDescending { it.bytes }
            .take(10)
        return Analysis(root, total, count, byKind, folders, heap.sortedByDescending { it.size })
    }
}

// ---------------------------------------------------------------------------------------------
// Doublons
// ---------------------------------------------------------------------------------------------

data class DupGroup(val size: Long, val files: List<FileItem>) {
    val wasted: Long get() = size * (files.size - 1)
}

enum class KeepPolicy(private val labelSrc: () -> String) { OLDEST({ tr("le plus ancien") }), NEWEST({ tr("le plus récent") });
    val label: String get() = labelSrc()
}

object Duplicates {
    private const val CHUNK = 16 * 1024

    /**
     * Fichiers au contenu identique sous [root] : regroupés par taille, puis par empreinte partielle
     * (début + fin), puis par SHA-256 complet. Les dossiers cachés (caches, miniatures) sont ignorés.
     * [onProgress] reçoit (étape, fait, total).
     */
    suspend fun find(root: File, minSize: Long = 1, onProgress: (String, Int, Int) -> Unit = { _, _, _ -> }): List<DupGroup> {
        val ctx = currentCoroutineContext()
        val bySize = HashMap<Long, MutableList<File>>()
        var seen = 0
        val walker = root.walkTopDown()
            .onEnter { it == root || !(it.name.startsWith(".") || (it.parentFile == root && it.name == "Android")) }
            .onFail { _, _ -> }
        for (f in walker) {
            ctx.ensureActive()
            if (!f.isFile || f.name.startsWith(".")) continue
            val len = f.length()
            if (len < minSize) continue
            bySize.getOrPut(len) { ArrayList(2) }.add(f)
            if (++seen % 400 == 0) onProgress(tr("Inventaire"), seen, 0)
        }
        val candidates = bySize.filterValues { it.size > 1 }
        val total = candidates.values.sumOf { it.size }
        var done = 0
        val groups = ArrayList<DupGroup>()
        for ((size, files) in candidates) {
            ctx.ensureActive()
            // 1) empreinte partielle
            val byPartial = files.groupBy { partialHash(it, size) }.values.filter { it.size > 1 }
            for (same in byPartial) {
                // 2) empreinte complète (inutile si le fichier tient dans l'empreinte partielle)
                val confirmed = if (size <= 2L * CHUNK) listOf(same) else same.groupBy { fullHash(it) }.values.filter { it.size > 1 }
                confirmed.forEach { g -> groups += DupGroup(size, g.map { FileItem.of(it, countChildren = false) }) }
            }
            done += files.size
            onProgress(tr("Comparaison"), done, total)
        }
        return groups.sortedByDescending { it.wasted }
    }

    /** Copies à supprimer : toutes sauf une par groupe, selon [policy]. */
    fun selectToDelete(groups: List<DupGroup>, policy: KeepPolicy): Set<String> = groups.flatMap { g ->
        val keep = when (policy) {
            KeepPolicy.OLDEST -> g.files.minByOrNull { it.modified }
            KeepPolicy.NEWEST -> g.files.maxByOrNull { it.modified }
        }
        g.files.filter { it.path != keep?.path }.map { it.path }
    }.toSet()

    private fun partialHash(f: File, size: Long): String = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        RandomAccessFile(f, "r").use { raf ->
            val buf = ByteArray(CHUNK)
            val n = raf.read(buf, 0, minOf(CHUNK.toLong(), size).toInt())
            if (n > 0) md.update(buf, 0, n)
            if (size > CHUNK) {
                raf.seek(maxOf(CHUNK.toLong(), size - CHUNK))
                val m = raf.read(buf)
                if (m > 0) md.update(buf, 0, m)
            }
        }
        md.digest().toHex()
    }.getOrElse { "err:" + f.absolutePath }

    private suspend fun fullHash(f: File): String {
        val ctx = currentCoroutineContext()
        return runCatching {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().buffered(256 * 1024).use { input ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    ctx.ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            md.digest().toHex()
        }.getOrElse { "err:" + f.absolutePath }
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}

// ---------------------------------------------------------------------------------------------
// Nettoyage (fichiers inutiles)
// ---------------------------------------------------------------------------------------------

enum class JunkKind(private val titleSrc: () -> String, private val descriptionSrc: () -> String) {
    INSTALLED_APKS({ tr("APK déjà installés") }, { tr("Fichiers d’installation d’apps déjà sur le téléphone") }),
    THUMBNAILS({ tr("Miniatures en cache") }, { tr("Dossiers .thumbnails, recréés au besoin") }),
    EMPTY_FILES({ tr("Fichiers vides") }, { tr("Fichiers de 0 octet") }),
    EMPTY_DIRS({ tr("Dossiers vides") }, { tr("Dossiers sans aucun contenu") }),
    LOGS({ tr("Journaux et temporaires") }, { tr("Fichiers .log et .tmp") });
    val title: String get() = titleSrc()
    val description: String get() = descriptionSrc()
}

data class JunkGroup(val kind: JunkKind, val files: List<File>, val bytes: Long)

object Junk {
    /** Dossiers standard d'Android : jamais signalés comme vides, Android les recrée. */
    private val standardRootDirs = setOf(
        "Android", "DCIM", "Download", "Documents", "Pictures", "Movies", "Music", "Alarms",
        "Notifications", "Podcasts", "Ringtones", "Recordings", "Audiobooks",
    )

    suspend fun scan(root: File, isInstalledApk: (File) -> Boolean): List<JunkGroup> {
        val ctx = currentCoroutineContext()
        val found = JunkKind.entries.associateWith { ArrayList<File>() }
        val walker = root.walkTopDown()
            // Ni Android/ (données des apps), ni la corbeille ni le coffre de Filezz (gérés à part).
            .onEnter { it == root || !((it.parentFile == root && it.name == "Android") || it.name == TrashStore.DIR || it.name == VaultStore.DIR) }
            .onFail { _, _ -> }
        for (f in walker) {
            ctx.ensureActive()
            if (f == root || f.name == TrashStore.DIR || f.name == VaultStore.DIR) continue
            if (f.isDirectory) {
                val protectedDir = f.parentFile == root && f.name in standardRootDirs
                if (!protectedDir && f.list()?.isEmpty() == true) found.getValue(JunkKind.EMPTY_DIRS) += f
                continue
            }
            val name = f.name.lowercase(Locale.ROOT)
            val inThumbs = generateSequence(f.parentFile) { it.parentFile }.takeWhile { it != root }.any { it.name == ".thumbnails" }
            when {
                inThumbs -> found.getValue(JunkKind.THUMBNAILS) += f
                f.length() == 0L && name != ".nomedia" -> found.getValue(JunkKind.EMPTY_FILES) += f
                name.endsWith(".log") || name.endsWith(".tmp") -> found.getValue(JunkKind.LOGS) += f
                name.endsWith(".apk") && isInstalledApk(f) -> found.getValue(JunkKind.INSTALLED_APKS) += f
            }
        }
        return found.map { (kind, files) -> JunkGroup(kind, files, files.sumOf { if (it.isFile) it.length() else 0L }) }
            .filter { it.files.isNotEmpty() }
    }

    /** Supprime les éléments des groupes choisis. Les dossiers ne sont retirés que s'ils sont toujours vides. */
    fun clean(groups: List<JunkGroup>): Int {
        var n = 0
        groups.flatMap { it.files }.sortedByDescending { it.absolutePath.length }.forEach { f ->
            val ok = if (f.isDirectory) (f.list()?.isEmpty() == true && f.delete()) else f.delete()
            if (ok) n++
        }
        return n
    }

    /** Vrai si l'APK correspond à une app installée en version égale ou plus récente. */
    fun installedChecker(context: Context): (File) -> Boolean = { f ->
        runCatching {
            val pm = context.packageManager
            @Suppress("DEPRECATION")
            val archive = pm.getPackageArchiveInfo(f.absolutePath, 0) ?: return@runCatching false
            @Suppress("DEPRECATION")
            val installed = pm.getPackageInfo(archive.packageName, 0)
            PackageInfoCompat.getLongVersionCode(installed) >= PackageInfoCompat.getLongVersionCode(archive)
        }.getOrDefault(false)
    }
}
