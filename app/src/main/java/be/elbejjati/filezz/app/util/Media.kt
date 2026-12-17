package be.elbejjati.filezz.app.util

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import androidx.exifinterface.media.ExifInterface
import be.elbejjati.filezz.app.data.Kind
import be.elbejjati.filezz.app.data.Kinds
import be.elbejjati.filezz.app.data.Storage
import be.elbejjati.filezz.app.data.TrashStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** La corbeille de l'appareil : une par volume (stockage interne, cartes SD). */
object DeviceTrash {
    @Volatile private var store: TrashStore? = null

    fun get(context: Context): TrashStore = store ?: synchronized(this) {
        store ?: TrashStore({
            Storage.volumes(context.applicationContext).map { it.root }.ifEmpty { listOf(Storage.internalRoot) }
        }).also { store = it }
    }
}

object MediaScan {
    /** Prévient la galerie (MediaStore) que ces fichiers ont été ajoutés, déplacés ou supprimés. */
    fun scan(context: Context, paths: Collection<String>) {
        if (paths.isEmpty()) return
        runCatching { MediaScannerConnection.scanFile(context.applicationContext, paths.take(2000).toTypedArray(), null, null) }
    }

    /** Chemins des fichiers sous [files] (pour les dossiers), limités à [max]. */
    fun filesUnder(files: List<File>, max: Int = 2000): List<String> =
        files.asSequence().flatMap { f -> if (f.isDirectory) f.walkTopDown().filter { it.isFile } else sequenceOf(f) }
            .map { it.absolutePath }.take(max).toList()
}

/** Date de prise de vue : EXIF pour les photos, métadonnées pour les vidéos, sinon date du fichier. */
object TakenDates {
    private fun exifFormat() = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ROOT)

    fun of(file: File): Long {
        val kind = Kinds.of(file.name, file.isDirectory)
        val found = runCatching {
            when (kind) {
                Kind.IMAGE -> {
                    val exif = ExifInterface(file.absolutePath)
                    val s = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                    s?.let { exifFormat().parse(it)?.time }
                }
                Kind.VIDEO -> {
                    val r = MediaMetadataRetriever()
                    try {
                        r.setDataSource(file.absolutePath)
                        // « 20261102T141530.000Z »
                        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.let { raw ->
                            SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
                                .parse(raw.take(15))?.time
                        }
                    } finally {
                        runCatching { r.release() }
                    }
                }
                else -> null
            }
        }.getOrNull()
        return found?.takeIf { it > 0 } ?: file.lastModified()
    }
}
