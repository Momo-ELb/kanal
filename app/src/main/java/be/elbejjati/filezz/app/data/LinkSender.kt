package be.elbejjati.filezz.app.data

import be.elbejjati.filezz.app.util.tr

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

/** Envoi vers un appareil Filezz appairé, dans son dossier « Download/Filezz ». */
object LinkSender {

    data class Progress(val done: Long, val total: Long, val name: String, val index: Int, val count: Int)

    private data class Source(val name: String, val size: Long, val modified: Long, val open: () -> java.io.InputStream, val cleanup: () -> Unit = {})

    /** Fichiers et dossiers du téléphone. Renvoie le nombre d'éléments envoyés. */
    suspend fun sendFiles(conn: RemoteConn, files: List<File>, onProgress: (Progress) -> Unit): Int {
        val fs = FilezzLinkFs(conn)
        val dir = fs.inbox()
        val total = FileOps.totalSize(files).coerceAtLeast(1)
        var done = 0L
        files.forEachIndexed { i, f ->
            currentCoroutineContext().ensureActive()
            fs.upload(f, dir) { n, name -> done += n; onProgress(Progress(done, total, name, i + 1, files.size)) }
        }
        fs.received(files.size, dir)
        return files.size
    }

    /** Contenus partagés par une autre app (galerie, gestionnaire de fichiers) ou choisis dans le sélecteur. */
    suspend fun sendUris(context: Context, conn: RemoteConn, uris: List<Uri>, onProgress: (Progress) -> Unit): Int {
        val cr = context.contentResolver
        val sources = uris.mapIndexed { i, uri ->
            var name: String? = null
            var size = -1L
            if (uri.scheme == "file") {
                val f = File(uri.path ?: "")
                name = f.name
                size = f.length()
            } else {
                runCatching {
                    cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            name = c.getString(0)
                            if (!c.isNull(1)) size = c.getLong(1)
                        }
                    }
                }
            }
            val n = name?.takeIf { it.isNotBlank() } ?: "fichier-${i + 1}"
            if (size >= 0) {
                Source(n, size, 0L, { cr.openInputStream(uri) ?: error(tr("Lecture impossible : %1\$s", n)) })
            } else {
                // Taille inconnue : copie d'abord dans le cache (Filezz annonce toujours la taille de l'envoi).
                val tmp = File(context.cacheDir, "share-${System.nanoTime()}-$n")
                cr.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } } ?: error(tr("Lecture impossible : %1\$s", n))
                Source(n, tmp.length(), 0L, { tmp.inputStream() }, { tmp.delete() })
            }
        }
        val fs = FilezzLinkFs(conn)
        val dir = fs.inbox()
        val total = sources.sumOf { it.size }.coerceAtLeast(1)
        var done = 0L
        try {
            sources.forEachIndexed { i, s ->
                val ctx = currentCoroutineContext()
                ctx.ensureActive()
                s.open().buffered().use { input ->
                    fs.send(dir, s.name, s.size, s.modified, input) { n -> ctx.ensureActive(); done += n; onProgress(Progress(done, total, s.name, i + 1, sources.size)) }
                }
            }
        } finally {
            sources.forEach { runCatching { it.cleanup() } }
        }
        fs.received(sources.size, dir)
        return sources.size
    }
}
