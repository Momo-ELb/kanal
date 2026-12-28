package be.elbejjati.filezz.app

import be.elbejjati.filezz.app.data.ConnType
import be.elbejjati.filezz.app.data.FilezzLinkFs
import be.elbejjati.filezz.app.data.LinkApi
import be.elbejjati.filezz.app.data.LinkPeer
import be.elbejjati.filezz.app.data.PairRefusedException
import be.elbejjati.filezz.app.data.RemoteConn
import be.elbejjati.filezz.app.server.FilezzHttp
import be.elbejjati.filezz.app.server.LinkClient
import be.elbejjati.filezz.app.server.LinkEvents
import be.elbejjati.filezz.app.server.LinkHost
import be.elbejjati.filezz.app.server.LinkIdentity
import be.elbejjati.filezz.app.server.LinkPairing
import be.elbejjati.filezz.app.server.LinkRegistry
import be.elbejjati.filezz.app.server.PairAsks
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
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom

/** Appairage par code : 6 chiffres, 5 minutes, 5 essais, jeton gardé sous forme d'empreinte. */
class LinkPairingTest {

    @get:Rule val tmp = TemporaryFolder()
    private var now = 1_000_000L
    private lateinit var reg: LinkRegistry
    private lateinit var pairing: LinkPairing

    @Before fun setUp() {
        reg = LinkRegistry(File(tmp.root, "link/clients.json"))
        pairing = LinkPairing(reg, clock = { now }, random = SecureRandom())
    }

    @Test fun `code a 6 chiffres, refuse tant que l'appairage n'est pas ouvert`() {
        assertEquals(LinkPairing.Result.NotPairing, pairing.pair("123456", "tel", "Pixel", "phone"))
        val s = pairing.start()
        assertTrue(s.code.matches(Regex("[0-9]{6}")))
        assertEquals(5, s.triesLeft)
        assertEquals(s, pairing.current())
    }

    @Test fun `bon code - jeton, empreinte seule sur le disque, code a usage unique`() {
        val code = pairing.start().code
        val r = pairing.pair(code, "tel-1", "Pixel de Momo", "phone") as LinkPairing.Result.Ok
        assertTrue(r.token.length >= 40)
        assertEquals("Pixel de Momo", r.client.name)
        assertEquals(r.client, reg.find(r.token))
        assertNull(reg.find("faux-jeton"))
        assertNull(reg.find(""))
        val onDisk = File(tmp.root, "link/clients.json").readText()
        assertFalse("le jeton ne doit pas être stocké en clair", onDisk.contains(r.token))
        assertTrue(onDisk.contains(LinkRegistry.hash(r.token)))
        // Le code ne resservira pas.
        assertNull(pairing.current())
        assertEquals(LinkPairing.Result.NotPairing, pairing.pair(code, "autre", "X", "phone"))
        // Relu après « redémarrage ».
        assertEquals("tel-1", LinkRegistry(File(tmp.root, "link/clients.json")).find(r.token)?.id)
    }

    @Test fun `cinq codes faux - nouveau code`() {
        val first = pairing.start().code
        val wrong = if (first == "000000") "111111" else "000000"
        for (left in 4 downTo 1) assertEquals(LinkPairing.Result.WrongCode(left), pairing.pair(wrong, "x", "x", "phone"))
        assertEquals(LinkPairing.Result.TooManyTries, pairing.pair(wrong, "x", "x", "phone"))
        val next = pairing.current()!!
        assertEquals(5, next.triesLeft)
        // L'ancien code (même s'il était bon) n'est plus accepté sauf coïncidence du tirage.
        if (next.code != first) assertTrue(pairing.pair(first, "x", "x", "phone") is LinkPairing.Result.WrongCode)
        assertTrue(reg.all().isEmpty())
    }

    @Test fun `code expire au bout de 5 minutes`() {
        val s = pairing.start()
        now += 5 * 60_000L
        val renewed = pairing.current()!!
        assertTrue(renewed.expiresAt > s.expiresAt)
        if (renewed.code != s.code) assertTrue(pairing.pair(s.code, "x", "x", "phone") is LinkPairing.Result.WrongCode)
    }

    @Test fun `appairer de nouveau remplace l'ancien jeton, retirer coupe l'acces`() {
        val a = pairing.pair(pairing.start().code, "tel-1", "Pixel", "phone") as LinkPairing.Result.Ok
        val b = pairing.pair(pairing.start().code, "tel-1", "Pixel", "phone") as LinkPairing.Result.Ok
        assertNotEquals(a.token, b.token)
        assertEquals(1, reg.all().size)
        assertNull(reg.find(a.token))
        reg.remove("tel-1")
        assertNull(reg.find(b.token))
    }
}

/** Demandes d'appairage venues du Wi-Fi : elles affichent le code, sans pouvoir harceler l'écran ni rouvrir les essais. */
class PairAsksTest {

    @get:Rule val tmp = TemporaryFolder()
    private var now = 1_000_000L
    private lateinit var pairing: LinkPairing
    private lateinit var asks: PairAsks

    @Before fun setUp() {
        pairing = LinkPairing(LinkRegistry(File(tmp.root, "c.json")), clock = { now })
        asks = PairAsks(pairing) { now }
    }

    private fun ask(visible: Boolean = true) = asks.ask("tel-1", "Pixel de Momo", "phone", visible)

    @Test fun `demande - le code s'affiche avec le nom de l'appareil`() {
        assertTrue(ask())
        assertEquals("Pixel de Momo", asks.current.value?.name)
        assertTrue(pairing.pair(pairing.session.value!!.code, "tel-1", "Pixel", "phone") is LinkPairing.Result.Ok)
        asks.close(paired = true)
        assertNull(asks.current.value)
        assertTrue("un appareil appairé n'impose pas de pause au suivant", ask())
    }

    @Test fun `Filezz en arriere-plan ou appareil sans identifiant - rien ne s'ouvre`() {
        assertFalse(ask(visible = false))
        assertFalse(asks.ask(" ", "Inconnu", "phone", visible = true))
        assertNull(asks.current.value)
        assertNull(pairing.session.value)
    }

    @Test fun `code deja a l'ecran - il ne change pas et les essais restent comptes`() {
        val open = pairing.start()
        val wrong = if (open.code == "000000") "111111" else "000000"
        pairing.pair(wrong, "x", "x", "phone")
        val before = pairing.session.value
        assertTrue(ask())
        assertEquals(before, pairing.session.value)
        assertNull("pas de deuxième fenêtre", asks.current.value)
    }

    @Test fun `refus - pause, puis plus rien apres trois demandes sans suite, sauf ecran ouvert a la main`() {
        repeat(PairAsks.MAX_IGNORED) {
            assertTrue("demande ${it + 1}", ask())
            asks.close(paired = false)
            assertNull(pairing.session.value)
            assertFalse("pendant la pause", ask())
            now += PairAsks.PAUSE_MS
        }
        now += 3_600_000
        assertFalse(ask())
        asks.reset()
        assertTrue(ask())
    }
}

/** Routes « /link/… » de la page web : présentation, appairage par HTTP, jeton, télécommande, fin d'envoi. */
class FilezzLinkHttpTest {

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var root: File
    private lateinit var http: FilezzHttp
    private lateinit var reg: LinkRegistry
    private lateinit var pairing: LinkPairing
    private val keys = ArrayList<String>()
    private val received = ArrayList<String>()
    private val paired = ArrayList<String>()
    private val asked = ArrayList<String>()
    private val me = LinkIdentity("tel-1", "Pixel de Momo", LinkIdentity.PHONE)

    @Before fun setUp() {
        root = tmp.newFolder("tv")
        File(root, "Movies").mkdir()
        File(root, "Movies/film.mkv").writeText("film")
        reg = LinkRegistry(File(tmp.root, "clients.json"))
        pairing = LinkPairing(reg)
        val events = object : LinkEvents {
            override fun onKey(key: String, from: LinkClient) { keys += "$key:${from.name}" }
            override fun onReceived(count: Int, folder: String, from: LinkClient) { received += "$count:$folder:${from.name}" }
            override fun onPaired(client: LinkClient) { paired += client.name }
            override fun onAsk(id: String, name: String, kind: String): Boolean { asked += "$id:$name:$kind"; pairing.start(); return true }
        }
        http = FilezzHttp(root, 0, key = "WEBKEY", link = LinkHost({ LinkIdentity("tv-1", "TV du salon", LinkIdentity.TV) }, reg, pairing, events))
        http.start()
    }

    @After fun tearDown() = http.stop()

    private val peer get() = LinkPeer("tv-1", "TV du salon", "tv", "127.0.0.1", http.localPort)

    private fun post(path: String, token: String? = null): Int {
        val c = URL("http://127.0.0.1:${http.localPort}$path").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        token?.let { c.setRequestProperty("Authorization", "Bearer $it") }
        c.doOutput = true
        c.setFixedLengthStreamingMode(0)
        c.outputStream.close()
        return c.responseCode
    }

    @Test fun `presentation sans cle`() {
        val info = LinkApi.info("127.0.0.1", http.localPort)
        assertEquals("tv-1", info.id)
        assertEquals("TV du salon", info.name)
        assertEquals("tv", info.kind)
        assertFalse(info.pairing)
        pairing.start()
        assertTrue(LinkApi.info("127.0.0.1", http.localPort).pairing)
    }

    @Test fun `appairage par HTTP - code faux puis bon code`() {
        try { LinkApi.pair(peer, "000000", me); fail() } catch (e: PairRefusedException) { assertTrue(e.message!!.contains("pas ouvert")) }
        val code = pairing.start().code
        val wrong = if (code == "999999") "888888" else "999999"
        try { LinkApi.pair(peer, wrong, me); fail() } catch (e: PairRefusedException) {
            assertEquals(4, e.triesLeft)
            assertEquals("Code faux · encore 4 essais", e.message)
        }
        val conn = LinkApi.pair(peer, code, me)
        assertEquals(listOf("Pixel de Momo"), paired)
        assertEquals("TV du salon", conn.label)
        assertEquals(reg.all().single(), reg.find(conn.password))
        assertEquals("tel-1", reg.all().single().id)
    }

    @Test fun `demander le code - il s'affiche sur l'hote et n'est jamais dans la reponse`() {
        assertTrue(LinkApi.ask(peer, me))
        assertEquals(listOf("tel-1:Pixel de Momo:phone"), asked)
        val c = URL("http://127.0.0.1:${http.localPort}/link/ask").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.outputStream.use { it.write("""{"id":"x","name":"x","kind":"phone"}""".toByteArray()) }
        val answer = c.inputStream.reader().readText()
        assertEquals("""{"shown":true}""", answer)
        assertFalse(answer.contains(pairing.session.value!!.code))
        // Un Filezz plus ancien ne connaît pas la demande : 403, et l'appairage à la main reste possible.
        val old = FilezzHttp(root, 0, key = "WEBKEY")
        old.start()
        try { assertFalse(LinkApi.ask(peer.copy(port = old.localPort), me)) } finally { old.stop() }
    }

    @Test fun `page web desactivee - l'appairage marche, la page et sa cle non`() {
        val only = FilezzHttp(root, 0, key = "WEBKEY", web = false, link = LinkHost({ LinkIdentity("tv-1", "TV", LinkIdentity.TV) }, reg, pairing))
        only.start()
        try {
            val conn = LinkApi.pair(peer.copy(port = only.localPort), pairing.start().code, me)
            assertEquals(listOf("Movies"), FilezzLinkFs(conn).list("").map { it.name })
            for (path in listOf("/?k=WEBKEY", "/api/list?path=&k=WEBKEY")) {
                assertEquals(path, 403, (URL("http://127.0.0.1:${only.localPort}$path").openConnection() as HttpURLConnection).responseCode)
            }
        } finally {
            only.stop()
        }
    }

    @Test fun `jeton - fichiers oui, sans jeton non, telecommande et fin d'envoi`() {
        val conn = LinkApi.pair(peer, pairing.start().code, me)
        val fs = FilezzLinkFs(conn)
        assertEquals(listOf("Movies"), fs.list("").map { it.name })
        assertEquals(4L, fs.stat("Movies/film.mkv")!!.size)

        // Sans jeton (ni clé) : refusé ; avec un faux jeton aussi.
        assertEquals(403, post("/api/delete?path=Movies"))
        assertEquals(403, post("/api/delete?path=Movies", token = "faux"))
        assertEquals(403, post("/link/key?k=up"))
        assertTrue(File(root, "Movies/film.mkv").exists())

        fs.key("down"); fs.key("ok")
        assertEquals(listOf("down:Pixel de Momo", "ok:Pixel de Momo"), keys)
        assertEquals(400, post("/link/key?k=rm", token = conn.password))

        fs.received(3, "Download/Filezz")
        assertEquals(listOf("3:Download/Filezz:Pixel de Momo"), received)

        // La clé de la page web n'ouvre pas la télécommande.
        assertEquals(403, post("/link/key?k=up&k=WEBKEY"))
    }

    @Test fun `operations a distance - garde-fous`() {
        val conn = LinkApi.pair(peer, pairing.start().code, me)
        val t = conn.password
        assertEquals(403, post("/api/delete?path=", token = t))           // le dossier partagé lui-même
        assertEquals(403, post("/api/delete?path=../x", token = t))        // sortir du dossier
        assertEquals(404, post("/api/delete?path=absent", token = t))
        assertEquals(400, post("/api/copy?path=Movies&to=Movies", token = t)) // dossier dans lui-même
        File(root, "Movies/sous").mkdir()
        assertEquals(400, post("/api/move?path=Movies&to=Movies/sous", token = t))
        assertEquals(409, post("/api/rename?path=Movies/film.mkv&name=sous", token = t))
        assertEquals(200, post("/api/rename?path=Movies/film.mkv&name=film-été.mkv", token = t))
        assertTrue(File(root, "Movies/film-été.mkv").exists())
        // Un appareil retiré perd l'accès.
        reg.remove("tel-1")
        assertEquals(403, post("/api/delete?path=Movies", token = t))
        assertTrue(File(root, "Movies").exists())
    }

    @Test fun `connexion enregistree en JSON avec son genre`() {
        val c = RemoteConn(type = ConnType.FILEZZ, label = "TV", host = "192.168.1.50", port = 8080, user = "tv-1", password = "jeton", kind = "tv")
        val back = RemoteConn.listFromJson(RemoteConn.listToJson(listOf(c))).single()
        assertEquals(c, back)
        assertEquals("192.168.1.50" to 8080, LinkApi.parseAddress("192.168.1.50"))
        assertEquals("192.168.1.50" to 9000, LinkApi.parseAddress("http://192.168.1.50:9000/"))
    }

    @Test fun `adresse et port saisis au clavier numerique`() {
        assertEquals("192.168.1.50", LinkApi.typedAddress(" 192,168,1.50 ")) // virgule à la place du point selon la langue
        assertEquals("192.168.1.50" to 8080, LinkApi.parseAddress(LinkApi.joinPort("192.168.1.50", "")))
        assertEquals("192.168.1.50" to 9000, LinkApi.parseAddress(LinkApi.joinPort("192.168.1.50", "9000")))
        // Adresse collée avec son port : c'est lui qui compte, même si le champ Port est rempli.
        assertEquals("192.168.1.50" to 9000, LinkApi.parseAddress(LinkApi.joinPort("http://192.168.1.50:9000/?k=7Q4M2X", "8081")))
    }
}
