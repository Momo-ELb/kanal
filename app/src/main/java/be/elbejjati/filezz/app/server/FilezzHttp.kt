package be.elbejjati.filezz.app.server

import be.elbejjati.filezz.app.util.tr

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLConnection
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Page web d'envoi et de réception : un petit serveur HTTP/1.1 sans dépendance.
 * - `GET /` : la page (HTML + JS), `GET /api/list`, `GET /api/file` (avec Range pour les vidéos),
 *   `GET /api/zip` (dossier en ZIP), `PUT /api/upload` (corps brut, un fichier par requête), `POST /api/mkdir`.
 * - Gestion à distance : `GET /api/stat`, `POST /api/delete`, `/api/rename`, `/api/copy`, `/api/move`.
 * - Accès protégé par une clé ([key]) donnée dans l'adresse (QR code), puis gardée dans un cookie,
 *   ou par le jeton d'un appareil Filezz appairé (`Authorization: Bearer …`, voir [LinkHost]).
 * - Filezz Link ([link]) : `GET /link/info`, `POST /link/ask` (« affiche ton code ») et `POST /link/pair` sans clé ; `POST /link/key` (télécommande)
 *   et `POST /link/received` (fin d'un envoi) réservés aux appareils appairés.
 * - Impossible de sortir de [root] (chemins canoniques vérifiés).
 */
class FilezzHttp(
    root: File,
    private val port: Int,
    val key: String,
    private val deviceName: String = "Filezz",
    private val page: () -> ByteArray = { defaultPage() },
    private val listener: Listener = object : Listener {},
    private val link: LinkHost? = null,
    /** false : page web désactivée dans les réglages ; seuls les appareils Filezz (appairage, jeton) ont une réponse. */
    private val web: Boolean = true,
) {
    interface Listener {
        fun onClient(address: String, userAgent: String?) {}
        fun onTransfer(name: String, incoming: Boolean, size: Long, address: String) {}
    }

    private val rootDir: File = root.canonicalFile
    private var server: ServerSocket? = null
    private var pool: ExecutorService? = null
    @Volatile private var running = false

    val localPort: Int get() = server?.localPort ?: port

    fun start() {
        val s = ServerSocket()
        s.reuseAddress = true
        try {
            s.bind(InetSocketAddress(port))
        } catch (e: IOException) {
            runCatching { s.close() }
            throw e
        }
        server = s
        running = true
        val p = Executors.newFixedThreadPool(8) { r -> Thread(r, "filezz-http").apply { isDaemon = true } }
        pool = p
        Thread({
            while (running) {
                val sock = try { s.accept() } catch (_: IOException) { break }
                runCatching { p.execute { handle(sock) } }.onFailure { runCatching { sock.close() } }
            }
        }, "filezz-http-accept").apply { isDaemon = true }.start()
    }

    fun stop() {
        running = false
        runCatching { server?.close() }
        pool?.shutdownNow()
        server = null
        pool = null
    }

    // --- Requêtes -------------------------------------------------------------------------------

    private class Req(
        val method: String,
        val path: String,
        val query: Map<String, String>,
        val headers: Map<String, String>,
        val body: InputStream,
        val address: String,
    ) {
        fun header(name: String) = headers[name.lowercase(Locale.ROOT)]
        val cookies: Map<String, String> by lazy {
            (header("cookie") ?: "").split(';').mapNotNull { p -> p.trim().split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        }
    }

    /** [auth] : refus d'accès (appareil non appairé, clé fausse), signalé à part pour ne pas dépendre de la langue du message. */
    private class HttpError(val code: Int, message: String, val auth: Boolean = false) : Exception(message)

    private fun handle(sock: Socket) {
        sock.use { s ->
            s.soTimeout = 60_000
            val input = BufferedInputStream(s.getInputStream(), 64 * 1024)
            val out = BufferedOutputStream(s.getOutputStream(), 64 * 1024)
            val address = (s.remoteSocketAddress as? InetSocketAddress)?.address?.hostAddress ?: "?"
            val req = try {
                readRequest(input, address) ?: return
            } catch (_: Exception) {
                return
            }
            try {
                route(req, out)
            } catch (e: HttpError) {
                runCatching { sendText(out, e.code, e.message ?: "", json = req.path.startsWith("/api/") || req.path.startsWith("/link/"), auth = e.auth) }
            } catch (_: SocketException) {
                // le navigateur a fermé la connexion (annulation d'un envoi, lecture vidéo interrompue)
            } catch (e: Exception) {
                runCatching { sendText(out, 500, e.message ?: tr("Erreur"), json = req.path.startsWith("/api/")) }
            }
            runCatching { out.flush() }
        }
    }

    /** Une ligne d'en-tête, lue en UTF-8 (certains clients envoient l'adresse sans l'encoder). */
    private fun readLine(input: InputStream): String? {
        val buf = java.io.ByteArrayOutputStream(256)
        while (true) {
            val c = input.read()
            if (c < 0) return if (buf.size() == 0) null else buf.toString("UTF-8")
            if (c == '\n'.code) return buf.toString("UTF-8").trimEnd('\r')
            buf.write(c)
            if (buf.size() > 16 * 1024) throw IOException(tr("En-tête trop long"))
        }
    }

    private fun readRequest(input: InputStream, address: String): Req? {
        val line = readLine(input) ?: return null
        val parts = line.split(' ')
        if (parts.size < 2) return null
        val headers = HashMap<String, String>()
        while (true) {
            val h = readLine(input) ?: break
            if (h.isEmpty()) break
            val i = h.indexOf(':')
            if (i > 0) headers[h.substring(0, i).trim().lowercase(Locale.ROOT)] = h.substring(i + 1).trim()
            if (headers.size > 100) throw IOException(tr("Trop d'en-têtes"))
        }
        val target = parts[1]
        val path = target.substringBefore('?')
        val query = target.substringAfter('?', "").split('&').filter { it.isNotEmpty() }.associate { kv ->
            val k = kv.substringBefore('=')
            val v = kv.substringAfter('=', "")
            URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
        }
        return Req(parts[0].uppercase(Locale.ROOT), URLDecoder.decode(path, "UTF-8"), query, headers, input, address)
    }

    private fun authorized(r: Req): Boolean {
        val given = r.query["k"] ?: r.cookies["filezz_k"] ?: return false
        val ok = MessageDigest.isEqual(given.toByteArray(), key.toByteArray())
        // Essayer toutes les clés une à une devient impraticable ; sans effet pour qui a la bonne.
        if (!ok) Thread.sleep(WRONG_KEY_DELAY_MS)
        return ok
    }

    /** L'appareil appairé qui présente son jeton, ou null. */
    private fun linked(r: Req): LinkClient? {
        val h = link ?: return null
        val auth = r.header("authorization") ?: return null
        if (!auth.startsWith("Bearer ", ignoreCase = true)) return null
        return h.registry.find(auth.substring(7).trim())
    }

    /** Taille annoncée du corps ; négative ou illisible, la requête est refusée. */
    private fun bodyLength(r: Req): Long =
        r.header("content-length")?.toLongOrNull()?.takeIf { it >= 0 } ?: throw HttpError(411, tr("Taille manquante"))

    private fun readJson(r: Req): JSONObject {
        val length = bodyLength(r)
        if (length > 8192) throw HttpError(400, tr("Requête trop grande"))
        val buf = ByteArray(length.toInt())
        var off = 0
        while (off < buf.size) {
            val n = r.body.read(buf, off, buf.size - off)
            if (n < 0) break
            off += n
        }
        return runCatching { JSONObject(String(buf, 0, off, Charsets.UTF_8)) }.getOrElse { throw HttpError(400, tr("JSON invalide")) }
    }

    private fun sendJson(out: OutputStream, code: Int, o: JSONObject) =
        sendBytes(out, code, "application/json; charset=utf-8", o.toString().toByteArray())

    private fun linkRoute(r: Req, out: OutputStream, h: LinkHost): Boolean {
        when {
            r.method == "GET" && r.path == "/link/info" -> {
                sendJson(out, 200, h.identity().toJson().put("pairing", h.pairing.current() != null).put("port", localPort))
            }
            // « Appairer » touché sur l'autre appareil : le code s'affiche ici, et seulement ici (jamais dans la réponse).
            r.method == "POST" && r.path == "/link/ask" -> {
                val o = readJson(r)
                sendJson(out, 200, JSONObject().put("shown", h.events.onAsk(o.optString("id"), o.optString("name"), o.optString("kind"))))
            }
            r.method == "POST" && r.path == "/link/pair" -> {
                val o = readJson(r)
                when (val res = h.pairing.pair(o.optString("code"), o.optString("id"), o.optString("name"), o.optString("kind"))) {
                    is LinkPairing.Result.Ok -> {
                        h.events.onPaired(res.client)
                        sendJson(out, 200, h.identity().toJson().put("token", res.token))
                    }
                    is LinkPairing.Result.WrongCode ->
                        sendJson(out, 403, JSONObject().put("error", tr("Code faux")).put("triesLeft", res.triesLeft))
                    LinkPairing.Result.TooManyTries ->
                        sendJson(out, 429, JSONObject().put("error", tr("Trop d’essais : un nouveau code s’affiche sur l’appareil")))
                    LinkPairing.Result.NotPairing ->
                        sendJson(out, 409, JSONObject().put("error", tr("L’appairage n’est pas ouvert sur l’appareil")))
                }
            }
            else -> return false
        }
        return true
    }

    private fun route(r: Req, out: OutputStream) {
        link?.let { if (linkRoute(r, out, it)) return }
        val peer = linked(r)
        if (peer != null) {
            listener.onClient(r.address, tr("Filezz · %1\$s", peer.name))
            when {
                r.method == "POST" && r.path == "/link/key" -> {
                    val key = r.query["k"] ?: throw HttpError(400, tr("Touche manquante"))
                    if (key !in LinkHost.KEYS) throw HttpError(400, tr("Touche inconnue"))
                    link!!.events.onKey(key, peer)
                    sendJson(out, 200, JSONObject().put("ok", true))
                    return
                }
                r.method == "POST" && r.path == "/link/received" -> {
                    val n = r.query["count"]?.toIntOrNull() ?: 0
                    link!!.events.onReceived(n, r.query["folder"] ?: "", peer)
                    sendJson(out, 200, JSONObject().put("ok", true))
                    return
                }
            }
            apiRoute(r, out)
            return
        }
        if (r.path.startsWith("/link/")) throw HttpError(403, tr("Appareil non appairé"), auth = true)
        if (!web || !authorized(r)) {
            if (r.path == "/" || r.path == "/index.html") {
                sendBytes(out, 403, "text/html; charset=utf-8", deniedPage().toByteArray())
                return
            }
            throw HttpError(403, tr("Clé d’accès manquante ou fausse"), auth = true)
        }
        // Tout appareil qui présente la bonne clé apparaît parmi les appareils connectés (le service dédoublonne).
        listener.onClient(r.address, r.header("user-agent"))
        if (r.path == "/" || r.path == "/index.html") {
            sendBytes(
                out, 200, "text/html; charset=utf-8", page(),
                extra = listOf("Set-Cookie" to "filezz_k=$key; Path=/; SameSite=Strict; HttpOnly", "Cache-Control" to "no-store"),
            )
            return
        }
        apiRoute(r, out)
    }

    private fun apiRoute(r: Req, out: OutputStream) {
        when {
            r.method == "GET" && r.path == "/api/list" -> list(r, out)
            r.method == "GET" && r.path == "/api/stat" -> stat(r, out)
            r.method == "GET" && r.path == "/api/file" -> file(r, out)
            r.method == "GET" && r.path == "/api/zip" -> zip(r, out)
            (r.method == "PUT" || r.method == "POST") && r.path == "/api/upload" -> upload(r, out)
            r.method == "POST" && r.path == "/api/mkdir" -> mkdir(r, out)
            r.method == "POST" && r.path == "/api/delete" -> delete(r, out)
            r.method == "POST" && r.path == "/api/rename" -> rename(r, out)
            r.method == "POST" && (r.path == "/api/copy" || r.path == "/api/move") -> copyOrMove(r, out, move = r.path == "/api/move")
            r.path == "/favicon.ico" -> sendBytes(out, 204, "image/x-icon", ByteArray(0))
            else -> throw HttpError(404, tr("Introuvable"))
        }
    }

    private fun itemJson(f: File): JSONObject =
        JSONObject().put("name", f.name).put("dir", f.isDirectory).put("size", if (f.isDirectory) 0 else f.length())
            .put("modified", f.lastModified()).put("count", if (f.isDirectory) (f.list()?.count { !it.startsWith(".") } ?: 0) else 0)

    private fun stat(r: Req, out: OutputStream) {
        val f = resolve(r.query["path"] ?: "")
        if (!f.exists()) throw HttpError(404, tr("Introuvable"))
        sendJson(out, 200, itemJson(f).put("path", relOf(f)))
    }

    private fun existing(r: Req, param: String = "path"): File {
        val f = resolve(r.query[param] ?: throw HttpError(400, tr("Chemin manquant")))
        if (f == rootDir) throw HttpError(403, tr("Le dossier partagé lui-même ne se modifie pas"))
        if (!f.exists()) throw HttpError(404, tr("Introuvable"))
        return f
    }

    private fun delete(r: Req, out: OutputStream) {
        val f = existing(r)
        if (!f.deleteRecursively()) throw HttpError(500, tr("Suppression impossible"))
        sendJson(out, 200, JSONObject().put("ok", true))
    }

    private fun rename(r: Req, out: OutputStream) {
        val f = existing(r)
        val name = safeName(r.query["name"] ?: throw HttpError(400, tr("Nom manquant")))
        val target = File(f.parentFile, name)
        if (target.exists()) throw HttpError(409, tr("« %1\$s » existe déjà", name))
        if (!f.renameTo(target)) throw HttpError(500, tr("Renommage impossible"))
        sendJson(out, 200, itemJson(target).put("path", relOf(target)))
    }

    private fun copyOrMove(r: Req, out: OutputStream, move: Boolean) {
        val f = existing(r)
        val dest = resolve(r.query["to"] ?: "")
        if (!dest.isDirectory) throw HttpError(404, tr("Dossier de destination introuvable"))
        if (f.isDirectory && (dest == f || dest.path.startsWith(f.path + "/"))) throw HttpError(400, tr("Impossible de mettre un dossier dans lui-même"))
        if (move && f.parentFile == dest) { sendJson(out, 200, itemJson(f).put("path", relOf(f))); return }
        val target = unique(dest, f.name)
        val ok = if (move) f.renameTo(target) || (f.copyRecursively(target) && f.deleteRecursively()) else f.copyRecursively(target)
        if (!ok) throw HttpError(500, if (move) tr("Déplacement impossible") else tr("Copie impossible"))
        sendJson(out, 200, itemJson(target).put("path", relOf(target)))
    }

    /** Fichier ou dossier de [rel] dans le dossier partagé ; refuse tout ce qui en sort. */
    fun resolve(rel: String): File {
        val clean = rel.replace('\\', '/').trim('/')
        val f = if (clean.isEmpty()) rootDir else File(rootDir, clean).canonicalFile
        val ok = f == rootDir || f.path.startsWith(rootDir.path.trimEnd('/') + "/")
        if (!ok) throw HttpError(403, tr("Chemin refusé"))
        return f
    }

    private fun relOf(f: File): String = f.path.removePrefix(rootDir.path).trim('/')

    private fun safeName(name: String): String {
        val n = name.replace('\\', '/').substringAfterLast('/').trim()
        if (n.isEmpty() || n == "." || n == ".." || n.contains('\u0000')) throw HttpError(400, tr("Nom de fichier refusé"))
        return n
    }

    private fun unique(dir: File, name: String): File {
        val first = File(dir, name)
        if (!first.exists()) return first
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 2
        while (File(dir, "$base ($i)$ext").exists()) i++
        return File(dir, "$base ($i)$ext")
    }

    private fun list(r: Req, out: OutputStream) {
        val dir = resolve(r.query["path"] ?: "")
        if (!dir.isDirectory) throw HttpError(404, tr("Dossier introuvable"))
        val hidden = r.query["hidden"] == "1"
        val items = (dir.listFiles() ?: emptyArray())
            .filter { hidden || !it.name.startsWith(".") }
            .sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase(Locale.ROOT) }))
            .map { f -> itemJson(f) }
        val body = JSONObject()
            .put("device", deviceName)
            .put("path", relOf(dir))
            .put("name", if (dir == rootDir) tr("Dossier partagé") else dir.name)
            .put("free", rootDir.usableSpace)
            .put("items", JSONArray(items))
        sendBytes(out, 200, "application/json; charset=utf-8", body.toString().toByteArray())
    }

    private val httpDate get() = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US).apply { timeZone = TimeZone.getTimeZone("GMT") }

    private fun contentDisposition(name: String, attachment: Boolean): String {
        val ascii = name.replace(Regex("[^\\x20-\\x7E]"), "_").replace("\"", "")
        val utf = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
        return "${if (attachment) "attachment" else "inline"}; filename=\"$ascii\"; filename*=UTF-8''$utf"
    }

    private fun file(r: Req, out: OutputStream) {
        val f = resolve(r.query["path"] ?: throw HttpError(400, tr("Chemin manquant")))
        if (!f.isFile) throw HttpError(404, tr("Fichier introuvable"))
        val len = f.length()
        val type = URLConnection.guessContentTypeFromName(f.name) ?: "application/octet-stream"
        val range = r.header("range")?.let { parseRange(it, len) }
        // Un document qui peut contenir un script (HTML, SVG…) est toujours téléchargé : ouvert dans le navigateur, il
        // aurait la clé d'accès et pourrait lire, modifier ou supprimer tout le dossier partagé.
        val active = f.extension.lowercase(Locale.ROOT) in ACTIVE_EXTENSIONS || type.contains("html") || type.endsWith("xml")
        val attachment = active || r.query["dl"] == "1"
        val headers = mutableListOf(
            "Accept-Ranges" to "bytes",
            "Last-Modified" to httpDate.format(Date(f.lastModified())),
            "Content-Disposition" to contentDisposition(f.name, attachment),
        )
        if (active) headers += "Content-Security-Policy" to "sandbox; default-src 'none'"
        if (range != null) {
            val (start, end) = range
            headers += "Content-Range" to "bytes $start-$end/$len"
            writeHead(out, 206, type, end - start + 1, headers)
            RandomAccessFile(f, "r").use { raf ->
                raf.seek(start)
                copyN(raf, out, end - start + 1)
            }
        } else {
            writeHead(out, 200, type, len, headers)
            f.inputStream().use { it.copyTo(out, 128 * 1024) }
            if (r.header("range") == null) listener.onTransfer(f.name, false, len, r.address)
        }
        out.flush()
    }

    private fun parseRange(h: String, len: Long): Pair<Long, Long>? {
        val m = Regex("bytes=(\\d*)-(\\d*)").find(h.trim()) ?: return null
        val (a, b) = m.destructured
        if (len == 0L) return null
        return when {
            a.isEmpty() && b.isNotEmpty() -> { val n = (b.toLongOrNull() ?: len).coerceAtMost(len); (len - n) to (len - 1) }
            a.isNotEmpty() -> {
                val start = a.toLongOrNull() ?: Long.MAX_VALUE
                val end = if (b.isEmpty()) len - 1 else (b.toLongOrNull() ?: Long.MAX_VALUE).coerceAtMost(len - 1)
                if (start > end || start >= len) throw HttpError(416, tr("Plage refusée"))
                start to end
            }
            else -> null
        }
    }

    private fun copyN(raf: RandomAccessFile, out: OutputStream, count: Long) {
        val buf = ByteArray(128 * 1024)
        var left = count
        while (left > 0) {
            val n = raf.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) break
            out.write(buf, 0, n)
            left -= n
        }
    }

    private fun zip(r: Req, out: OutputStream) {
        val dir = resolve(r.query["path"] ?: "")
        if (!dir.isDirectory) throw HttpError(404, tr("Dossier introuvable"))
        val name = (if (dir == rootDir) "Filezz" else dir.name) + ".zip"
        writeHead(out, 200, "application/zip", null, listOf("Content-Disposition" to contentDisposition(name, true)))
        ZipOutputStream(out).let { z ->
            dir.walkTopDown().filter { it.isFile && !it.name.startsWith(".") }.forEach { f ->
                z.putNextEntry(ZipEntry(f.relativeTo(dir).invariantSeparatorsPath).apply { time = f.lastModified() })
                f.inputStream().use { it.copyTo(z, 128 * 1024) }
                z.closeEntry()
            }
            z.finish()
        }
        out.flush()
        listener.onTransfer(name, false, 0, r.address)
    }

    private fun upload(r: Req, out: OutputStream) {
        val dir = resolve(r.query["path"] ?: "")
        if (!dir.isDirectory) throw HttpError(404, tr("Dossier introuvable"))
        val name = safeName(r.query["name"] ?: throw HttpError(400, tr("Nom manquant")))
        val length = bodyLength(r)
        if (length > dir.usableSpace) throw HttpError(507, tr("Pas assez de place sur le téléphone"))
        val target = unique(dir, name)
        val part = File(dir, ".${target.name}.filezz-part")
        try {
            part.outputStream().buffered(128 * 1024).use { o ->
                val buf = ByteArray(128 * 1024)
                var left = length
                while (left > 0) {
                    val n = r.body.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (n < 0) throw IOException(tr("Envoi interrompu"))
                    o.write(buf, 0, n)
                    left -= n
                }
            }
            if (!part.renameTo(target)) throw IOException(tr("Enregistrement impossible"))
            r.query["modified"]?.toLongOrNull()?.takeIf { it > 0 }?.let { target.setLastModified(it) }
        } catch (e: Exception) {
            part.delete()
            throw e
        }
        listener.onTransfer(target.name, true, length, r.address)
        sendBytes(out, 200, "application/json; charset=utf-8", JSONObject().put("name", target.name).put("size", length).toString().toByteArray())
    }

    private fun mkdir(r: Req, out: OutputStream) {
        val dir = resolve(r.query["path"] ?: "")
        val name = safeName(r.query["name"] ?: throw HttpError(400, tr("Nom manquant")))
        val f = File(dir, name)
        if (f.exists()) throw HttpError(409, tr("« %1\$s » existe déjà", name))
        if (!f.mkdir()) throw HttpError(500, tr("Création impossible"))
        sendBytes(out, 200, "application/json; charset=utf-8", JSONObject().put("name", name).toString().toByteArray())
    }

    // --- Réponses -------------------------------------------------------------------------------

    private fun reason(code: Int) = when (code) {
        200 -> "OK"; 204 -> "No Content"; 206 -> "Partial Content"; 400 -> "Bad Request"; 403 -> "Forbidden"; 404 -> "Not Found"
        409 -> "Conflict"; 411 -> "Length Required"; 416 -> "Range Not Satisfiable"; 429 -> "Too Many Requests"
        507 -> "Insufficient Storage"; else -> "Error"
    }

    private fun writeHead(out: OutputStream, code: Int, type: String, length: Long?, extra: List<Pair<String, String>> = emptyList()) {
        val sb = StringBuilder("HTTP/1.1 $code ${reason(code)}\r\n")
        sb.append("Content-Type: $type\r\n")
        if (length != null) sb.append("Content-Length: $length\r\n")
        sb.append("Connection: close\r\n")
        sb.append("X-Content-Type-Options: nosniff\r\n")
        sb.append("Referrer-Policy: no-referrer\r\n")
        sb.append("X-Frame-Options: DENY\r\n")
        extra.forEach { (k, v) -> sb.append("$k: $v\r\n") }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.UTF_8))
    }

    private fun sendBytes(out: OutputStream, code: Int, type: String, body: ByteArray, extra: List<Pair<String, String>> = emptyList()) {
        val headers = if (type.startsWith("text/html")) extra + ("Content-Security-Policy" to
            "default-src 'self'; style-src 'self' 'unsafe-inline'; script-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; media-src 'self'") else extra
        writeHead(out, code, type, body.size.toLong(), headers)
        out.write(body)
        out.flush()
    }

    private fun sendText(out: OutputStream, code: Int, message: String, json: Boolean, auth: Boolean = false) {
        if (json) sendBytes(out, code, "application/json; charset=utf-8", JSONObject().put("error", message).apply { if (auth) put("auth", true) }.toString().toByteArray())
        else sendBytes(out, code, "text/plain; charset=utf-8", message.toByteArray())
    }

    private fun deniedPage() = """<!doctype html><html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Filezz</title><style>body{font-family:system-ui,-apple-system,"Segoe UI",Roboto,sans-serif;background:#F3F4F7;color:#0F1218;display:flex;min-height:100vh;align-items:center;justify-content:center;margin:0}
div{background:#fff;border:1px solid #E3E6EC;border-radius:24px;padding:32px;max-width:420px}h1{font-size:22px;margin:0 0 8px}p{color:#4F5665;line-height:1.5;margin:0}</style></head>
<body><div><h1>Clé d’accès manquante</h1><p>Ouvre l’adresse complète affichée dans Filezz (Transfert › Page web), ou scanne son QR code.</p></div></body></html>"""

    companion object {
        /** Attente imposée après une clé d'accès fausse. */
        const val WRONG_KEY_DELAY_MS = 300L

        /** Types que le navigateur exécuterait dans l'origine de la page. */
        private val ACTIVE_EXTENSIONS = setOf("html", "htm", "xhtml", "xht", "shtml", "mht", "mhtml", "svg", "svgz", "xml", "xsl", "xslt")

        /** La page embarquée (ressource Java `filezz-web/index.html`). */
        fun defaultPage(): ByteArray =
            FilezzHttp::class.java.getResourceAsStream("/filezz-web/index.html")?.use { it.readBytes() }
                ?: tr("<!doctype html><title>Filezz</title><p>Page indisponible</p>").toByteArray()
    }
}
