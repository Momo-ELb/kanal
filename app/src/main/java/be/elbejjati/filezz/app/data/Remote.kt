package be.elbejjati.filezz.app.data

import be.elbejjati.filezz.app.util.tr

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPConnectionClosedException
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import org.apache.sshd.client.SshClient
import org.apache.sshd.client.config.hosts.HostConfigEntryResolver
import org.apache.sshd.client.keyverifier.ServerKeyVerifier
import org.apache.sshd.client.session.ClientSession
import org.apache.sshd.common.config.keys.KeyUtils
import org.apache.sshd.common.keyprovider.KeyIdentityProvider
import org.apache.sshd.sftp.client.SftpClient
import org.apache.sshd.sftp.client.SftpClientFactory
import org.apache.sshd.sftp.common.SftpConstants
import org.apache.sshd.sftp.common.SftpException
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.Closeable
import java.io.File
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.SocketException
import java.nio.file.attribute.FileTime
import java.text.SimpleDateFormat
import java.time.Duration
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

// =============================================================================================
// Connexions enregistrées (FTP, FTPS, SFTP, WebDAV). Les serveurs SMB gardent leur propre modèle (SmbServer).
// =============================================================================================

enum class ConnType(val label: String, val defaultPort: Int) {
    SMB("SMB", 445), FTP("FTP", 21), SFTP("SFTP", 22), WEBDAV("WebDAV", 443),
    /** Un autre appareil Filezz appairé (TV, téléphone) : sa page web avec un jeton, voir `FilezzLinkFs`. */
    FILEZZ("Filezz", 8080);

    companion object {
        /** Types proposés dans « Ajouter une connexion » (les appareils Filezz s'ajoutent par appairage). */
        val manual: List<ConnType> get() = listOf(SMB, FTP, SFTP, WEBDAV)
    }
}

/**
 * Une connexion vers un serveur FTP, SFTP ou WebDAV (Nextcloud…).
 * [path] : dossier de départ sur le serveur (vide : dossier d'accueil de l'utilisateur, ou racine).
 * [secure] : FTPS (TLS explicite) pour FTP, HTTPS pour WebDAV.
 * [hostKey] : empreinte SFTP acceptée à la première connexion (« SHA256:… »), vérifiée ensuite.
 */
data class RemoteConn(
    val id: String = UUID.randomUUID().toString(),
    val type: ConnType,
    val label: String,
    val host: String,
    val port: Int = type.defaultPort,
    val user: String = "",
    val password: String = "",
    val path: String = "",
    val secure: Boolean = type == ConnType.WEBDAV,
    val hostKey: String = "",
    /** Appareil Filezz : son genre (« tv », « phone », « tablet ») ; [user] porte son identifiant, [password] le jeton. */
    val kind: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("type", type.name).put("label", label).put("host", host).put("port", port)
        .put("user", user).put("password", password).put("path", path).put("secure", secure).put("hostKey", hostKey).put("kind", kind)

    companion object {
        fun fromJson(o: JSONObject): RemoteConn? {
            val type = runCatching { ConnType.valueOf(o.optString("type")) }.getOrNull() ?: return null
            if (type == ConnType.SMB) return null
            return RemoteConn(
                id = o.optString("id").ifEmpty { UUID.randomUUID().toString() },
                type = type,
                label = o.optString("label"),
                host = o.optString("host"),
                port = o.optInt("port", type.defaultPort),
                user = o.optString("user"),
                password = o.optString("password"),
                path = o.optString("path"),
                secure = o.optBoolean("secure", type == ConnType.WEBDAV),
                hostKey = o.optString("hostKey"),
                kind = o.optString("kind"),
            )
        }

        fun listToJson(list: List<RemoteConn>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

        fun listFromJson(json: String?): List<RemoteConn> = runCatching {
            val a = JSONArray(json ?: "[]")
            // Une entrée illisible est ignorée, sans faire perdre les autres connexions.
            (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { fromJson(it) } }
        }.getOrDefault(emptyList())
    }
}

class AuthRefusedException(msg: String = tr("Utilisateur ou mot de passe refusé")) : IOException(msg)
class HostKeyChangedException(val seen: String) : IOException(tr("La clé du serveur a changé"))

// =============================================================================================
// Interface commune : SMB, FTP, SFTP et WebDAV vus de la même façon par l'explorateur.
// Les chemins sont relatifs au dossier de départ : "" (départ), "Photos", "Photos/2026".
// Toutes les fonctions sont bloquantes : à appeler sur Dispatchers.IO.
// =============================================================================================

interface RemoteFs : Closeable {
    val id: String
    fun list(path: String): List<RemoteEntry>
    fun stat(path: String): RemoteEntry?
    fun exists(path: String): Boolean = stat(path) != null
    fun isDir(path: String): Boolean = stat(path)?.isDir == true
    fun size(path: String): Long
    fun mkdir(path: String)
    fun delete(path: String, isDir: Boolean)
    fun rename(path: String, newName: String, isDir: Boolean)
    fun copyWithin(path: String, destDir: String, isDir: Boolean)
    fun moveWithin(path: String, destDir: String, isDir: Boolean)
    suspend fun download(path: String, isDir: Boolean, destDir: File, onBytes: (Long, String) -> Unit): File
    suspend fun upload(local: File, remoteDir: String, onBytes: (Long, String) -> Unit)
    /** Test de connexion : résumé lisible (« 3 partages », « 12 éléments »). */
    fun test(): String
    override fun close() {}
}

object RemotePaths {
    fun join(dir: String, name: String): String = listOf(dir.trim('/'), name.trim('/')).filter { it.isNotEmpty() }.joinToString("/")
    fun parent(path: String): String = path.trim('/').substringBeforeLast('/', "")
    fun name(path: String): String = path.trim('/').substringAfterLast('/')
}

/** Base des protocoles « à flux » (FTP, SFTP, WebDAV) : copies, récursivité, noms uniques. */
abstract class StreamRemoteFs : RemoteFs {
    protected abstract fun retrieve(path: String, out: OutputStream, onChunk: (Long) -> Unit)
    protected abstract fun store(path: String, input: InputStream, length: Long, modified: Long, onChunk: (Long) -> Unit)
    protected abstract fun deleteFile(path: String)
    protected abstract fun deleteEmptyDir(path: String)
    protected abstract fun renameTo(from: String, to: String)

    override fun size(path: String): Long {
        val s = stat(path) ?: return 0
        return if (s.isDir) list(path).sumOf { if (it.isDir) size(it.path) else it.size } else s.size
    }

    override fun delete(path: String, isDir: Boolean) {
        if (isDir) {
            list(path).forEach { delete(it.path, it.isDir) }
            deleteEmptyDir(path)
        } else {
            deleteFile(path)
        }
    }

    override fun rename(path: String, newName: String, isDir: Boolean) {
        val target = RemotePaths.join(RemotePaths.parent(path), newName)
        if (exists(target)) throw IOException(tr("« %1\$s » existe déjà", newName))
        renameTo(path, target)
    }

    override fun moveWithin(path: String, destDir: String, isDir: Boolean) {
        renameTo(path, unique(destDir, RemotePaths.name(path), isDir))
    }

    override fun copyWithin(path: String, destDir: String, isDir: Boolean) {
        copyTree(path, unique(destDir, RemotePaths.name(path), isDir), isDir)
    }

    private fun copyTree(from: String, to: String, isDir: Boolean) {
        if (isDir) {
            mkdir(to)
            list(from).forEach { copyTree(it.path, RemotePaths.join(to, it.name), it.isDir) }
        } else {
            val tmp = File.createTempFile("filezz-copy", null)
            try {
                tmp.outputStream().buffered().use { retrieve(from, it) {} }
                tmp.inputStream().buffered().use { store(to, it, tmp.length(), 0L) {} }
            } finally {
                tmp.delete()
            }
        }
    }

    /** « dossier/nom » s'il est libre, sinon « dossier/nom (2).ext », « (3) »… */
    fun unique(dir: String, name: String, isDir: Boolean): String {
        val first = RemotePaths.join(dir, name)
        if (!exists(first)) return first
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0 && !isDir) name.substring(0, dot) else name
        val ext = if (dot > 0 && !isDir) name.substring(dot) else ""
        var i = 2
        while (exists(RemotePaths.join(dir, "$base ($i)$ext"))) i++
        return RemotePaths.join(dir, "$base ($i)$ext")
    }

    override suspend fun download(path: String, isDir: Boolean, destDir: File, onBytes: (Long, String) -> Unit): File {
        val target = FileOps.uniqueTarget(destDir, RemotePaths.name(path))
        downloadTree(path, isDir, target, onBytes)
        return target
    }

    private suspend fun downloadTree(path: String, isDir: Boolean, target: File, onBytes: (Long, String) -> Unit) {
        val ctx = currentCoroutineContext()
        ctx.ensureActive()
        if (isDir) {
            target.mkdirs()
            for (e in list(path)) {
                // Le nom vient du serveur : « ../x » écrirait ailleurs que dans le dossier choisi.
                if (!FileOps.isPlainName(e.name)) throw IOException(tr("Nom de fichier refusé"))
                downloadTree(e.path, e.isDir, File(target, e.name), onBytes)
            }
            return
        }
        target.parentFile?.mkdirs()
        val name = target.name
        try {
            target.outputStream().buffered().use { out -> retrieve(path, out) { n -> ctx.ensureActive(); onBytes(n, name) } }
        } catch (e: Throwable) {
            target.delete()
            throw e
        }
        stat(path)?.modified?.takeIf { it > 0 }?.let { target.setLastModified(it) }
    }

    override suspend fun upload(local: File, remoteDir: String, onBytes: (Long, String) -> Unit) {
        uploadTree(local, unique(remoteDir, local.name, local.isDirectory), onBytes)
    }

    private suspend fun uploadTree(local: File, dest: String, onBytes: (Long, String) -> Unit) {
        val ctx = currentCoroutineContext()
        ctx.ensureActive()
        if (local.isDirectory) {
            mkdir(dest)
            local.listFiles()?.sortedBy { it.name }?.forEach { uploadTree(it, RemotePaths.join(dest, it.name), onBytes) }
            return
        }
        local.inputStream().buffered().use { input ->
            store(dest, input, local.length(), local.lastModified()) { n -> ctx.ensureActive(); onBytes(n, local.name) }
        }
    }
}

private class CountingOut(out: OutputStream, private val onChunk: (Long) -> Unit) : FilterOutputStream(out) {
    override fun write(b: ByteArray, off: Int, len: Int) {
        out.write(b, off, len)
        onChunk(len.toLong())
    }
    override fun write(b: Int) {
        out.write(b)
        onChunk(1)
    }
}

private class CountingIn(input: InputStream, private val onChunk: (Long) -> Unit) : FilterInputStream(input) {
    override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) onChunk(it.toLong()) }
    override fun read(): Int = super.read().also { if (it >= 0) onChunk(1) }
}

// =============================================================================================
// SMB (jcifs-ng) : adaptateur vers SmbRepo
// =============================================================================================

class SmbFs(val server: SmbServer) : RemoteFs {
    override val id: String get() = server.id
    override fun list(path: String) = SmbRepo.list(server, path)
    override fun stat(path: String): RemoteEntry? {
        if (path.trim('/').isEmpty()) return RemoteEntry(server.label, "", true, 0, 0)
        if (!SmbRepo.exists(server, path)) return null
        val dir = SmbRepo.isDir(server, path)
        return RemoteEntry(RemotePaths.name(path), path.trim('/'), dir, if (dir) 0 else SmbRepo.size(server, path), 0)
    }
    override fun size(path: String) = SmbRepo.size(server, path)
    override fun mkdir(path: String) = SmbRepo.mkdir(server, path)
    override fun delete(path: String, isDir: Boolean) = SmbRepo.delete(server, path, isDir)
    override fun rename(path: String, newName: String, isDir: Boolean) = SmbRepo.rename(server, path, newName, isDir)
    override fun copyWithin(path: String, destDir: String, isDir: Boolean) = SmbRepo.copyWithin(server, path, destDir, isDir)
    override fun moveWithin(path: String, destDir: String, isDir: Boolean) = SmbRepo.moveWithin(server, path, destDir, isDir)
    override suspend fun download(path: String, isDir: Boolean, destDir: File, onBytes: (Long, String) -> Unit) =
        SmbRepo.download(server, path, isDir, destDir, onBytes)
    override suspend fun upload(local: File, remoteDir: String, onBytes: (Long, String) -> Unit) =
        SmbRepo.upload(server, local, remoteDir, onBytes)
    override fun test(): String {
        val n = SmbRepo.test(server).getOrThrow()
        return tr("%1\$s partage%2\$s", n, if (n > 1) "s" else "")
    }
    override fun close() = SmbRepo.forget(server.id)
}

// =============================================================================================
// FTP et FTPS (Apache Commons Net)
// =============================================================================================

class FtpFs(val conn: RemoteConn) : StreamRemoteFs() {
    override val id: String get() = conn.id
    private var client: FTPClient? = null
    private var root = ""
    private val lock = Any()

    private fun abs(rel: String): String {
        val r = rel.trim('/')
        return when {
            r.isEmpty() -> root.ifEmpty { "/" }
            else -> "$root/$r"
        }
    }

    private fun connect(): FTPClient {
        client?.let { c ->
            if (c.isConnected && runCatching { c.sendNoOp() }.getOrDefault(false)) return c
            runCatching { c.disconnect() }
        }
        val c = if (conn.secure) FTPSClient(false) else FTPClient()
        c.controlEncoding = "UTF-8"
        c.connectTimeout = 10_000
        c.setDataTimeout(Duration.ofSeconds(30))
        c.connect(conn.host.trim(), conn.port)
        if (!FTPReply.isPositiveCompletion(c.replyCode)) {
            runCatching { c.disconnect() }
            throw IOException(tr("Le serveur FTP a refusé la connexion"))
        }
        c.soTimeout = 30_000
        if (c is FTPSClient) {
            c.execPBSZ(0)
            c.execPROT("P")
        }
        val user = conn.user.ifBlank { "anonymous" }
        val pass = if (conn.user.isBlank()) "filezz@" else conn.password
        if (!c.login(user, pass)) {
            runCatching { c.disconnect() }
            throw AuthRefusedException()
        }
        c.enterLocalPassiveMode()
        c.setFileType(FTP.BINARY_FILE_TYPE)
        runCatching { c.sendCommand("OPTS UTF8 ON") }
        root = conn.path.trim().ifEmpty { c.printWorkingDirectory() ?: "/" }.trimEnd('/')
        client = c
        return c
    }

    /** Une opération sur la connexion ; refaite une fois si la connexion était tombée ([retry]). */
    private fun <T> io(retry: Boolean = true, block: (FTPClient) -> T): T = synchronized(lock) {
        try {
            block(connect())
        } catch (e: IOException) {
            if (!retry || !(e is FTPConnectionClosedException || e is SocketException)) throw e
            runCatching { client?.disconnect() }
            client = null
            block(connect())
        }
    }

    private fun fail(c: FTPClient, what: String): Nothing = throw IOException("$what : ${c.replyString?.trim()?.take(120) ?: tr("erreur FTP")}")

    private fun entry(rel: String, f: FTPFile) =
        RemoteEntry(f.name, RemotePaths.join(rel, f.name), f.isDirectory, if (f.isDirectory) 0 else f.size.coerceAtLeast(0), f.timestamp?.timeInMillis ?: 0)

    override fun list(path: String): List<RemoteEntry> = io { c ->
        val dir = abs(path)
        val mlsd = runCatching { c.mlistDir(dir) }.getOrNull()
        val files = if (mlsd != null && FTPReply.isPositiveCompletion(c.replyCode)) mlsd else c.listFiles(dir)
        files.filterNotNull().filter { it.name != "." && it.name != ".." && !it.name.contains('/') }.map { entry(path.trim('/'), it) }
    }

    override fun stat(path: String): RemoteEntry? = io { c ->
        val rel = path.trim('/')
        if (rel.isEmpty()) return@io RemoteEntry("", "", true, 0, 0)
        val f = runCatching { c.mlistFile(abs(rel)) }.getOrNull()
        if (f != null && FTPReply.isPositiveCompletion(c.replyCode)) {
            RemoteEntry(RemotePaths.name(rel), rel, f.isDirectory, if (f.isDirectory) 0 else f.size.coerceAtLeast(0), f.timestamp?.timeInMillis ?: 0)
        } else {
            val parent = RemotePaths.parent(rel)
            val name = RemotePaths.name(rel)
            (runCatching { c.mlistDir(abs(parent)) }.getOrNull()?.takeIf { FTPReply.isPositiveCompletion(c.replyCode) } ?: c.listFiles(abs(parent)))
                .filterNotNull().firstOrNull { it.name == name }?.let { entry(parent, it) }
        }
    }

    override fun mkdir(path: String) = io { c -> if (!c.makeDirectory(abs(path))) fail(c, tr("Création du dossier impossible")) }
    override fun deleteFile(path: String) = io { c -> if (!c.deleteFile(abs(path))) fail(c, tr("Suppression impossible")) }
    override fun deleteEmptyDir(path: String) = io { c -> if (!c.removeDirectory(abs(path))) fail(c, tr("Suppression du dossier impossible")) }
    override fun renameTo(from: String, to: String) = io { c -> if (!c.rename(abs(from), abs(to))) fail(c, tr("Renommage impossible")) }

    override fun retrieve(path: String, out: OutputStream, onChunk: (Long) -> Unit) = io(retry = false) { c ->
        if (!c.retrieveFile(abs(path), CountingOut(out, onChunk))) fail(c, tr("Téléchargement impossible"))
    }

    override fun store(path: String, input: InputStream, length: Long, modified: Long, onChunk: (Long) -> Unit) = io(retry = false) { c ->
        if (!c.storeFile(abs(path), CountingIn(input, onChunk))) fail(c, tr("Envoi impossible"))
        if (modified > 0) {
            val t = SimpleDateFormat("yyyyMMddHHmmss", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(modified)
            runCatching { c.setModificationTime(abs(path), t) }
        }
    }

    override fun test(): String {
        val n = list("").size
        return tr("%1\$s élément%2\$s", n, if (n > 1) "s" else "")
    }

    override fun close() = synchronized(lock) {
        client?.let { c -> runCatching { c.logout() }; runCatching { c.disconnect() } }
        client = null
    }
}

// =============================================================================================
// SFTP (Apache MINA SSHD, côté client). Clé d'hôte : acceptée à la première connexion, vérifiée ensuite.
// =============================================================================================

class SftpFs(val conn: RemoteConn) : StreamRemoteFs() {
    override val id: String get() = conn.id
    private var ssh: SshClient? = null
    private var session: ClientSession? = null
    private var sftp: SftpClient? = null
    private var root = ""
    private val lock = Any()

    /** Empreinte de la clé d'hôte vue à la dernière connexion (« SHA256:… »). */
    @Volatile var seenHostKey: String? = null
        private set

    private fun abs(rel: String): String {
        val r = rel.trim('/')
        return if (r.isEmpty()) root.ifEmpty { "/" } else if (root == "/" || root.isEmpty()) "/$r" else "$root/$r"
    }

    private fun connect(): SftpClient {
        sftp?.let { if (it.isOpen && session?.isOpen == true) return it }
        closeQuietly()
        val client = SshClient.setUpDefaultClient()
        client.serverKeyVerifier = ServerKeyVerifier { _, _, key ->
            val fp = KeyUtils.getFingerPrint(key)
            seenHostKey = fp
            conn.hostKey.isBlank() || conn.hostKey == fp
        }
        client.hostConfigEntryResolver = HostConfigEntryResolver.EMPTY
        client.keyIdentityProvider = KeyIdentityProvider.EMPTY_KEYS_PROVIDER
        client.start()
        ssh = client
        try {
            val s = client.connect(conn.user.ifBlank { "anonymous" }, conn.host.trim(), conn.port).verify(10, TimeUnit.SECONDS).session
            session = s
            s.addPasswordIdentity(conn.password)
            try {
                s.auth().verify(15, TimeUnit.SECONDS)
            } catch (e: Exception) {
                val seen = seenHostKey
                if (seen != null && conn.hostKey.isNotBlank() && seen != conn.hostKey) throw HostKeyChangedException(seen)
                throw AuthRefusedException()
            }
            val f = SftpClientFactory.instance().createSftpClient(s)
            root = conn.path.trim().ifEmpty { runCatching { f.canonicalPath(".") }.getOrDefault("/") }.let { if (it.length > 1) it.trimEnd('/') else it }
            sftp = f
            return f
        } catch (e: Exception) {
            val seen = seenHostKey
            closeQuietly()
            if (e is IOException && (e is AuthRefusedException || e is HostKeyChangedException)) throw e
            if (seen != null && conn.hostKey.isNotBlank() && seen != conn.hostKey) throw HostKeyChangedException(seen)
            throw if (e is IOException) e else IOException(e.message ?: tr("Connexion SFTP impossible"), e)
        }
    }

    private fun <T> io(block: (SftpClient) -> T): T = synchronized(lock) { block(connect()) }

    private fun attrsEntry(rel: String, name: String, a: SftpClient.Attributes) =
        RemoteEntry(name, RemotePaths.join(rel, name), a.isDirectory, if (a.isDirectory) 0 else a.size.coerceAtLeast(0), a.modifyTime?.toMillis() ?: 0)

    override fun list(path: String): List<RemoteEntry> = io { f ->
        f.readDir(abs(path)).filter { it.filename != "." && it.filename != ".." }.map { attrsEntry(path.trim('/'), it.filename, it.attributes) }
    }

    override fun stat(path: String): RemoteEntry? = io { f ->
        val rel = path.trim('/')
        try {
            val a = f.stat(abs(rel))
            RemoteEntry(RemotePaths.name(rel), rel, a.isDirectory, if (a.isDirectory) 0 else a.size.coerceAtLeast(0), a.modifyTime?.toMillis() ?: 0)
        } catch (e: SftpException) {
            if (e.status == SftpConstants.SSH_FX_NO_SUCH_FILE) null else throw e
        }
    }

    override fun mkdir(path: String) = io { it.mkdir(abs(path)) }
    override fun deleteFile(path: String) = io { it.remove(abs(path)) }
    override fun deleteEmptyDir(path: String) = io { it.rmdir(abs(path)) }
    override fun renameTo(from: String, to: String) = io { it.rename(abs(from), abs(to)) }

    override fun retrieve(path: String, out: OutputStream, onChunk: (Long) -> Unit) = io { f ->
        f.read(abs(path)).use { input -> copyStream(input, out, onChunk) }
    }

    override fun store(path: String, input: InputStream, length: Long, modified: Long, onChunk: (Long) -> Unit) = io { f ->
        f.write(abs(path)).use { out -> copyStream(input, out, onChunk) }
        if (modified > 0) runCatching { f.setStat(abs(path), SftpClient.Attributes().modifyTime(FileTime.fromMillis(modified))) }
    }

    override fun test(): String {
        val n = list("").size
        return tr("%1\$s élément%2\$s", n, if (n > 1) "s" else "")
    }

    private fun closeQuietly() {
        runCatching { sftp?.close() }
        runCatching { session?.close() }
        runCatching { ssh?.stop() }
        sftp = null
        session = null
        ssh = null
    }

    override fun close() = synchronized(lock) { closeQuietly() }
}

internal fun copyStream(input: InputStream, out: OutputStream, onChunk: (Long) -> Unit) {
    val buf = ByteArray(128 * 1024)
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        out.write(buf, 0, n)
        onChunk(n.toLong())
    }
}

// =============================================================================================
// WebDAV (Nextcloud, ownCloud, NAS) avec OkHttp
// =============================================================================================

class WebDavFs(val conn: RemoteConn, private val http: OkHttpClient = defaultHttp) : StreamRemoteFs() {
    override val id: String get() = conn.id

    companion object {
        val defaultHttp: OkHttpClient by lazy {
            OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
        }
        private val PROPFIND_BODY = ("<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\"><d:prop>" +
            "<d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>")
        private val XML = "application/xml; charset=utf-8".toMediaType()

        /** Adresse de base : « cloud.exemple.be » + port + dossier, ou une URL complète collée dans « Adresse ». */
        fun baseUrl(c: RemoteConn): HttpUrl {
            val raw = c.host.trim()
            val parsed = if (raw.contains("://")) raw.toHttpUrlOrNull() else null
            val b = parsed?.newBuilder() ?: HttpUrl.Builder().scheme(if (c.secure) "https" else "http").host(raw.trim('/')).port(c.port)
            c.path.trim().trim('/').split('/').filter { it.isNotEmpty() }.forEach { b.addPathSegment(it) }
            return b.build()
        }
    }

    private val base: HttpUrl = baseUrl(conn)
    private val baseSegments: List<String> = base.pathSegments.filter { it.isNotEmpty() }

    private fun url(rel: String, dir: Boolean = false): HttpUrl {
        val b = base.newBuilder()
        // Enlève un éventuel segment vide final (« …/files/momo/ »)
        if (base.pathSegments.lastOrNull() == "") b.removePathSegment(base.pathSegments.size - 1)
        rel.trim('/').split('/').filter { it.isNotEmpty() }.forEach { b.addPathSegment(it) }
        if (dir) b.addPathSegment("")
        return b.build()
    }

    private fun request(u: HttpUrl) = Request.Builder().url(u).apply {
        if (conn.user.isNotBlank()) header("Authorization", Credentials.basic(conn.user, conn.password, Charsets.UTF_8))
    }

    private fun <T> call(req: Request, block: (okhttp3.Response) -> T): T = http.newCall(req).execute().use { r ->
        if (r.code == 401 || r.code == 403) throw AuthRefusedException(if (r.code == 403) tr("Accès refusé par le serveur") else tr("Utilisateur ou mot de passe refusé"))
        block(r)
    }

    private fun check(r: okhttp3.Response, what: String) {
        if (!r.isSuccessful) throw IOException(tr("%1\$s : HTTP %2\$s%3\$s", what, r.code, r.message.takeIf { it.isNotBlank() }?.let { " $it" } ?: ""))
    }

    private val httpDate get() = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply { timeZone = TimeZone.getTimeZone("GMT") }

    private fun propfind(rel: String, depth: Int): List<Pair<List<String>, RemoteEntry>>? {
        val req = request(url(rel, dir = depth > 0)).header("Depth", depth.toString())
            .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML)).build()
        return call(req) { r ->
            if (r.code == 404) return@call null
            check(r, tr("Lecture du dossier"))
            parse(r.body?.byteStream() ?: return@call emptyList())
        }
    }

    private fun parse(stream: InputStream): List<Pair<List<String>, RemoteEntry>> {
        val f = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { isExpandEntityReferences = false }
        }
        val doc = f.newDocumentBuilder().parse(InputSource(stream))
        val responses = doc.getElementsByTagNameNS("DAV:", "response")
        val out = ArrayList<Pair<List<String>, RemoteEntry>>()
        for (i in 0 until responses.length) {
            val resp = responses.item(i) as Element
            val href = resp.getElementsByTagNameNS("DAV:", "href").item(0)?.textContent?.trim() ?: continue
            val hu = base.resolve(href) ?: continue
            val segs = hu.pathSegments.filter { it.isNotEmpty() }
            var isDir = false
            var size = 0L
            var modified = 0L
            val props = resp.getElementsByTagNameNS("DAV:", "propstat")
            for (j in 0 until props.length) {
                val ps = props.item(j) as Element
                val status = ps.getElementsByTagNameNS("DAV:", "status").item(0)?.textContent ?: ""
                if (status.isNotEmpty() && !status.contains(" 200")) continue
                val rt = ps.getElementsByTagNameNS("DAV:", "resourcetype").item(0) as? Element
                if (rt != null && rt.getElementsByTagNameNS("DAV:", "collection").length > 0) isDir = true
                ps.getElementsByTagNameNS("DAV:", "getcontentlength").item(0)?.textContent?.trim()?.toLongOrNull()?.let { size = it }
                ps.getElementsByTagNameNS("DAV:", "getlastmodified").item(0)?.textContent?.trim()?.let { t ->
                    runCatching { httpDate.parse(t)?.time }.getOrNull()?.let { modified = it }
                }
            }
            val rel = segs.drop(baseSegments.size).joinToString("/")
            out += segs to RemoteEntry(segs.lastOrNull() ?: "", rel, isDir, if (isDir) 0 else size, modified)
        }
        return out
    }

    override fun list(path: String): List<RemoteEntry> {
        val rel = path.trim('/')
        val all = propfind(rel, 1) ?: throw IOException(tr("Dossier introuvable : %1\$s", rel))
        val self = baseSegments + rel.split('/').filter { it.isNotEmpty() }
        return all.filter { (segs, _) -> segs != self }.map { (_, e) -> e.copy(path = RemotePaths.join(rel, e.name)) }
    }

    override fun stat(path: String): RemoteEntry? {
        val rel = path.trim('/')
        val r = propfind(rel, 0) ?: return null
        return r.firstOrNull()?.second?.copy(name = RemotePaths.name(rel), path = rel)
    }

    override fun mkdir(path: String) = call(request(url(path, dir = true)).method("MKCOL", null).build()) { check(it, tr("Création du dossier")) }
    override fun deleteFile(path: String) = call(request(url(path)).delete().build()) { check(it, tr("Suppression")) }
    override fun deleteEmptyDir(path: String) = call(request(url(path, dir = true)).delete().build()) { check(it, tr("Suppression")) }
    /** WebDAV supprime les dossiers avec leur contenu en une seule requête. */
    override fun delete(path: String, isDir: Boolean) = if (isDir) deleteEmptyDir(path) else deleteFile(path)

    override fun renameTo(from: String, to: String) {
        val dir = isDir(from)
        call(request(url(from, dir)).method("MOVE", null).header("Destination", url(to, dir).toString()).header("Overwrite", "F").build()) { check(it, tr("Déplacement")) }
    }

    override fun copyWithin(path: String, destDir: String, isDir: Boolean) {
        val target = unique(destDir, RemotePaths.name(path), isDir)
        call(
            request(url(path, isDir)).method("COPY", null).header("Destination", url(target, isDir).toString())
                .header("Overwrite", "F").header("Depth", "infinity").build()
        ) { check(it, tr("Copie")) }
    }

    override fun retrieve(path: String, out: OutputStream, onChunk: (Long) -> Unit) = call(request(url(path)).get().build()) { r ->
        check(r, tr("Téléchargement"))
        r.body?.byteStream()?.use { copyStream(it, out, onChunk) }
        Unit
    }

    override fun store(path: String, input: InputStream, length: Long, modified: Long, onChunk: (Long) -> Unit) {
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = length
            override fun writeTo(sink: BufferedSink) {
                val buf = ByteArray(128 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    sink.write(buf, 0, n)
                    onChunk(n.toLong())
                }
            }
        }
        val req = request(url(path)).put(body).apply { if (modified > 0) header("X-OC-MTime", (modified / 1000).toString()) }.build()
        call(req) { check(it, tr("Envoi")) }
    }

    override fun test(): String {
        val n = list("").size
        return tr("%1\$s élément%2\$s", n, if (n > 1) "s" else "")
    }
}

// =============================================================================================
// Registre : une instance (et une connexion) par serveur enregistré
// =============================================================================================

object Remotes {
    private val cache = ConcurrentHashMap<String, Pair<Any, RemoteFs>>()

    private fun cached(key: Any, id: String, make: () -> RemoteFs): RemoteFs {
        cache[id]?.let { (k, fs) -> if (k == key) return fs else runCatching { fs.close() } }
        return make().also { cache[id] = key to it }
    }

    fun of(s: SmbServer): RemoteFs = cached(s, s.id) { SmbFs(s) }

    fun of(c: RemoteConn): RemoteFs = cached(c, c.id) { create(c) }

    /** Nouvelle instance, hors cache (bouton « Tester »). */
    fun create(c: RemoteConn): RemoteFs = when (c.type) {
        ConnType.FTP -> FtpFs(c)
        ConnType.SFTP -> SftpFs(c)
        ConnType.WEBDAV -> WebDavFs(c)
        ConnType.FILEZZ -> FilezzLinkFs(c)
        ConnType.SMB -> error(tr("SMB : utiliser SmbServer"))
    }

    fun forget(id: String) {
        cache.remove(id)?.second?.let { runCatching { it.close() } }
        SmbRepo.forget(id)
    }

    /** Message lisible (en français) pour une erreur de connexion, quel que soit le protocole. */
    fun describe(t: Throwable): String {
        val chain = generateSequence(t) { it.cause }.take(8).toList()
        chain.firstOrNull { it is HostKeyChangedException }?.let { return tr("La clé du serveur a changé : connexion refusée par sécurité") }
        chain.firstOrNull { it is AuthRefusedException }?.let { return it.message ?: tr("Utilisateur ou mot de passe refusé") }
        val names = chain.map { it::class.java.simpleName }
        val text = chain.mapNotNull { it.message }.joinToString(" ").lowercase()
        return when {
            "SSLHandshakeException" in names || "CertPathValidatorException" in names || "certificate" in text ->
                tr("Certificat du serveur refusé (connexion chiffrée)")
            "UnknownHostException" in names || "unknown host" in text || "unable to resolve" in text -> tr("Adresse introuvable")
            "SocketTimeoutException" in names || "ConnectException" in names || "NoRouteToHostException" in names ||
                "failed to connect" in text || "timed out" in text || "connection refused" in text -> tr("Serveur injoignable")
            else -> SmbRepo.describe(t)
        }
    }
}
