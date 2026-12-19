package be.elbejjati.filezz.app.data

import be.elbejjati.filezz.app.util.tr

import com.github.junrar.exception.RarException
import com.github.junrar.exception.UnsupportedRarV5Exception
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZMethodConfiguration
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipParameters
import org.tukaani.xz.LZMA2Options
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.zip.Deflater
import net.lingala.zip4j.model.enums.CompressionLevel as ZipLevel

enum class ArchiveFormat(val label: String, val extension: String, val canCreate: Boolean, val canEncrypt: Boolean) {
    ZIP("ZIP", "zip", true, true),
    SEVEN_Z("7z", "7z", true, true),
    TAR_GZ("TAR.GZ", "tar.gz", true, false),
    TAR("TAR", "tar", false, false),
    RAR("RAR", "rar", false, false);

    companion object {
        fun of(name: String): ArchiveFormat? {
            val n = name.lowercase(Locale.ROOT)
            return when {
                n.endsWith(".tar.gz") || n.endsWith(".tgz") -> TAR_GZ
                n.endsWith(".zip") -> ZIP
                n.endsWith(".7z") -> SEVEN_Z
                n.endsWith(".tar") -> TAR
                n.endsWith(".rar") -> RAR
                else -> null
            }
        }

        /** Nom sans extension d'archive : « photos.tar.gz » → « photos ». */
        fun baseName(name: String): String {
            val f = of(name) ?: return name.substringBeforeLast('.', name)
            val ext = if (f == TAR_GZ && name.lowercase(Locale.ROOT).endsWith(".tgz")) "tgz" else f.extension
            return name.dropLast(ext.length + 1).ifEmpty { name }
        }
    }
}

enum class Compression(private val labelSrc: () -> String) { FAST({ tr("Rapide") }), NORMAL({ tr("Normale") }), MAX({ tr("Maximale") });
    val label: String get() = labelSrc()
}

data class ArchiveEntry(val path: String, val isDir: Boolean, val size: Long, val modified: Long) {
    val name: String get() = path.substringAfterLast('/')
}

/** L'archive est chiffrée : il faut un mot de passe (ou celui donné est faux). */
class PasswordNeededException(val wrong: Boolean) :
    IOException(if (wrong) tr("Mot de passe incorrect") else tr("Cette archive est protégée par un mot de passe"))

class UnsupportedArchiveException(message: String) : IOException(message)

object Archives {

    fun isArchive(name: String) = ArchiveFormat.of(name) != null

    // --- Lister ---------------------------------------------------------------------------------

    /** Toutes les entrées de l'archive, dossiers intermédiaires compris (chemins sans « / » final). */
    fun list(file: File, password: String? = null): List<ArchiveEntry> {
        val raw = when (ArchiveFormat.of(file.name) ?: throw UnsupportedArchiveException(tr("Format d’archive inconnu"))) {
            ArchiveFormat.ZIP -> zip(file, password).use { z -> z.fileHeaders.map {
                ArchiveEntry(clean(it.fileName), it.isDirectory, it.uncompressedSize, it.lastModifiedTimeEpoch)
            } }
            ArchiveFormat.SEVEN_Z -> sevenZ(file, password).use { z -> z.entries.map {
                ArchiveEntry(clean(it.name), it.isDirectory, it.size, if (it.hasLastModifiedDate) it.lastModifiedDate.time else 0L)
            } }
            ArchiveFormat.TAR, ArchiveFormat.TAR_GZ -> tar(file).use { t ->
                generateSequence { t.nextEntry }.map { ArchiveEntry(clean(it.name), it.isDirectory, it.size, it.modTime.time) }.toList()
            }
            ArchiveFormat.RAR -> rar(file, password).use { r -> r.fileHeaders.map {
                ArchiveEntry(clean(it.fileName), it.isDirectory, it.fullUnpackSize, it.mTime?.time ?: 0L)
            } }
        }
        return withParents(raw.filter { it.path.isNotEmpty() })
    }

    /** Éléments directement sous [inner] (« » = racine), avec le nombre d'enfants des dossiers. */
    fun children(entries: List<ArchiveEntry>, inner: String): List<Pair<ArchiveEntry, Int>> {
        val prefix = if (inner.isEmpty()) "" else "$inner/"
        val counts = HashMap<String, Int>()
        val direct = ArrayList<ArchiveEntry>()
        for (e in entries) {
            if (!e.path.startsWith(prefix) || e.path == inner) continue
            val rest = e.path.substring(prefix.length)
            if (rest.isEmpty()) continue
            if (!rest.contains('/')) direct += e
            val parent = e.path.substringBeforeLast('/', "")
            counts[parent] = (counts[parent] ?: 0) + 1
        }
        return direct.map { it to (counts[it.path] ?: 0) }
    }

    fun isEncrypted(file: File): Boolean = runCatching {
        when (ArchiveFormat.of(file.name)) {
            ArchiveFormat.ZIP -> ZipFile(file).use { it.isEncrypted }
            ArchiveFormat.RAR -> com.github.junrar.Archive(file).use { it.isEncrypted || it.isPasswordProtected }
            ArchiveFormat.SEVEN_Z -> try {
                sevenZ(file, null).use { z ->
                    var encrypted = false
                    while (true) {
                        val e = z.nextEntry ?: break
                        if (e.isDirectory || !e.hasStream()) continue
                        encrypted = runCatching { e.contentMethods.any { it.method == SevenZMethod.AES256SHA256 } }.getOrDefault(false)
                        if (!encrypted) z.read(ByteArray(16)) // lève PasswordRequiredException si chiffré
                        break
                    }
                    encrypted
                }
            } catch (_: PasswordNeededException) {
                true
            } catch (_: PasswordRequiredException) {
                true
            }
            else -> false
        }
    }.getOrDefault(false)

    // --- Extraire -------------------------------------------------------------------------------

    /**
     * Extrait dans [dest]. [only] limite aux entrées choisies (fichiers ou dossiers, avec leur contenu) ;
     * [stripPrefix] retire un chemin de départ (extraire « Toiture/IMG.jpg » depuis « Toiture » donne « IMG.jpg »).
     * Renvoie le nombre de fichiers écrits. Refuse tout chemin qui sortirait de [dest].
     */
    suspend fun extract(
        file: File,
        dest: File,
        password: String? = null,
        only: Set<String>? = null,
        stripPrefix: String = "",
        onProgress: (Long, Long, String) -> Unit = { _, _, _ -> },
    ): Int {
        val ctx = currentCoroutineContext()
        val entries = list(file, password)
        fun wanted(path: String) = only == null || only.any { path == it || path.startsWith("$it/") }
        val total = entries.filter { !it.isDir && wanted(it.path) }.sumOf { it.size }.coerceAtLeast(1L)
        var done = 0L
        var count = 0
        // Dossier créé pour l'extraction : retiré si elle échoue (mot de passe faux, archive abîmée, annulation).
        val createdDest = !dest.exists()
        dest.mkdirs()
        val destRoot = dest.canonicalFile
        try {
            fun target(path: String): File {
                val rel = if (stripPrefix.isNotEmpty() && path.startsWith("$stripPrefix/")) path.removePrefix("$stripPrefix/") else path
                val t = File(destRoot, rel).canonicalFile
                if (t != destRoot && !t.path.startsWith(destRoot.path + File.separator)) {
                    throw IOException(tr("Chemin refusé dans l’archive : %1\$s", path))
                }
                return t
            }

            suspend fun write(path: String, input: InputStream, modified: Long) {
                val t = target(path)
                t.parentFile?.mkdirs()
                val buf = ByteArray(128 * 1024)
                t.outputStream().use { out ->
                    while (true) {
                        ctx.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        onProgress(done, total, path.substringAfterLast('/'))
                    }
                }
                if (modified > 0) t.setLastModified(modified)
                count++
            }

            // Dossiers d'abord, pour que les dossiers vides existent aussi.
            entries.filter { it.isDir && wanted(it.path) }.forEach { target(it.path).mkdirs() }

            when (ArchiveFormat.of(file.name)!!) {
                ArchiveFormat.ZIP -> zip(file, password).use { z ->
                    for (h in z.fileHeaders) {
                        val p = clean(h.fileName)
                        if (h.isDirectory || p.isEmpty() || !wanted(p)) continue
                        try {
                            z.getInputStream(h).use { write(p, it, h.lastModifiedTimeEpoch) }
                        } catch (e: ZipException) {
                            throw mapZip(e, password)
                        }
                    }
                }
                ArchiveFormat.SEVEN_Z -> sevenZ(file, password).use { z ->
                    while (true) {
                        val e = z.nextEntry ?: break
                        val p = clean(e.name)
                        if (e.isDirectory || p.isEmpty() || !wanted(p) || !e.hasStream()) continue
                        try {
                            write(p, object : InputStream() {
                                override fun read(): Int = z.read()
                                override fun read(b: ByteArray, off: Int, len: Int): Int = z.read(b, off, len)
                            }, if (e.hasLastModifiedDate) e.lastModifiedDate.time else 0L)
                        } catch (ex: IOException) {
                            if (ex is PasswordNeededException) throw ex
                            if (ex is PasswordRequiredException) throw PasswordNeededException(wrong = false)
                            if (password != null) throw PasswordNeededException(wrong = true)
                            throw ex
                        }
                    }
                }
                ArchiveFormat.TAR, ArchiveFormat.TAR_GZ -> tar(file).use { t ->
                    while (true) {
                        val e = t.nextEntry ?: break
                        val p = clean(e.name)
                        if (e.isDirectory || p.isEmpty() || !wanted(p) || !e.isFile) continue
                        write(p, object : InputStream() {
                            override fun read(): Int = t.read()
                            override fun read(b: ByteArray, off: Int, len: Int): Int = t.read(b, off, len)
                        }, e.modTime.time)
                    }
                }
                ArchiveFormat.RAR -> rar(file, password).use { r ->
                    for (h in r.fileHeaders) {
                        val p = clean(h.fileName)
                        if (h.isDirectory || p.isEmpty() || !wanted(p)) continue
                        try {
                            r.getInputStream(h).use { write(p, it, h.mTime?.time ?: 0L) }
                        } catch (e: IOException) {
                            if (h.isEncrypted) throw PasswordNeededException(wrong = password != null)
                            throw e
                        }
                    }
                }
            }
        } catch (e: Throwable) {
            if (createdDest) dest.deleteRecursively()
            throw e
        }
        onProgress(total, total, "")
        return count
    }

    // --- Créer ----------------------------------------------------------------------------------

    /** Compresse [sources] dans [dest] (ZIP chiffré AES-256 ou 7z chiffré si [password]). */
    suspend fun create(
        sources: List<File>,
        dest: File,
        format: ArchiveFormat,
        level: Compression = Compression.NORMAL,
        password: String? = null,
        onProgress: (Long, Long, String) -> Unit = { _, _, _ -> },
    ): File {
        require(format.canCreate) { tr("Création non prise en charge pour %1\$s", format.label) }
        val ctx = currentCoroutineContext()
        val files = sources.flatMap { src ->
            val base = src.parentFile
            src.walkTopDown().map { f -> f to f.relativeTo(base ?: src).invariantSeparatorsPath }
        }
        val total = files.filter { it.first.isFile }.sumOf { it.first.length() }.coerceAtLeast(1L)
        var done = 0L
        dest.parentFile?.mkdirs()
        if (dest.exists()) dest.delete()
        try {
            when (format) {
                ArchiveFormat.ZIP -> {
                    val zf = if (password.isNullOrEmpty()) ZipFile(dest) else ZipFile(dest, password.toCharArray())
                    zf.use { z ->
                        z.setCharset(Charsets.UTF_8)
                        val params = ZipParameters()
                        params.setCompressionMethod(CompressionMethod.DEFLATE)
                        params.setCompressionLevel(when (level) {
                            Compression.FAST -> ZipLevel.FASTEST
                            Compression.NORMAL -> ZipLevel.NORMAL
                            Compression.MAX -> ZipLevel.MAXIMUM
                        })
                        if (!password.isNullOrEmpty()) {
                            params.setEncryptFiles(true)
                            params.setEncryptionMethod(EncryptionMethod.AES)
                            params.setAesKeyStrength(AesKeyStrength.KEY_STRENGTH_256)
                        }
                        for ((f, name) in files) {
                            ctx.ensureActive()
                            if (f.isDirectory) continue
                            params.setFileNameInZip(name)
                            z.addFile(f, params)
                            done += f.length()
                            onProgress(done, total, f.name)
                        }
                        // Dossiers vides
                        files.filter { it.first.isDirectory && it.first.list()?.isEmpty() == true }.forEach { (_, name) ->
                            val dirParams = ZipParameters()
                            dirParams.setCompressionMethod(CompressionMethod.STORE)
                            dirParams.setFileNameInZip("$name/")
                            z.addStream(java.io.ByteArrayInputStream(ByteArray(0)), dirParams)
                        }
                    }
                }
                ArchiveFormat.SEVEN_Z -> {
                    val out = if (password.isNullOrEmpty()) SevenZOutputFile(dest) else SevenZOutputFile(dest, password.toCharArray())
                    out.use { z ->
                        val preset = when (level) { Compression.FAST -> 1; Compression.NORMAL -> 6; Compression.MAX -> 9 }
                        z.setContentMethods(listOf(SevenZMethodConfiguration(SevenZMethod.LZMA2, LZMA2Options(preset))))
                        val buf = ByteArray(128 * 1024)
                        for ((f, name) in files) {
                            ctx.ensureActive()
                            z.putArchiveEntry(z.createArchiveEntry(f, name))
                            if (f.isFile) {
                                f.inputStream().use { input ->
                                    while (true) {
                                        val n = input.read(buf)
                                        if (n < 0) break
                                        z.write(buf, 0, n)
                                        done += n
                                        onProgress(done, total, f.name)
                                    }
                                }
                            }
                            z.closeArchiveEntry()
                        }
                    }
                }
                ArchiveFormat.TAR_GZ -> {
                    val gz = GzipParameters()
                    gz.setCompressionLevel(when (level) {
                        Compression.FAST -> Deflater.BEST_SPEED
                        Compression.NORMAL -> Deflater.DEFAULT_COMPRESSION
                        Compression.MAX -> Deflater.BEST_COMPRESSION
                    })
                    TarArchiveOutputStream(GzipCompressorOutputStream(dest.outputStream().buffered(), gz)).use { t ->
                        t.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                        t.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
                        val buf = ByteArray(128 * 1024)
                        for ((f, name) in files) {
                            ctx.ensureActive()
                            t.putArchiveEntry(t.createArchiveEntry(f, if (f.isDirectory) "$name/" else name))
                            if (f.isFile) {
                                f.inputStream().use { input ->
                                    while (true) {
                                        val n = input.read(buf)
                                        if (n < 0) break
                                        t.write(buf, 0, n)
                                        done += n
                                        onProgress(done, total, f.name)
                                    }
                                }
                            }
                            t.closeArchiveEntry()
                        }
                    }
                }
                else -> throw UnsupportedArchiveException(tr("Création non prise en charge"))
            }
        } catch (e: Throwable) {
            dest.delete()
            throw e
        }
        onProgress(total, total, "")
        return dest
    }

    // --- Ouverture des formats ------------------------------------------------------------------

    private fun clean(name: String): String = name.replace('\\', '/').trim('/').removePrefix("./")

    private fun withParents(entries: List<ArchiveEntry>): List<ArchiveEntry> {
        val known = entries.associateBy { it.path }.toMutableMap()
        for (e in entries) {
            var p = e.path.substringBeforeLast('/', "")
            while (p.isNotEmpty() && p !in known) {
                known[p] = ArchiveEntry(p, true, 0L, e.modified)
                p = p.substringBeforeLast('/', "")
            }
        }
        return known.values.toList()
    }

    private fun zip(file: File, password: String?): ZipFile {
        val z = if (password.isNullOrEmpty()) ZipFile(file) else ZipFile(file, password.toCharArray())
        z.setCharset(Charsets.UTF_8)
        if (!z.isValidZipFile) throw UnsupportedArchiveException(tr("Archive ZIP illisible ou abîmée"))
        return z
    }

    private fun mapZip(e: ZipException, password: String?): IOException = when (e.type) {
        // zip4j signale aussi « pas de mot de passe » avec WRONG_PASSWORD.
        ZipException.Type.WRONG_PASSWORD -> PasswordNeededException(wrong = !password.isNullOrEmpty())
        else -> if (e.message?.contains("password", ignoreCase = true) == true) PasswordNeededException(wrong = password != null) else e
    }

    private fun sevenZ(file: File, password: String?): SevenZFile = try {
        val b = SevenZFile.builder().setFile(file)
        if (!password.isNullOrEmpty()) b.setPassword(password.toCharArray())
        b.get()
    } catch (e: PasswordRequiredException) {
        throw PasswordNeededException(wrong = false)
    } catch (e: IOException) {
        if (!password.isNullOrEmpty() && (e.message?.contains("password", true) == true || e.message?.contains("corrupt", true) == true)) {
            throw PasswordNeededException(wrong = true)
        }
        throw e
    }

    private fun tar(file: File): TarArchiveInputStream {
        val raw = BufferedInputStream(file.inputStream())
        val input: InputStream = if (ArchiveFormat.of(file.name) == ArchiveFormat.TAR_GZ) GzipCompressorInputStream(raw) else raw
        return TarArchiveInputStream(input)
    }

    private fun rar(file: File, password: String?): com.github.junrar.Archive = try {
        com.github.junrar.Archive(file, password)
    } catch (e: UnsupportedRarV5Exception) {
        throw UnsupportedArchiveException(tr("Les archives RAR 5 ne sont pas encore prises en charge (RAR 4 oui)"))
    } catch (e: RarException) {
        throw IOException(e.message ?: tr("Archive RAR illisible"), e)
    }
}
