package be.elbejjati.filezz.app.data

import be.elbejjati.filezz.app.util.tr

import jcifs.CIFSContext
import jcifs.config.PropertyConfiguration
import jcifs.context.BaseContext
import jcifs.smb.NtlmPasswordAuthenticator
import jcifs.smb.SmbFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import java.util.Properties
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Un serveur SMB enregistré (NAS, PC Windows, Mac). [host] peut contenir un port : « 192.168.1.10:4445 ». */
data class SmbServer(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val host: String,
    val user: String = "",
    val password: String = "",
    val domain: String = "",
    val guest: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("label", label).put("host", host).put("user", user)
        .put("password", password).put("domain", domain).put("guest", guest)

    companion object {
        fun fromJson(o: JSONObject) = SmbServer(
            id = o.optString("id").ifEmpty { UUID.randomUUID().toString() },
            label = o.optString("label"),
            host = o.optString("host"),
            user = o.optString("user"),
            password = o.optString("password"),
            domain = o.optString("domain"),
            guest = o.optBoolean("guest"),
        )

        fun listToJson(list: List<SmbServer>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

        fun listFromJson(json: String?): List<SmbServer> = runCatching {
            val a = JSONArray(json ?: "[]")
            // Une entrée illisible est ignorée, sans faire perdre les autres connexions.
            (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { fromJson(it) } }
        }.getOrDefault(emptyList())
    }
}

/** Élément d'un partage. [path] : « Partage/dossier/fichier » (sans « / » au début). */
data class RemoteEntry(val name: String, val path: String, val isDir: Boolean, val size: Long, val modified: Long, val isShare: Boolean = false)

/** Accès aux partages SMB 2 et 3 (jcifs-ng). Toutes les fonctions sont bloquantes : à appeler sur Dispatchers.IO. */
object SmbRepo {
    private val contexts = ConcurrentHashMap<String, Pair<SmbServer, CIFSContext>>()

    private fun context(s: SmbServer): CIFSContext {
        contexts[s.id]?.let { (cfg, ctx) -> if (cfg == s) return ctx }
        val props = Properties().apply {
            setProperty("jcifs.smb.client.minVersion", "SMB202")
            setProperty("jcifs.smb.client.maxVersion", "SMB311")
            setProperty("jcifs.smb.client.responseTimeout", "20000")
            setProperty("jcifs.smb.client.connTimeout", "8000")
            setProperty("jcifs.smb.client.soTimeout", "30000")
            setProperty("jcifs.resolveOrder", "DNS,BCAST")
            setProperty("jcifs.smb.client.ipcSigningEnforced", "false")
        }
        val base: CIFSContext = BaseContext(PropertyConfiguration(props))
        val ctx = if (s.guest) base.withGuestCrendentials()
        else base.withCredentials(NtlmPasswordAuthenticator(s.domain.ifBlank { null }, ntlmUser(s.user), s.password))
        contexts[s.id] = s to ctx
        return ctx
    }

    /**
     * jcifs-ng met l'identifiant en majuscules avec la langue du téléphone pour calculer la réponse NTLM : en turc,
     * « admin » devient « ADMİN » et le serveur refuse. On lui donne alors des majuscules déjà faites, que le turc ne
     * change plus (l'identifiant ne tient pas compte de la casse). Dans les autres langues, il part tel quel.
     */
    private fun ntlmUser(user: String): String = if (user.uppercase(Locale.getDefault()) == user.uppercase()) user else user.uppercase()

    fun forget(id: String) {
        contexts.remove(id)?.second?.let { runCatching { it.close() } }
    }

    private fun url(s: SmbServer, path: String, dir: Boolean): String {
        val p = path.trim('/')
        val base = "smb://${s.host.trim().trim('/')}/"
        return if (p.isEmpty()) base else base + p + if (dir) "/" else ""
    }

    private fun file(s: SmbServer, path: String, dir: Boolean) = SmbFile(url(s, path, dir), context(s))

    /** Partages visibles du serveur (sans les partages administratifs « C$ », « IPC$ »…). */
    fun shares(s: SmbServer): List<RemoteEntry> =
        file(s, "", true).listFiles().map { it.name.trimEnd('/') }
            .filter { !it.endsWith("$") }
            .sortedWith(String.CASE_INSENSITIVE_ORDER)
            .map { RemoteEntry(it, it, isDir = true, size = 0, modified = 0, isShare = true) }

    fun list(s: SmbServer, path: String): List<RemoteEntry> {
        if (path.trim('/').isEmpty()) return shares(s)
        val dir = path.trim('/')
        return file(s, dir, true).listFiles().map { f ->
            val isDir = f.isDirectory
            val name = f.name.trimEnd('/')
            RemoteEntry(name, "$dir/$name", isDir, if (isDir) 0L else f.length(), f.lastModified())
        }
    }

    fun exists(s: SmbServer, path: String): Boolean = runCatching { file(s, path, false).exists() }.getOrDefault(false)

    fun isDir(s: SmbServer, path: String): Boolean = runCatching { file(s, path, true).isDirectory }.getOrDefault(false)

    fun size(s: SmbServer, path: String): Long =
        if (isDir(s, path)) list(s, path).sumOf { if (it.isDir) size(s, it.path) else it.size } else file(s, path, false).length()

    /** Message lisible (en français) pour une erreur jcifs. */
    fun describe(t: Throwable): String {
        val chain = generateSequence(t) { it.cause }.take(8).toList()
        val names = chain.map { it::class.java.simpleName }
        val text = chain.mapNotNull { it.message }.joinToString(" ").lowercase()
        return when {
            "SmbAuthException" in names || "logon failure" in text || "access is denied" in text -> tr("Utilisateur ou mot de passe refusé")
            "UnknownHostException" in names || "unknown host" in text -> tr("Adresse introuvable")
            "SocketTimeoutException" in names || "ConnectException" in names || "NoRouteToHostException" in names ||
                "failed to connect" in text || "timed out" in text -> tr("Serveur injoignable")
            else -> chain.lastOrNull()?.message?.take(120) ?: tr("Connexion impossible")
        }
    }

    /** Test de connexion : nombre de partages visibles. */
    fun test(s: SmbServer): Result<Int> = runCatching { shares(s).size }

    fun mkdir(s: SmbServer, path: String) = file(s, path, true).mkdir()

    fun delete(s: SmbServer, path: String, isDir: Boolean) = file(s, path, isDir).delete()

    fun rename(s: SmbServer, path: String, newName: String, isDir: Boolean) {
        val parent = path.trim('/').substringBeforeLast('/', "")
        val target = if (parent.isEmpty()) newName else "$parent/$newName"
        file(s, path, isDir).renameTo(file(s, target, isDir))
    }

    /** Copie sur le serveur même (copie côté serveur, sans passer par le téléphone). */
    fun copyWithin(s: SmbServer, path: String, destDir: String, isDir: Boolean) {
        val name = path.trim('/').substringAfterLast('/')
        file(s, path, isDir).copyTo(file(s, "${destDir.trim('/')}/$name", isDir))
    }

    fun moveWithin(s: SmbServer, path: String, destDir: String, isDir: Boolean) {
        val name = path.trim('/').substringAfterLast('/')
        file(s, path, isDir).renameTo(file(s, "${destDir.trim('/')}/$name", isDir))
    }

    fun openRead(s: SmbServer, path: String): InputStream = file(s, path, false).inputStream

    fun openWrite(s: SmbServer, path: String): OutputStream = file(s, path, false).outputStream

    /** Télécharge [path] (fichier ou dossier) dans [destDir]. [onBytes] reçoit les octets écrits. */
    suspend fun download(s: SmbServer, path: String, isDir: Boolean, destDir: File, onBytes: (Long, String) -> Unit): File {
        val ctx = currentCoroutineContext()
        val name = path.trim('/').substringAfterLast('/')
        val target = FileOps.uniqueTarget(destDir, name)
        if (isDir) {
            target.mkdirs()
            for (child in list(s, path)) download(s, child.path, child.isDir, target, onBytes)
            return target
        }
        openRead(s, path).use { input ->
            target.outputStream().use { out -> copy(input, out, name) { ctx.ensureActive(); onBytes(it, name) } }
        }
        return target
    }

    /** Envoie [local] (fichier ou dossier) dans le dossier distant [remoteDir]. */
    suspend fun upload(s: SmbServer, local: File, remoteDir: String, onBytes: (Long, String) -> Unit) {
        val ctx = currentCoroutineContext()
        val dir = remoteDir.trim('/')
        var name = local.name
        // Pas d'écrasement : « nom (2).ext » si besoin.
        if (exists(s, "$dir/$name")) {
            val dot = name.lastIndexOf('.')
            val base = if (dot > 0 && local.isFile) name.substring(0, dot) else name
            val ext = if (dot > 0 && local.isFile) name.substring(dot) else ""
            var i = 2
            while (exists(s, "$dir/$base ($i)$ext")) i++
            name = "$base ($i)$ext"
        }
        if (local.isDirectory) {
            mkdir(s, "$dir/$name")
            local.listFiles()?.forEach { upload(s, it, "$dir/$name", onBytes) }
            return
        }
        local.inputStream().use { input ->
            openWrite(s, "$dir/$name").use { out -> copy(input, out, name) { ctx.ensureActive(); onBytes(it, name) } }
        }
        runCatching { file(s, "$dir/$name", false).setLastModified(local.lastModified()) }
    }

    private inline fun copy(input: InputStream, out: OutputStream, @Suppress("UNUSED_PARAMETER") name: String, onChunk: (Long) -> Unit) {
        val buf = ByteArray(256 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            onChunk(n.toLong())
        }
    }
}

/** Recherche des appareils qui ouvrent le port SMB (445) sur le réseau local /24. */
object LanScanner {
    data class Host(val ip: String, val name: String?)

    suspend fun scan(localIp: String, port: Int = 445, timeoutMs: Int = 400, onFound: (Host) -> Unit) = coroutineScope {
        val prefix = localIp.substringBeforeLast('.')
        (1..254).map { "$prefix.$it" }.filter { it != localIp }.chunked(64).forEach { chunk ->
            chunk.map { ip -> async(Dispatchers.IO) { if (isOpen(ip, port, timeoutMs)) ip else null } }
                .awaitAll()
                .filterNotNull()
                .forEach { ip ->
                    val name = withTimeoutOrNull(1_000) {
                        withContext(Dispatchers.IO) {
                            runCatching { InetAddress.getByName(ip).canonicalHostName }.getOrNull()?.takeIf { it != ip }
                        }
                    }
                    onFound(Host(ip, name?.substringBefore('.')?.uppercase()))
                }
        }
    }

    fun isOpen(ip: String, port: Int, timeoutMs: Int): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress(ip, port), timeoutMs); true }
    }.getOrDefault(false)
}
