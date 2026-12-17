package be.elbejjati.filezz.app

import be.elbejjati.filezz.app.data.AuthRefusedException
import be.elbejjati.filezz.app.data.ConnType
import be.elbejjati.filezz.app.data.FtpFs
import be.elbejjati.filezz.app.data.HostKeyChangedException
import be.elbejjati.filezz.app.data.RemoteConn
import be.elbejjati.filezz.app.data.RemoteFs
import be.elbejjati.filezz.app.data.Remotes
import be.elbejjati.filezz.app.data.ServerConfig
import be.elbejjati.filezz.app.data.SftpFs
import be.elbejjati.filezz.app.data.WebDavFs
import be.elbejjati.filezz.app.server.FilezzFtp
import be.elbejjati.filezz.app.server.FilezzHttp
import be.elbejjati.filezz.app.server.FilezzSftp
import be.elbejjati.filezz.app.server.ServerState
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.net.URLEncoder
import java.util.zip.ZipInputStream
import kotlin.random.Random

/**
 * Clients FTP, SFTP et WebDAV de Filezz (RemoteFs) contre de vrais serveurs :
 * les serveurs FTP et SFTP de Filezz eux-mêmes, et un serveur WebDAV en CI (rclone, variable KANAL_DAV_URL).
 */
class RemoteFsTest {

    @get:Rule val tmp = TemporaryFolder()

    private lateinit var root: File
    private var ftp: FilezzFtp? = null
    private var sftp: FilezzSftp? = null
    private val opened = ArrayList<RemoteFs>()

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private fun config(anonymous: Boolean = false) = ServerConfig(
        ftpEnabled = true, sftpEnabled = true, ftpPort = freePort(), sftpPort = freePort(),
        user = "filezz", password = "Toit-2026-ok", anonymous = anonymous, root = root.absolutePath,
    )

    @Before fun setUp() {
        root = tmp.newFolder("serveur")
        File(root, "Documents").mkdir()
        File(root, "Documents/devis.txt").writeText("Devis toiture")
        ServerState.reset()
    }

    @After fun tearDown() {
        opened.forEach { runCatching { it.close() } }
        ftp?.stop()
        sftp?.stop()
    }

    private fun <T : RemoteFs> keep(fs: T): T = fs.also { opened += it }

    /** Le même parcours pour chaque protocole : lister, envoyer, recevoir, renommer, copier, déplacer, supprimer. */
    private fun exercise(fs: RemoteFs, disk: File?) = runBlocking {
        val listing = fs.list("")
        assertTrue(listing.any { it.name == "Documents" && it.isDir })
        assertEquals("Devis toiture".length.toLong(), fs.stat("Documents/devis.txt")!!.size)
        assertNull(fs.stat("Documents/absent.txt"))
        assertTrue(fs.test().endsWith("éléments") || fs.test().endsWith("élément"))

        val big = Random(4).nextBytes(400_000)
        val local = tmp.newFolder("Chantier été")
        File(local, "photo toiture.jpg").writeBytes(big)
        File(local, "Facture n°12.txt").writeText("Montant : 1 250,00 €")
        File(local, "Plans").mkdirs()
        File(local, "Plans/étage.txt").writeText("R+1")

        var sent = 0L
        fs.upload(local, "") { n, _ -> sent += n }
        assertEquals(big.size + "Montant : 1 250,00 €".toByteArray().size + 3L, sent)
        val names = fs.list("Chantier été").associateBy { it.name }
        assertEquals(setOf("photo toiture.jpg", "Facture n°12.txt", "Plans"), names.keys)
        assertEquals(big.size.toLong(), names.getValue("photo toiture.jpg").size)
        assertTrue(fs.isDir("Chantier été/Plans"))
        assertEquals(sent, fs.size("Chantier été"))
        if (disk != null) assertArrayEquals(big, File(disk, "Chantier été/photo toiture.jpg").readBytes())

        // Pas d'écrasement
        fs.upload(File(local, "Facture n°12.txt"), "Chantier été") { _, _ -> }
        assertTrue(fs.exists("Chantier été/Facture n°12 (2).txt"))

        val dest = tmp.newFolder("reçu-${fs.javaClass.simpleName}")
        val back = fs.download("Chantier été", true, dest) { _, _ -> }
        assertArrayEquals(big, File(back, "photo toiture.jpg").readBytes())
        assertEquals("R+1", File(back, "Plans/étage.txt").readText())

        fs.rename("Chantier été/Facture n°12 (2).txt", "facture-copie.txt", false)
        assertFalse(fs.exists("Chantier été/Facture n°12 (2).txt"))
        assertTrue(fs.exists("Chantier été/facture-copie.txt"))

        fs.copyWithin("Documents/devis.txt", "Chantier été/Plans", false)
        assertTrue(fs.exists("Chantier été/Plans/devis.txt"))
        assertTrue(fs.exists("Documents/devis.txt"))

        fs.moveWithin("Chantier été/facture-copie.txt", "Documents", false)
        assertTrue(fs.exists("Documents/facture-copie.txt"))
        assertFalse(fs.exists("Chantier été/facture-copie.txt"))

        fs.mkdir("Documents/Nouveau")
        assertTrue(fs.isDir("Documents/Nouveau"))
        fs.delete("Chantier été", true)
        assertFalse(fs.exists("Chantier été"))
        if (disk != null) assertFalse(File(disk, "Chantier été").exists())
    }

    @Test fun `Filezz Link - parcours complet contre un autre Filezz appaire`() {
        val reg = be.elbejjati.filezz.app.server.LinkRegistry(File(tmp.root, "clients.json"))
        val pairing = be.elbejjati.filezz.app.server.LinkPairing(reg)
        val host = be.elbejjati.filezz.app.server.LinkHost({ be.elbejjati.filezz.app.server.LinkIdentity("tv-1", "TV du salon", "tv") }, reg, pairing)
        val http = FilezzHttp(root, 0, key = "WEBKEY", link = host).also { it.start() }
        try {
            val code = pairing.start().code
            val conn = be.elbejjati.filezz.app.data.LinkApi.pair(
                be.elbejjati.filezz.app.data.LinkPeer("tv-1", "TV du salon", "tv", "127.0.0.1", http.localPort), code,
                be.elbejjati.filezz.app.server.LinkIdentity("tel-1", "Pixel", "phone"),
            )
            assertEquals(ConnType.FILEZZ, conn.type)
            assertEquals("tv-1", conn.user)
            assertEquals("tv", conn.kind)
            exercise(keep(Remotes.create(conn)), root)
            // Dossier d'arrivée des envois créé au besoin.
            val fs = Remotes.create(conn) as be.elbejjati.filezz.app.data.FilezzLinkFs
            assertEquals("Download/Filezz", fs.inbox())
            assertTrue(File(root, "Download/Filezz").isDirectory)
            val sentName = fs.send("Download/Filezz", "photo.jpg", 3, 0, "abc".byteInputStream()) {}
            assertEquals("photo.jpg", sentName)
            assertEquals("photo (2).jpg", fs.send("Download/Filezz", "photo.jpg", 3, 0, "xyz".byteInputStream()) {})
            // Jeton retiré par la TV : refus explicite.
            reg.remove("tel-1")
            try { fs.list(""); fail("le jeton retiré doit être refusé") } catch (e: AuthRefusedException) {
                assertTrue(e.message!!.contains("appaire"))
            }
        } finally {
            http.stop()
        }
    }

    @Test fun `FTP - parcours complet contre le serveur Filezz`() {
        val cfg = config()
        ftp = FilezzFtp(cfg).also { it.start() }
        exercise(keep(FtpFs(RemoteConn(type = ConnType.FTP, label = "Filezz", host = "127.0.0.1", port = cfg.ftpPort, user = "filezz", password = cfg.password))), root)
    }

    @Test fun `FTP - mauvais mot de passe et anonyme en lecture seule`() {
        val cfg = config(anonymous = true)
        ftp = FilezzFtp(cfg).also { it.start() }
        val bad = keep(FtpFs(RemoteConn(type = ConnType.FTP, label = "x", host = "127.0.0.1", port = cfg.ftpPort, user = "filezz", password = "faux")))
        try { bad.list(""); fail() } catch (e: AuthRefusedException) { assertEquals("Utilisateur ou mot de passe refusé", Remotes.describe(e)) }

        val anon = keep(FtpFs(RemoteConn(type = ConnType.FTP, label = "anon", host = "127.0.0.1", port = cfg.ftpPort)))
        assertTrue(anon.list("").any { it.name == "Documents" })
        val f = tmp.newFile("essai.txt").apply { writeText("x") }
        try { runBlocking { anon.upload(f, "") { _, _ -> } }; fail("anonyme en lecture seule") } catch (_: Exception) {}
        assertFalse(File(root, "essai.txt").exists())
    }

    @Test fun `SFTP - parcours complet et cle d'hote verifiee`() {
        val cfg = config()
        sftp = FilezzSftp(cfg, File(tmp.root, "host.pem").toPath()).also { it.start() }
        val conn = RemoteConn(type = ConnType.SFTP, label = "Filezz", host = "127.0.0.1", port = cfg.sftpPort, user = "filezz", password = cfg.password)
        val first = keep(SftpFs(conn))
        exercise(first, root)
        val fp = first.seenHostKey!!
        assertTrue(fp, fp.startsWith("SHA256:"))

        // Clé connue : accepté. Clé différente : refusé (un autre serveur se fait passer pour lui).
        assertTrue(keep(SftpFs(conn.copy(hostKey = fp))).list("").isNotEmpty())
        try {
            keep(SftpFs(conn.copy(hostKey = "SHA256:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"))).list("")
            fail("clé d'hôte différente acceptée")
        } catch (e: Exception) {
            assertTrue(e.toString(), generateSequence(e as Throwable) { it.cause }.any { it is HostKeyChangedException })
            assertEquals("La clé du serveur a changé : connexion refusée par sécurité", Remotes.describe(e))
        }
        try { keep(SftpFs(conn.copy(password = "faux"))).list(""); fail() } catch (e: Exception) {
            assertEquals("Utilisateur ou mot de passe refusé", Remotes.describe(e))
        }
    }

    @Test fun `serveur injoignable`() {
        val c = RemoteConn(type = ConnType.FTP, label = "off", host = "127.0.0.1", port = freePort())
        try { keep(FtpFs(c)).list(""); fail() } catch (e: Exception) { assertEquals("Serveur injoignable", Remotes.describe(e)) }
    }

    @Test fun `WebDAV - parcours complet contre un vrai serveur`() {
        val url = System.getenv("KANAL_DAV_URL")?.takeIf { it.isNotBlank() }
        assumeTrue("KANAL_DAV_URL non défini : pas de serveur WebDAV", url != null)
        val dir = "filezz-test-${System.nanoTime()}"
        val conn = RemoteConn(type = ConnType.WEBDAV, label = "DAV", host = url!!, user = "filezz", password = "filezz-dav", path = "")
        val top = keep(WebDavFs(conn))
        top.mkdir(dir)
        try {
            val fs = keep(WebDavFs(conn.copy(path = dir)))
            fs.mkdir("Documents")
            runBlocking { fs.upload(File(root, "Documents/devis.txt"), "Documents") { _, _ -> } }
            exercise(fs, null)
            val bad = keep(WebDavFs(conn.copy(password = "faux")))
            try { bad.list(""); fail() } catch (e: Exception) { assertEquals("Utilisateur ou mot de passe refusé", Remotes.describe(e)) }
        } finally {
            runCatching { top.delete(dir, true) }
        }
    }

    @Test fun `connexions enregistrees en JSON`() {
        val list = listOf(
            RemoteConn(type = ConnType.SFTP, label = "VPS", host = "vps.exemple.be", user = "momo", password = "p", path = "/home/momo", hostKey = "SHA256:xyz"),
            RemoteConn(type = ConnType.WEBDAV, label = "Nextcloud", host = "cloud.exemple.be", path = "/remote.php/dav/files/momo"),
        )
        val back = RemoteConn.listFromJson(RemoteConn.listToJson(list))
        assertEquals(list, back)
        assertTrue(back[1].secure)
        assertEquals("https://cloud.exemple.be/remote.php/dav/files/momo", WebDavFs.baseUrl(back[1]).toString())
        assertEquals("http://nas.local:5005/dav/", WebDavFs.baseUrl(RemoteConn(type = ConnType.WEBDAV, label = "n", host = "http://nas.local:5005/dav/")).toString())
    }
}

/** Serveur HTTP de la page web : accès par clé, liste, envoi, téléchargement avec Range, ZIP, sécurité des chemins. */
class FilezzHttpTest {

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var root: File
    private lateinit var http: FilezzHttp
    private val events = ArrayList<String>()
    private val base get() = "http://127.0.0.1:${http.localPort}"

    @Before fun setUp() {
        root = tmp.newFolder("partage")
        File(root, "Documents").mkdir()
        File(root, "Documents/devis.txt").writeText("0123456789ABCDEF")
        File(root, ".cache").mkdir()
        http = FilezzHttp(root, 0, key = "TESTKEY", deviceName = "Pixel test", listener = object : FilezzHttp.Listener {
            override fun onTransfer(name: String, incoming: Boolean, size: Long, address: String) { events += "${if (incoming) "+" else "-"}$name" }
        })
        http.start()
    }

    @After fun tearDown() = http.stop()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun req(path: String, method: String = "GET", body: ByteArray? = null, headers: Map<String, String> = emptyMap()): HttpURLConnection {
        val c = URL(base + path).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.instanceFollowRedirects = false
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (body != null) {
            c.doOutput = true
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
        }
        return c
    }

    private fun text(c: HttpURLConnection) = (if (c.responseCode < 400) c.inputStream else c.errorStream).use { it.readBytes().toString(Charsets.UTF_8) }

    @Test fun `sans cle, rien n'est accessible`() {
        val page = req("/")
        assertEquals(403, page.responseCode)
        assertTrue(text(page).contains("Clé d’accès manquante"))
        assertEquals(403, req("/api/list?path=").responseCode)
        assertEquals(403, req("/api/list?path=&k=FAUSSE").responseCode)
        assertEquals(403, req("/api/file?path=Documents/devis.txt").responseCode)
    }

    @Test fun `page, cookie et liste`() {
        val page = req("/?k=TESTKEY")
        assertEquals(200, page.responseCode)
        assertTrue(page.getHeaderField("Set-Cookie").startsWith("filezz_k=TESTKEY"))
        assertTrue(text(page).contains("Dépose tes fichiers ici"))

        val list = req("/api/list?path=", headers = mapOf("Cookie" to "filezz_k=TESTKEY"))
        assertEquals(200, list.responseCode)
        val j = JSONObject(text(list))
        assertEquals("Pixel test", j.getString("device"))
        val items = j.getJSONArray("items")
        assertEquals(1, items.length()) // .cache est caché
        assertEquals("Documents", items.getJSONObject(0).getString("name"))
        assertTrue(items.getJSONObject(0).getBoolean("dir"))
    }

    @Test fun `envoi d'un fichier aux accents, sans ecraser`() {
        val data = Random(8).nextBytes(300_000)
        val name = "Devis été n°3.pdf"
        val up = req("/api/upload?path=Documents&name=${enc(name)}&k=TESTKEY&modified=1700000000000", "PUT", data)
        assertEquals(200, up.responseCode)
        assertEquals(name, JSONObject(text(up)).getString("name"))
        assertArrayEquals(data, File(root, "Documents/$name").readBytes())
        assertEquals(1_700_000_000_000L, File(root, "Documents/$name").lastModified())
        val again = req("/api/upload?path=Documents&name=${enc(name)}&k=TESTKEY", "PUT", "v2".toByteArray())
        assertEquals("Devis été n°3 (2).pdf", JSONObject(text(again)).getString("name"))
        assertTrue(File(root, "Documents").list()!!.none { it.endsWith(".filezz-part") })
        assertTrue("+$name" in events)
    }

    @Test fun `telechargement entier et par plage`() {
        val full = req("/api/file?path=${enc("Documents/devis.txt")}&k=TESTKEY&dl=1")
        assertEquals(200, full.responseCode)
        assertTrue(full.getHeaderField("Content-Disposition").startsWith("attachment"))
        assertEquals("0123456789ABCDEF", text(full))
        val part = req("/api/file?path=${enc("Documents/devis.txt")}&k=TESTKEY", headers = mapOf("Range" to "bytes=5-9"))
        assertEquals(206, part.responseCode)
        assertEquals("bytes 5-9/16", part.getHeaderField("Content-Range"))
        assertEquals("56789", text(part))
        val tail = req("/api/file?path=${enc("Documents/devis.txt")}&k=TESTKEY", headers = mapOf("Range" to "bytes=-3"))
        assertEquals("DEF", text(tail))
    }

    @Test fun `dossier en zip et nouveau dossier`() {
        File(root, "Documents/Sous").mkdir()
        File(root, "Documents/Sous/plan.txt").writeText("R+1")
        val z = req("/api/zip?path=Documents&k=TESTKEY")
        assertEquals(200, z.responseCode)
        val names = ZipInputStream(z.inputStream).use { zin -> generateSequence { zin.nextEntry }.map { it.name }.toSet() }
        assertEquals(setOf("devis.txt", "Sous/plan.txt"), names)

        assertEquals(200, req("/api/mkdir?path=Documents&name=${enc("Chantier été")}&k=TESTKEY", "POST", ByteArray(0)).responseCode)
        assertTrue(File(root, "Documents/Chantier été").isDirectory)
        assertEquals(409, req("/api/mkdir?path=Documents&name=${enc("Chantier été")}&k=TESTKEY", "POST", ByteArray(0)).responseCode)
    }

    @Test fun `impossible de sortir du dossier partage`() {
        File(tmp.root, "secret.txt").writeText("non")
        assertEquals(403, req("/api/list?path=..&k=TESTKEY").responseCode)
        assertEquals(403, req("/api/file?path=${enc("../secret.txt")}&k=TESTKEY").responseCode)
        assertEquals(403, req("/api/file?path=${enc("Documents/../../secret.txt")}&k=TESTKEY").responseCode)
        // Un nom avec un chemin est ramené à son dernier élément, dans le dossier visé
        val up = req("/api/upload?path=Documents&name=${enc("../../evade.txt")}&k=TESTKEY", "PUT", "x".toByteArray())
        assertEquals(200, up.responseCode)
        assertFalse(File(tmp.root, "evade.txt").exists())
        assertTrue(File(root, "Documents/evade.txt").exists())
        assertEquals(404, req("/api/nimporte?k=TESTKEY").responseCode)
    }
}
