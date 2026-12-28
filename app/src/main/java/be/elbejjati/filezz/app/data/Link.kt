package be.elbejjati.filezz.app.data

import be.elbejjati.filezz.app.util.tr

import be.elbejjati.filezz.app.server.LinkIdentity
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit

/** Un autre appareil Filezz vu sur le Wi-Fi (ou ajouté par son adresse). */
data class LinkPeer(val id: String, val name: String, val kind: String, val host: String, val port: Int, val pairing: Boolean = false)

class PairRefusedException(message: String, val triesLeft: Int? = null) : IOException(message)

/** Appels « sans jeton » vers un autre Filezz : présentation et appairage. */
object LinkApi {
    val http: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
    }
    private val JSON = "application/json; charset=utf-8".toMediaType()

    fun base(host: String, port: Int): HttpUrl {
        val h = host.trim().removePrefix("http://").substringBefore('/').let { if (it.contains(':') && !it.startsWith('[')) it.substringBefore(':') else it }
        return HttpUrl.Builder().scheme("http").host(h).port(port).build()
    }

    /** « 192.168.1.50 » ou « 192.168.1.50:8080 » → hôte et port. */
    fun parseAddress(text: String, defaultPort: Int = ConnType.FILEZZ.defaultPort): Pair<String, Int> {
        val t = text.trim().removePrefix("http://").substringBefore('/')
        val i = t.lastIndexOf(':')
        return if (i > 0 && t.indexOf(':') == i) t.substring(0, i) to (t.substring(i + 1).toIntOrNull() ?: defaultPort) else t to defaultPort
    }

    /** Adresse en cours de saisie : selon la langue, le clavier numérique n'a qu'une virgule à la place du point. */
    fun typedAddress(text: String): String = text.trim().replace(',', '.')

    /** Adresse et port saisis à part ; un port déjà dans l'adresse (« 192.168.1.50:9000 » collé) l'emporte. */
    fun joinPort(address: String, port: String): String {
        val host = address.trim().removePrefix("http://").substringBefore('/')
        return if (port.isBlank() || ':' in host) host else "$host:$port"
    }

    fun info(host: String, port: Int): LinkPeer {
        val url = base(host, port).newBuilder().addPathSegments("link/info").build()
        http.newCall(Request.Builder().url(url).get().build()).execute().use { r ->
            if (r.code == 404) throw IOException(tr("Ce n’est pas un appareil Filezz (ou sa version est trop ancienne)"))
            if (!r.isSuccessful) throw IOException(tr("Réponse %1\$s", r.code))
            val o = JSONObject(r.body?.string() ?: "{}")
            if (o.optString("app") != "filezz") throw IOException(tr("Ce n’est pas un appareil Filezz"))
            return LinkPeer(o.optString("id"), o.optString("name"), o.optString("kind"), host, port, o.optBoolean("pairing"))
        }
    }

    /** Demande à l'autre appareil d'afficher son code ; vrai s'il est à l'écran (faux aussi avec un Filezz plus ancien). */
    fun ask(peer: LinkPeer, me: LinkIdentity): Boolean {
        val url = base(peer.host, peer.port).newBuilder().addPathSegments("link/ask").build()
        val body = JSONObject().put("id", me.id).put("name", me.name).put("kind", me.kind).toString().toRequestBody(JSON)
        return http.newCall(Request.Builder().url(url).post(body).build()).execute().use { r ->
            r.isSuccessful && JSONObject(r.body?.string() ?: "{}").optBoolean("shown")
        }
    }

    /** Envoie le code affiché sur l'autre appareil ; renvoie la connexion à enregistrer (avec son jeton). */
    fun pair(peer: LinkPeer, code: String, me: LinkIdentity): RemoteConn {
        val url = base(peer.host, peer.port).newBuilder().addPathSegments("link/pair").build()
        val body = JSONObject().put("code", code).put("id", me.id).put("name", me.name).put("kind", me.kind).toString().toRequestBody(JSON)
        http.newCall(Request.Builder().url(url).post(body).build()).execute().use { r ->
            val o = runCatching { JSONObject(r.body?.string() ?: "{}") }.getOrDefault(JSONObject())
            when (r.code) {
                200 -> Unit
                403 -> {
                    val left = o.optInt("triesLeft", -1).takeIf { it >= 0 }
                    throw PairRefusedException(if (left != null) tr("Code faux · encore %1\$s essai%2\$s", left, if (left > 1) "s" else "") else tr("Code faux"), left)
                }
                429, 409 -> throw PairRefusedException(o.optString("error").ifEmpty { tr("Appairage refusé") })
                else -> throw IOException(o.optString("error").ifEmpty { tr("Réponse %1\$s", r.code) })
            }
            val token = o.optString("token").ifEmpty { throw IOException(tr("Réponse incomplète")) }
            return RemoteConn(
                type = ConnType.FILEZZ,
                label = o.optString("name").ifEmpty { peer.name },
                host = peer.host,
                port = peer.port,
                user = o.optString("id").ifEmpty { peer.id },
                password = token,
                kind = o.optString("kind").ifEmpty { peer.kind },
                secure = false,
            )
        }
    }
}

/**
 * Un appareil Filezz appairé vu comme une connexion : sa page web (FilezzHttp) avec le jeton d'appairage.
 * Parcourir, envoyer, télécharger, renommer, copier, déplacer et supprimer se font côté appareil.
 */
class FilezzLinkFs(val conn: RemoteConn, private val http: OkHttpClient = LinkApi.http) : StreamRemoteFs() {
    override val id: String get() = conn.id
    private val base = LinkApi.base(conn.host, conn.port)
    private val start = conn.path.trim().trim('/')

    private fun abs(rel: String) = RemotePaths.join(start, rel)

    private fun url(path: String, vararg q: Pair<String, String>): HttpUrl {
        val b = base.newBuilder().addPathSegments(path.trimStart('/'))
        q.forEach { (k, v) -> b.addQueryParameter(k, v) }
        return b.build()
    }

    private fun req(u: HttpUrl) = Request.Builder().url(u).header("Authorization", "Bearer ${conn.password}")

    private fun <T> call(r: Request, block: (Response) -> T): T = http.newCall(r).execute().use { resp ->
        if (resp.code == 403) {
            val auth = runCatching { JSONObject(resp.peekBody(4096).string()).optBoolean("auth") }.getOrDefault(false)
            if (auth) {
                throw AuthRefusedException(tr("Cet appareil ne te reconnaît plus : appaire-le de nouveau"))
            }
        }
        block(resp)
    }

    private fun check(r: Response, what: String) {
        if (r.isSuccessful) return
        val msg = runCatching { JSONObject(r.body?.string() ?: "").optString("error") }.getOrNull()?.ifEmpty { null }
        throw IOException("$what : ${msg ?: tr("erreur %1\$s", r.code)}")
    }

    private val empty = ByteArray(0).toRequestBody(null)

    private fun entry(rel: String, o: JSONObject) =
        RemoteEntry(o.optString("name"), rel, o.optBoolean("dir"), o.optLong("size"), o.optLong("modified"))

    override fun list(path: String): List<RemoteEntry> = call(req(url("api/list", "path" to abs(path), "hidden" to "1")).get().build()) { r ->
        check(r, tr("Lecture du dossier"))
        val a = JSONObject(r.body?.string() ?: "{}").optJSONArray("items") ?: return@call emptyList()
        (0 until a.length()).map { i -> a.getJSONObject(i).let { o -> entry(RemotePaths.join(path, o.optString("name")), o) } }
    }

    override fun stat(path: String): RemoteEntry? = call(req(url("api/stat", "path" to abs(path))).get().build()) { r ->
        if (r.code == 404) return@call null
        check(r, tr("Lecture"))
        entry(path.trim('/'), JSONObject(r.body?.string() ?: "{}"))
    }

    override fun mkdir(path: String) = call(
        req(url("api/mkdir", "path" to abs(RemotePaths.parent(path)), "name" to RemotePaths.name(path))).post(empty).build(),
    ) { r -> if (r.code != 409) check(r, tr("Création du dossier")) }

    /** Filezz supprime un dossier avec son contenu en une seule requête. */
    override fun delete(path: String, isDir: Boolean) = call(req(url("api/delete", "path" to abs(path))).post(empty).build()) { check(it, tr("Suppression")) }

    override fun deleteFile(path: String) = delete(path, false)
    override fun deleteEmptyDir(path: String) = delete(path, true)

    override fun rename(path: String, newName: String, isDir: Boolean) =
        call(req(url("api/rename", "path" to abs(path), "name" to newName)).post(empty).build()) { check(it, tr("Renommage")) }

    override fun renameTo(from: String, to: String) {
        if (RemotePaths.parent(from) == RemotePaths.parent(to)) rename(from, RemotePaths.name(to), false)
        else moveWithin(from, RemotePaths.parent(to), false)
    }

    override fun copyWithin(path: String, destDir: String, isDir: Boolean) =
        call(req(url("api/copy", "path" to abs(path), "to" to abs(destDir))).post(empty).build()) { check(it, tr("Copie")) }

    override fun moveWithin(path: String, destDir: String, isDir: Boolean) =
        call(req(url("api/move", "path" to abs(path), "to" to abs(destDir))).post(empty).build()) { check(it, tr("Déplacement")) }

    override fun retrieve(path: String, out: OutputStream, onChunk: (Long) -> Unit) = call(req(url("api/file", "path" to abs(path))).get().build()) { r ->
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
        val q = mutableListOf("path" to abs(RemotePaths.parent(path)), "name" to RemotePaths.name(path))
        if (modified > 0) q += "modified" to modified.toString()
        call(req(url("api/upload", *q.toTypedArray())).put(body).build()) { check(it, tr("Envoi")) }
    }

    /** Télécommande : une touche (« up », « ok », « back »…). */
    fun key(k: String) = call(req(url("link/key", "k" to k)).post(empty).build()) { check(it, tr("Télécommande")) }

    /** Prévient l'appareil qu'un envoi est terminé (il affiche « 3 fichiers reçus »). */
    fun received(count: Int, folder: String) =
        call(req(url("link/received", "count" to count.toString(), "folder" to abs(folder))).post(empty).build()) { check(it, tr("Envoi")) }

    /** Envoie un flux (ex. une photo de la galerie) dans [dir] ; renvoie le nom retenu par l'appareil. */
    fun send(dir: String, name: String, length: Long, modified: Long, input: InputStream, onChunk: (Long) -> Unit): String {
        val target = unique(dir, name, false)
        store(target, input, length, modified, onChunk)
        return RemotePaths.name(target)
    }

    /** Dossier où arrivent les envois : « Download/Filezz » (créé au besoin). */
    fun inbox(): String {
        if (stat(INBOX_PARENT) == null) mkdir(INBOX_PARENT)
        if (stat(INBOX) == null) mkdir(INBOX)
        return INBOX
    }

    override fun test(): String {
        val n = list("").size
        return tr("%1\$s élément%2\$s", n, if (n > 1) "s" else "")
    }

    companion object {
        const val INBOX_PARENT = "Download"
        const val INBOX = "Download/Filezz"
    }
}
