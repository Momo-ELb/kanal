package be.elbejjati.filezz.app.data

import be.elbejjati.filezz.app.util.tr

import android.webkit.MimeTypeMap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.util.Locale

enum class Kind { DIR, IMAGE, VIDEO, AUDIO, DOC, APK, ARCHIVE, OTHER }

enum class SortBy(private val labelSrc: () -> String) { NAME({ tr("Nom") }), DATE({ tr("Date") }), SIZE({ tr("Taille") }), TYPE({ tr("Type") });
    val label: String get() = labelSrc()
}

/** D'où vient un élément : stockage du téléphone, intérieur d'une archive, ou partage SMB. */
/** D'où vient un élément : le téléphone, l'intérieur d'une archive, ou une connexion (SMB, FTP, SFTP, WebDAV). */
enum class Origin { LOCAL, ARCHIVE, REMOTE }

data class FileItem(
    val file: File,
    val name: String,
    val isDir: Boolean,
    val size: Long,
    val modified: Long,
    val kind: Kind,
    val childCount: Int,
    val hidden: Boolean,
    val origin: Origin = Origin.LOCAL,
    /** Chemin dans l'archive (« Toiture/IMG.jpg ») ou sur le serveur SMB (« Photos/2026/IMG.jpg »). */
    val ref: String = "",
) {
    val path: String get() = file.absolutePath
    val extension: String get() = if (isDir) "" else name.substringAfterLast('.', "").lowercase(Locale.ROOT)

    companion object {
        fun of(file: File, countChildren: Boolean = true): FileItem {
            val dir = file.isDirectory
            return FileItem(
                file = file,
                name = file.name.ifEmpty { file.absolutePath },
                isDir = dir,
                size = if (dir) 0L else file.length(),
                modified = file.lastModified(),
                kind = Kinds.of(file.name, dir),
                childCount = if (dir && countChildren) (file.list()?.size ?: 0) else 0,
                hidden = file.name.startsWith("."),
            )
        }
    }
}

object Kinds {
    private val images = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "svg", "avif", "dng")
    private val videos = setOf("mp4", "mkv", "mov", "avi", "webm", "3gp", "m4v", "wmv", "flv", "ts")
    private val audios = setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma", "amr", "mid")
    private val docs = setOf(
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "txt", "md", "csv",
        "rtf", "epub", "json", "xml", "html", "htm", "log",
    )
    private val archives = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz")

    fun of(name: String, isDir: Boolean): Kind {
        if (isDir) return Kind.DIR
        return when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
            in images -> Kind.IMAGE
            in videos -> Kind.VIDEO
            in audios -> Kind.AUDIO
            in docs -> Kind.DOC
            "apk", "apks", "xapk" -> Kind.APK
            in archives -> Kind.ARCHIVE
            else -> Kind.OTHER
        }
    }

    fun mime(file: File): String {
        val ext = file.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext == "apk") return "application/vnd.android.package-archive"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
    }

    fun label(kind: Kind, ext: String): String = when (kind) {
        Kind.DIR -> tr("Dossier")
        Kind.APK -> tr("Application Android")
        else -> if (ext.isNotEmpty()) ext.uppercase(Locale.ROOT) else tr("Fichier")
    }
}

object FileOps {

    fun list(dir: File, showHidden: Boolean): List<FileItem> {
        val children = dir.listFiles() ?: return emptyList()
        return children.asSequence()
            .filter { showHidden || !it.name.startsWith(".") }
            .map { FileItem.of(it) }
            .toList()
    }

    fun sort(items: List<FileItem>, by: SortBy, asc: Boolean, foldersFirst: Boolean = true): List<FileItem> {
        val cmp: Comparator<FileItem> = when (by) {
            SortBy.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortBy.DATE -> compareBy { it.modified }
            SortBy.SIZE -> compareBy<FileItem> { if (it.isDir) it.childCount.toLong() else it.size }
            SortBy.TYPE -> compareBy<FileItem> { it.extension }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }
        val ordered = if (asc) cmp else cmp.reversed()
        return if (foldersFirst) items.sortedWith(compareByDescending<FileItem> { it.isDir }.then(ordered))
        else items.sortedWith(ordered)
    }

    /** Taille totale (récursive) d'une liste de fichiers et dossiers. */
    fun totalSize(files: List<File>): Long = files.sumOf { f ->
        if (f.isDirectory) f.walkTopDown().filter { it.isFile }.sumOf { it.length() } else f.length()
    }

    /**
     * Vrai si [name] désigne un élément d'un dossier, et rien d'autre : pas de « .. », de « / » ni de caractère nul.
     * À vérifier pour tout nom venu d'ailleurs (serveur, index sur une clé USB) avant d'en faire un chemin.
     */
    fun isPlainName(name: String): Boolean = name.isNotBlank() && name != "." && name != ".." && name.none { it == '/' || it == '\u0000' }

    /** "nom (2).ext" si "nom.ext" existe déjà dans [dir]. */
    fun uniqueTarget(dir: File, name: String): File {
        var target = File(dir, name)
        if (!target.exists()) return target
        val dot = name.lastIndexOf('.')
        val hasExt = dot > 0 && !File(dir, name).isDirectory
        val base = if (hasExt) name.substring(0, dot) else name
        val ext = if (hasExt) name.substring(dot) else ""
        var i = 2
        while (target.exists()) {
            target = File(dir, "$base ($i)$ext")
            i++
        }
        return target
    }

    fun isInside(child: File, parent: File): Boolean {
        val c = child.canonicalPath
        val p = parent.canonicalPath
        return c == p || c.startsWith("$p/")
    }

    /**
     * Copie ou déplace [sources] dans [destDir]. [onProgress] reçoit (octets faits, octets totaux, nom en cours).
     * Renvoie le nombre d'éléments traités.
     */
    suspend fun copyOrMove(
        sources: List<File>,
        destDir: File,
        move: Boolean,
        onProgress: (Long, Long, String) -> Unit,
    ): Int {
        for (src in sources) {
            if (src.isDirectory && isInside(destDir, src)) {
                throw IOException(tr("Impossible de copier « %1\$s » dans lui-même", src.name))
            }
        }
        val total = totalSize(sources).coerceAtLeast(1L)
        var done = 0L
        var count = 0
        for (src in sources) {
            currentCoroutineContext().ensureActive()
            if (move && src.parentFile?.canonicalPath == destDir.canonicalPath) { count++; continue }
            val target = uniqueTarget(destDir, src.name)
            if (move && src.renameTo(target)) {
                done += if (src.isDirectory) 0L else target.length()
                onProgress(done, total, src.name)
                count++
                continue
            }
            done = copyRecursive(src, target, done, total, onProgress)
            if (move) src.deleteRecursively()
            count++
        }
        onProgress(total, total, "")
        return count
    }

    private suspend fun copyRecursive(
        src: File,
        target: File,
        doneStart: Long,
        total: Long,
        onProgress: (Long, Long, String) -> Unit,
    ): Long {
        var done = doneStart
        if (src.isDirectory) {
            if (!target.exists() && !target.mkdirs()) throw IOException(tr("Impossible de créer « %1\$s »", target.name))
            src.listFiles()?.forEach { child ->
                done = copyRecursive(child, File(target, child.name), done, total, onProgress)
            }
            target.setLastModified(src.lastModified())
            return done
        }
        val buffer = ByteArray(256 * 1024)
        src.inputStream().use { input ->
            target.outputStream().use { output ->
                var lastReport = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    done += read
                    if (done - lastReport > 512 * 1024) {
                        lastReport = done
                        onProgress(done, total, src.name)
                    }
                }
            }
        }
        target.setLastModified(src.lastModified())
        onProgress(done, total, src.name)
        return done
    }

    fun delete(files: List<File>): Int = files.count { it.deleteRecursively() }

    fun rename(file: File, newName: String): File? {
        val clean = newName.trim()
        if (clean.isEmpty() || clean.contains('/')) return null
        val target = File(file.parentFile, clean)
        if (target.exists()) return null
        return if (file.renameTo(target)) target else null
    }

    fun mkdir(parent: File, name: String): File? {
        val clean = name.trim()
        if (clean.isEmpty() || clean.contains('/')) return null
        val dir = File(parent, clean)
        if (dir.exists()) return null
        return if (dir.mkdirs()) dir else null
    }

    /** Recherche par nom sous [root], limitée à [limit] résultats. */
    suspend fun search(root: File, query: String, showHidden: Boolean, limit: Int = 500): List<FileItem> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return emptyList()
        val out = ArrayList<FileItem>()
        val walker = root.walkTopDown().onEnter { showHidden || !it.name.startsWith(".") || it == root }
        for (f in walker) {
            currentCoroutineContext().ensureActive()
            if (f == root) continue
            if (!showHidden && f.name.startsWith(".")) continue
            if (f.name.lowercase(Locale.ROOT).contains(q)) {
                out += FileItem.of(f, countChildren = true)
                if (out.size >= limit) break
            }
        }
        return out
    }
}
