package be.elbejjati.filezz.app.data

import be.elbejjati.filezz.app.util.tr

import android.content.Context
import android.provider.MediaStore
import java.io.File

enum class Category(private val labelSrc: () -> String, val kind: Kind) {
    IMAGES({ tr("Images") }, Kind.IMAGE),
    VIDEOS({ tr("Vidéos") }, Kind.VIDEO),
    AUDIO({ tr("Audio") }, Kind.AUDIO),
    DOCUMENTS({ tr("Documents") }, Kind.DOC),
    APK({ "APK" }, Kind.APK),
    ARCHIVES({ tr("Archives") }, Kind.ARCHIVE);
    val label: String get() = labelSrc()
}

data class CategoryStat(val count: Int, val bytes: Long)

/** Catégories de fichiers, lues dans l'index MediaStore (rapide, sans parcourir le disque). */
@Suppress("DEPRECATION") // La colonne DATA reste la seule façon d'obtenir le chemin réel.
object Categories {

    private val uri = MediaStore.Files.getContentUri("external")
    private const val DATA = MediaStore.Files.FileColumns.DATA
    private const val SIZE = MediaStore.Files.FileColumns.SIZE
    private const val MODIFIED = MediaStore.Files.FileColumns.DATE_MODIFIED
    private const val MEDIA_TYPE = MediaStore.Files.FileColumns.MEDIA_TYPE
    private const val MIME = MediaStore.Files.FileColumns.MIME_TYPE

    private fun selection(cat: Category): String = when (cat) {
        Category.IMAGES -> "$MEDIA_TYPE = ${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}"
        Category.VIDEOS -> "$MEDIA_TYPE = ${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO}"
        Category.AUDIO -> "$MEDIA_TYPE = ${MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO}"
        Category.DOCUMENTS -> listOf(
            "$MIME = 'application/pdf'",
            "$MIME = 'application/msword'",
            "$MIME LIKE 'application/vnd.openxmlformats-officedocument%'",
            "$MIME LIKE 'application/vnd.ms-%'",
            "$MIME LIKE 'application/vnd.oasis.opendocument%'",
            "$MIME = 'text/plain'",
            "$MIME = 'text/csv'",
            "$MIME = 'application/rtf'",
            "$MIME = 'application/epub+zip'",
        ).joinToString(" OR ", "(", ")")
        Category.APK -> "($DATA LIKE '%.apk' OR $DATA LIKE '%.apks' OR $DATA LIKE '%.xapk')"
        Category.ARCHIVES -> listOf("zip", "rar", "7z", "tar", "gz", "tgz")
            .joinToString(" OR ", "(", ")") { "$DATA LIKE '%.$it'" }
    }

    fun list(context: Context, cat: Category, limit: Int = 2000): List<FileItem> {
        val out = ArrayList<FileItem>()
        runCatching {
            context.contentResolver.query(uri, arrayOf(DATA, SIZE, MODIFIED), selection(cat), null, "$MODIFIED DESC")
                ?.use { c ->
                    val iData = c.getColumnIndexOrThrow(DATA)
                    while (c.moveToNext() && out.size < limit) {
                        val path = c.getString(iData) ?: continue
                        val f = File(path)
                        if (!f.isFile) continue
                        out += FileItem.of(f, countChildren = false)
                    }
                }
        }
        return out
    }

    fun stats(context: Context): Map<Category, CategoryStat> = Category.entries.associateWith { cat ->
        var count = 0
        var bytes = 0L
        runCatching {
            context.contentResolver.query(uri, arrayOf(SIZE), selection(cat), null, null)?.use { c ->
                val iSize = c.getColumnIndexOrThrow(SIZE)
                while (c.moveToNext()) {
                    count++
                    bytes += c.getLong(iSize)
                }
            }
        }
        CategoryStat(count, bytes)
    }
}
