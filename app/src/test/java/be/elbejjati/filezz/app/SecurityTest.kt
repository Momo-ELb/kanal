package be.elbejjati.filezz.app

import be.elbejjati.filezz.app.data.ArchiveFormat
import be.elbejjati.filezz.app.data.Archives
import be.elbejjati.filezz.app.data.ConnType
import be.elbejjati.filezz.app.data.FilezzLinkFs
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.data.RemoteConn
import be.elbejjati.filezz.app.data.RemoteEntry
import be.elbejjati.filezz.app.data.ServerConfig
import be.elbejjati.filezz.app.data.StreamRemoteFs
import be.elbejjati.filezz.app.data.TrashStore
import be.elbejjati.filezz.app.data.WebDavFs
import be.elbejjati.filezz.app.server.FilezzFtp
import be.elbejjati.filezz.app.server.FilezzHttp
import be.elbejjati.filezz.app.server.FilezzSftp
import be.elbejjati.filezz.app.server.LinkPairing
import be.elbejjati.filezz.app.server.LinkRegistry
import be.elbejjati.filezz.app.server.ServerState
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.net.ftp.FTPClient
import org.apache.sshd.client.SshClient
import org.apache.sshd.client.channel.ClientChannelEvent
import org.apache.sshd.client.config.hosts.HostConfigEntryResolver
import org.apache.sshd.client.keyverifier.AcceptAllServerKeyVerifier
import org.apache.sshd.common.keyprovider.KeyIdentityProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// Tests de sécurité : chacun joue une attaque réaliste (appareil hostile sur le Wi-Fi, clé USB ou serveur piégé,
// archive malveillante) contre le vrai code de Filezz, et vérifie qu'elle échoue.

/** Page web : ce qu'un navigateur, ou un programme qui parle HTTP à la main, peut tenter. */
class HttpAttackTest {

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var root: File
    private lateinit var http: FilezzHttp

    @Before fun setUp() {
        root = tmp.newFolder("partage")
        File(root, "photo.jpg").writeText("jpg")
        http = FilezzHttp(root, 0, key = "TESTKEY")
        http.start()
    }

    @After fun tearDown() = http.stop()

    private class Reply(val code: Int, val headers: Map<String, String>, val body: String)

    /** Requête brute, sans les vérifications d'un client HTTP normal. */
    private fun raw(head: String, body: ByteArray = ByteArray(0)): Reply = Socket("127.0.0.1", http.localPort).use { s ->
        s.soTimeout = 10_000
        s.getOutputStream().apply { write(head.replace("\n", "\r\n").toByteArray()); write("\r\n\r\n".toByteArray()); write(body); flush() }
        s.shutdownOutput()
        val text = s.getInputStream().readBytes().toString(Charsets.UTF_8)
        val lines = text.substringBefore("\r\n\r\n").split("\r\n")
        Reply(
            lines[0].split(' ').getOrNull(1)?.toIntOrNull() ?: 0,
            lines.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() },
            text.substringAfter("\r\n\r\n", ""),
        )
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    @Test fun `un fichier HTML ou SVG du dossier partage ne s'execute jamais dans la page`() {
        // Ouvert en « inline », son script aurait la clé d'accès et pourrait tout lire et tout supprimer.
        for (name in listOf("piege.html", "piege.HTM", "piege.xhtml", "piege.svg", "piege.xml")) {
            File(root, name).writeText("<script>fetch('/api/delete?path=photo.jpg',{method:'POST'})</script>")
            val r = raw("GET /api/file?path=${enc(name)}&k=TESTKEY HTTP/1.1")
            assertEquals(name, 200, r.code)
            assertTrue("$name affiché dans la page : ${r.headers}", r.headers["content-disposition"].orEmpty().startsWith("attachment"))
            assertTrue("$name sans bac à sable", r.headers["content-security-policy"].orEmpty().contains("sandbox"))
        }
        // Les images, vidéos et PDF s'ouvrent toujours dans le navigateur.
        assertTrue(raw("GET /api/file?path=photo.jpg&k=TESTKEY HTTP/1.1").headers["content-disposition"].orEmpty().startsWith("inline"))
    }

    @Test fun `en-tetes de securite sur chaque reponse`() {
        for (path in listOf("/", "/?k=TESTKEY", "/api/list?path=&k=TESTKEY", "/api/list?path=", "/api/file?path=photo.jpg&k=TESTKEY")) {
            val h = raw("GET $path HTTP/1.1").headers
            assertEquals(path, "nosniff", h["x-content-type-options"])
            assertEquals(path, "no-referrer", h["referrer-policy"])
            assertEquals("$path : page incrustable dans un autre site", "DENY", h["x-frame-options"])
            assertNull("$path : lisible par un autre site", h["access-control-allow-origin"])
        }
        val cookie = raw("GET /?k=TESTKEY HTTP/1.1").headers.getValue("set-cookie")
        assertTrue(cookie, cookie.contains("HttpOnly") && cookie.contains("SameSite=Strict"))
    }

    @Test fun `un nom de fichier ne peut pas injecter d'en-tete`() {
        val name = "a\r\nSet-Cookie: filezz_k=PIRATE\r\nb.txt"
        File(root, name).writeText("x")
        val r = raw("GET /api/file?path=${enc(name)}&k=TESTKEY HTTP/1.1")
        assertEquals(200, r.code)
        assertNull(r.headers["set-cookie"])
    }

    @Test fun `requetes mal formees - une erreur nette, jamais un fichier vide ni un plantage`() {
        for (size in listOf("-1", "-5", "abc", "99999999999999999999999")) {
            val up = raw("PUT /api/upload?path=&name=x.bin&k=TESTKEY HTTP/1.1\nContent-Length: $size")
            assertTrue("Content-Length $size : ${up.code}", up.code in 400..499)
            assertFalse("Content-Length $size a créé un fichier", File(root, "x.bin").exists())
        }
        for (range in listOf("bytes=99999999999999999999-", "bytes=500-", "bytes=9-2")) {
            assertEquals(range, 416, raw("GET /api/file?path=photo.jpg&k=TESTKEY HTTP/1.1\nRange: $range").code)
        }
        for (junk in listOf("", "GET", "GET /%zz HTTP/1.1", "GET /${"a".repeat(20_000)} HTTP/1.1", "\u0000\u0001\u0002")) raw(junk)
        // Le serveur répond toujours.
        assertEquals(200, raw("GET /api/list?path=&k=TESTKEY HTTP/1.1").code)
    }

    @Test fun `chemins qui tentent de sortir du dossier partage`() {
        File(tmp.root, "secret.txt").writeText("SECRET")
        File(tmp.root, "partage-voisin").mkdir()
        File(tmp.root, "partage-voisin/secret.txt").writeText("SECRET")
        val paths = listOf("../secret.txt", "..\\secret.txt", "/../secret.txt", "./../secret.txt", "a/../../secret.txt", "../partage-voisin/secret.txt", "....//secret.txt")
        for (p in paths) for (route in listOf("GET /api/file?path=", "GET /api/stat?path=", "POST /api/delete?path=")) {
            val r = raw("$route${enc(p)}&k=TESTKEY HTTP/1.1\nContent-Length: 0")
            assertTrue("$route$p : ${r.code}", r.code in listOf(403, 404))
            assertFalse(r.body.contains("SECRET"))
        }
        assertTrue(File(tmp.root, "secret.txt").exists())
        assertTrue(File(tmp.root, "partage-voisin/secret.txt").exists())
        // Un double encodage n'est décodé qu'une fois.
        assertEquals(404, raw("GET /api/file?path=%252e%252e%252fsecret.txt&k=TESTKEY HTTP/1.1").code)
    }

    @Test fun `une cle fausse fait attendre - deviner la cle prendrait des annees`() {
        val t = System.nanoTime()
        repeat(3) { assertEquals(403, raw("GET /api/list?path=&k=FAUX$it HTTP/1.1").code) }
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t) >= 3 * FilezzHttp.WRONG_KEY_DELAY_MS)
        val ok = System.nanoTime()
        assertEquals(200, raw("GET /api/list?path=&k=TESTKEY HTTP/1.1").code)
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - ok) < FilezzHttp.WRONG_KEY_DELAY_MS)
    }
}

/** Serveurs FTP et SFTP : rebond, essais de mots de passe, exécution de commandes. */
class ServerAttackTest {

    @get:Rule val tmp = TemporaryFolder()
    private var ftp: FilezzFtp? = null
    private var sftp: FilezzSftp? = null

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private fun config() = ServerConfig(
        ftpEnabled = true, sftpEnabled = true, ftpPort = freePort(), sftpPort = freePort(),
        user = "filezz", password = "Toit-2026-ok", anonymous = false, root = tmp.newFolder("partage").absolutePath,
    )

    @After fun tearDown() { ftp?.stop(); sftp?.stop(); ServerState.reset() }

    @Test fun `FTP - pas de rebond vers une autre machine`() {
        val cfg = config()
        ftp = FilezzFtp(cfg).also { it.start() }
        val c = FTPClient().apply { connect("127.0.0.1", cfg.ftpPort); assertTrue(login(cfg.user, cfg.password)) }
        // PORT vers une autre adresse : le téléphone servirait à scanner ou attaquer le reste du réseau.
        assertTrue("PORT accepté vers 10.1.2.3 : ${c.replyString}", c.sendCommand("PORT 10,1,2,3,0,22") >= 500)
        assertTrue("EPRT accepté vers 10.1.2.3 : ${c.replyString}", c.sendCommand("EPRT |1|10.1.2.3|22|") >= 500)
        // Le mode actif vers sa propre adresse reste possible.
        assertEquals(200, c.sendCommand("PORT 127,0,0,1,200,10"))
        c.disconnect()
    }

    @Test fun `FTP - un autre appareil ne peut pas voler un telechargement`() {
        val cfg = config()
        File(cfg.root, "prive.txt").writeText("PRIVE")
        ftp = FilezzFtp(cfg).also { it.start() }
        val c = FTPClient().apply { connect("127.0.0.1", cfg.ftpPort); assertTrue(login(cfg.user, cfg.password)) }
        assertEquals(227, c.sendCommand("PASV"))
        val (hi, lo) = Regex("(\\d+),(\\d+)\\)").find(c.replyString)!!.destructured
        // Le voleur (127.0.0.2) se connecte au port annoncé avant le vrai client (127.0.0.1).
        Socket().use { thief ->
            thief.bind(InetSocketAddress("127.0.0.2", 0))
            thief.connect(InetSocketAddress("127.0.0.1", hi.toInt() * 256 + lo.toInt()), 3_000)
            thief.soTimeout = 3_000
            c.sendCommand("RETR prive.txt")
            assertEquals("", runCatching { thief.getInputStream().readBytes().toString(Charsets.UTF_8) }.getOrDefault(""))
        }
        c.disconnect()
    }

    @Test fun `FTP - la connexion se ferme apres trois mots de passe faux`() {
        val cfg = config()
        ftp = FilezzFtp(cfg).also { it.start() }
        val c = FTPClient().apply { connect("127.0.0.1", cfg.ftpPort) }
        repeat(3) { runCatching { assertFalse(c.login("filezz", "faux-$it")) } }
        val still = runCatching { c.login(cfg.user, cfg.password) }.getOrDefault(false)
        assertFalse("la connexion devait être coupée", still)
    }

    @Test fun `FTP - anonyme refuse quand il n'est pas active`() {
        val cfg = config()
        ftp = FilezzFtp(cfg).also { it.start() }
        val c = FTPClient().apply { connect("127.0.0.1", cfg.ftpPort) }
        assertFalse(c.login("anonymous", "x@y"))
        c.disconnect()
    }

    @Test fun `SFTP - ni shell, ni commande, ni tunnel`() {
        val cfg = config()
        sftp = FilezzSftp(cfg, File(tmp.root, "cle.pem").toPath()).also { it.start() }
        val client = SshClient.setUpDefaultClient().apply {
            serverKeyVerifier = AcceptAllServerKeyVerifier.INSTANCE
            hostConfigEntryResolver = HostConfigEntryResolver.EMPTY
            keyIdentityProvider = KeyIdentityProvider.EMPTY_KEYS_PROVIDER
            start()
        }
        try {
            val s = client.connect(cfg.user, "127.0.0.1", cfg.sftpPort).verify(10, TimeUnit.SECONDS).session
            s.addPasswordIdentity(cfg.password)
            s.auth().verify(10, TimeUnit.SECONDS)
            for (ch in listOf(s.createExecChannel("echo PIRATE"), s.createShellChannel())) {
                val said = ByteArrayOutputStream()
                ch.out = said
                ch.`in` = "echo PIRATE\n".byteInputStream()
                runCatching { ch.open().verify(5, TimeUnit.SECONDS) }
                ch.waitFor(setOf(ClientChannelEvent.CLOSED), 3_000)
                assertEquals("${ch.javaClass.simpleName} : commande exécutée", "", said.toString())
                assertNotEquals("${ch.javaClass.simpleName} : commande exécutée", 0, ch.exitStatus)
                ch.close(true)
            }
            val hidden = ServerSocket(0)
            hidden.soTimeout = 1_500
            runCatching {
                s.createDirectTcpipChannel(
                    org.apache.sshd.common.util.net.SshdSocketAddress("127.0.0.1", 0),
                    org.apache.sshd.common.util.net.SshdSocketAddress("127.0.0.1", hidden.localPort),
                ).open().verify(3, TimeUnit.SECONDS)
            }
            assertTrue("tunnel ouvert vers une autre machine", runCatching { hidden.accept() }.isFailure)
            hidden.close()
        } finally {
            client.stop()
        }
    }
}

/** Appairage : un appareil du Wi-Fi qui essaie tous les codes pendant que l'écran est ouvert. */
class PairingAttackTest {

    @get:Rule val tmp = TemporaryFolder()

    @Test fun `essayer tous les codes ne marche pas pendant que l'ecran est ouvert`() {
        var now = 1_000_000L
        val pairing = LinkPairing(LinkRegistry(File(tmp.root, "c.json")), clock = { now })
        pairing.start()
        var tested = 0
        // Cinq minutes d'essais, un par milliseconde.
        repeat(5 * 60_000) {
            now++
            val code = pairing.current()!!.code
            val wrong = if (code == "000000") "111111" else "000000"
            val before = pairing.current()
            pairing.pair(wrong, "pirate", "pirate", "phone")
            if (pairing.current() != before) tested++
        }
        assertTrue("$tested codes essayés en 5 minutes", tested <= 100)
    }

    @Test fun `apres la pause, le bon code marche de nouveau`() {
        var now = 1_000_000L
        val pairing = LinkPairing(LinkRegistry(File(tmp.root, "c.json")), clock = { now })
        pairing.start()
        repeat(2 * 5) { val c = pairing.current()!!.code; pairing.pair(if (c == "000000") "111111" else "000000", "x", "x", "phone") }
        assertEquals(LinkPairing.Result.TooManyTries, pairing.pair(pairing.current()!!.code, "tel", "Pixel", "phone"))
        now += LinkPairing.LOCKOUT_MS
        assertTrue(pairing.pair(pairing.current()!!.code, "tel", "Pixel", "phone") is LinkPairing.Result.Ok)
    }

    @Test fun `mots de passe et cles generes - assez longs, jamais deux fois les memes`() {
        val passwords = List(500) { Prefs.generatePassword() }
        val keys = List(500) { Prefs.generateKey() }
        assertEquals(500, passwords.toSet().size)
        assertTrue(keys.toSet().size >= 499)
        assertTrue(passwords.all { it.length >= 12 })
        assertTrue(keys.all { it.matches(Regex("[A-HJ-NP-Z2-9]{6}")) })
    }
}

/** Fichiers hostiles : index de corbeille planté sur une clé USB, serveurs qui mentent sur les noms, archives piégées. */
class HostileFilesTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun trashIndex(root: File, vararg items: JSONObject) {
        val dir = File(root, TrashStore.DIR).apply { mkdirs() }
        File(dir, "index.json").writeText(JSONObject().put("items", JSONArray(items.toList())).toString())
    }

    private fun item(id: String, name: String = "x") =
        JSONObject().put("id", id).put("name", name).put("path", "/tmp/x").put("deletedAt", 0L).put("size", 1).put("isDir", true)

    @Test fun `une corbeille piegee ne fait rien supprimer en dehors d'elle`() {
        // Filezz purge au démarrage la corbeille de chaque volume, clés USB comprises.
        val usb = tmp.newFolder("usb")
        val photos = tmp.newFolder("DCIM").also { File(it, "vacances.jpg").writeText("photo") }
        File(usb, "dossier").mkdirs()
        trashIndex(usb, item("../../DCIM"), item(".."), item("."), item(""), item("../dossier"), item("a/../../../DCIM"), item("index.json"))
        val store = TrashStore({ listOf(usb) })
        store.purgeExpired()
        store.empty()
        assertTrue("photos du téléphone supprimées", File(photos, "vacances.jpg").exists())
        assertTrue(File(usb, "dossier").exists())
        assertTrue(store.list().isEmpty())
    }

    @Test fun `restaurer une corbeille piegee ne sort pas du dossier d'origine`() {
        val usb = tmp.newFolder("usb")
        val target = File(usb, "Documents").apply { mkdirs() }
        File(usb, TrashStore.DIR).mkdirs()
        File(usb, "${TrashStore.DIR}/ok").writeText("pirate")
        File(target, "x").writeText("déjà là")
        trashIndex(usb, item("ok", "../../evade.txt").put("path", File(target, "x").path))
        TrashStore({ listOf(usb) }).let { it.restore(it.list()) }
        assertFalse(File(tmp.root, "evade.txt").exists())
        assertFalse(File(usb, "evade.txt").exists())
    }

    /** Serveur de fichiers qui annonce les noms qu'il veut. */
    private class LyingFs(private val names: List<String>) : StreamRemoteFs() {
        override val id = "pirate"
        override fun list(path: String) = names.map { RemoteEntry(it, "dossier/$it", false, 4, 0) }
        override fun stat(path: String) = RemoteEntry("dossier", path, path == "dossier", 0, 0)
        override fun retrieve(path: String, out: OutputStream, onChunk: (Long) -> Unit) = out.write("evil".toByteArray())
        override fun store(path: String, input: InputStream, length: Long, modified: Long, onChunk: (Long) -> Unit) = Unit
        override fun deleteFile(path: String) = Unit
        override fun deleteEmptyDir(path: String) = Unit
        override fun renameTo(from: String, to: String) = Unit
        override fun mkdir(path: String) = Unit
        override fun test() = ""
    }

    @Test fun `un serveur ne choisit pas ou s'ecrivent les fichiers telecharges`() {
        for (name in listOf("../evade.txt", "../../evade.txt", "a/../../evade.txt", "..", "/evade.txt", "a\u0000b")) {
            val dest = tmp.newFolder()
            val r = runCatching { runBlocking { LyingFs(listOf(name)).download("dossier", true, dest) { _, _ -> } } }
            assertTrue("« $name » accepté", r.exceptionOrNull() is IOException)
            assertFalse("« $name » sorti du dossier", File(dest, "evade.txt").exists() || File(dest.parentFile, "evade.txt").exists())
        }
        val dest = tmp.newFolder()
        runBlocking { LyingFs(listOf("..photo.jpg", "été (1).txt")).download("dossier", true, dest) { _, _ -> } }
        assertEquals(setOf("..photo.jpg", "été (1).txt"), File(dest, "dossier").list()!!.toSet())
    }

    private fun <T> server(reply: (String) -> String, block: (Int) -> T): T {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/") { ex ->
            val body = reply(ex.requestURI.toString()).toByteArray()
            ex.sendResponseHeaders(if (ex.requestMethod == "PROPFIND") 207 else 200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        s.start()
        try { return block(s.address.port) } finally { s.stop(0) }
    }

    @Test fun `WebDAV - une reponse XML piegee ne lit aucun fichier du telephone`() {
        val secret = tmp.newFile("cle.txt").apply { writeText("CLE-PRIVEE-42") }
        val xxe = """<?xml version="1.0"?><!DOCTYPE d [<!ENTITY x SYSTEM "${secret.toURI()}">]>
            <d:multistatus xmlns:d="DAV:"><d:response><d:href>/&x;</d:href></d:response></d:multistatus>"""
        val lol = """<?xml version="1.0"?><!DOCTYPE d [<!ENTITY a "aaaaaaaaaa">${(1..9).joinToString("") { i -> "<!ENTITY ${"abcdefghij"[i]} \"${"&${"abcdefghij"[i - 1]};".repeat(10)}\">" }}]>
            <d:multistatus xmlns:d="DAV:"><d:response><d:href>/&j;</d:href></d:response></d:multistatus>"""
        for (xml in listOf(xxe, lol)) server({ xml }) { port ->
            val fs = WebDavFs(RemoteConn(type = ConnType.WEBDAV, label = "x", host = "127.0.0.1", port = port, secure = false))
            val names = runCatching { fs.list("").map { it.name } }.getOrDefault(emptyList())
            assertTrue("fichier local lu : $names", names.none { "CLE-PRIVEE" in it || it.length > 1000 })
        }
    }

    @Test fun `WebDAV et Filezz Link - noms encodes qui remontent d'un dossier`() {
        val dav = """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:"><d:response><d:href>/dossier/..%2f..%2fevade.txt</d:href>
            <d:propstat><d:prop><d:getcontentlength>4</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>"""
        server({ dav }) { port ->
            val dest = tmp.newFolder("dav", "dest")
            val fs = WebDavFs(RemoteConn(type = ConnType.WEBDAV, label = "x", host = "127.0.0.1", port = port, secure = false))
            runCatching { runBlocking { fs.download("dossier", true, dest) { _, _ -> } } }
            assertFalse(File(tmp.root, "dav/evade.txt").exists() || File(dest, "evade.txt").exists())
        }
        val link = """{"items":[{"name":"../../evade.txt","dir":false,"size":4}]}"""
        server({ link }) { port ->
            val dest = tmp.newFolder("link", "dest")
            val fs = FilezzLinkFs(RemoteConn(type = ConnType.FILEZZ, label = "x", host = "127.0.0.1", port = port, password = "j", secure = false))
            runCatching { runBlocking { fs.download("dossier", true, dest) { _, _ -> } } }
            assertFalse(File(tmp.root, "link/evade.txt").exists() || File(dest, "evade.txt").exists())
        }
    }

    @Test fun `archives piegees - rien ne s'ecrit hors du dossier d'extraction, tous formats`() {
        val names = listOf("../evade.txt", "../../evade.txt", "a/../../evade.txt", "..\\evade.txt")
        for ((n, name) in names.withIndex()) {
            val zip = File(tmp.root, "z$n.zip")
            ZipOutputStream(zip.outputStream()).use { it.putNextEntry(ZipEntry(name)); it.write(1); it.closeEntry() }
            val tar = File(tmp.root, "t$n.tar")
            TarArchiveOutputStream(tar.outputStream()).use { t ->
                t.putArchiveEntry(TarArchiveEntry(name, true).apply { size = 1 }); t.write(1); t.closeArchiveEntry()
            }
            val seven = File(tmp.root, "s$n.7z")
            SevenZOutputFile(seven).use { z ->
                z.putArchiveEntry(z.createArchiveEntry(zip, name)); z.write(byteArrayOf(1)); z.closeArchiveEntry()
            }
            for (a in listOf(zip, tar, seven)) {
                assertNotEquals(null, ArchiveFormat.of(a.name))
                val out = File(tmp.newFolder(), "sortie")
                try {
                    runBlocking { Archives.extract(a, out) }
                    fail("${a.name} : « $name » accepté")
                } catch (e: IOException) { /* refusé */ }
                assertFalse("${a.name} : « $name »", File(out.parentFile, "evade.txt").exists() || File(out.parentFile!!.parentFile, "evade.txt").exists())
            }
        }
    }

    @Test fun `archive TAR - un lien symbolique n'est pas suivi`() {
        val outside = tmp.newFolder("dehors")
        val tar = File(tmp.root, "lien.tar")
        TarArchiveOutputStream(tar.outputStream()).use { t ->
            t.putArchiveEntry(TarArchiveEntry("lien", TarArchiveEntry.LF_SYMLINK).apply { linkName = outside.path }); t.closeArchiveEntry()
            t.putArchiveEntry(TarArchiveEntry("lien/evade.txt").apply { size = 1 }); t.write(1); t.closeArchiveEntry()
        }
        runCatching { runBlocking { Archives.extract(tar, File(tmp.root, "sortie")) } }
        assertFalse(File(outside, "evade.txt").exists())
    }
}
