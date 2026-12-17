package be.elbejjati.filezz.app

import be.elbejjati.filezz.app.quickshare.QsCrypto
import be.elbejjati.filezz.app.quickshare.QsProtocol
import be.elbejjati.filezz.app.quickshare.QuickShareReceiver
import be.elbejjati.filezz.app.quickshare.QuickShareTestSender
import be.elbejjati.filezz.app.quickshare.proto.sharing.Protocol
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** Constantes et briques cryptographiques de Quick Share, vérifiées contre des valeurs connues. */
class QsCryptoTest {

    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun `HKDF-SHA256 - vecteur 1 de la RFC 5869`() {
        val okm = QsCrypto.hkdf(
            ikm = hex("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b"),
            salt = hex("000102030405060708090a0b0c"),
            info = hex("f0f1f2f3f4f5f6f7f8f9"),
            length = 42,
        )
        assertArrayEquals(hex("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"), okm)
    }

    @Test fun `sels du protocole`() {
        assertArrayEquals(hex("82aa55a0d397f88346ca1cee8d3909b95f13fa7deb1d4ab38376b8256da85510"), QsCrypto.D2D_SALT)
        assertArrayEquals(hex("bf9d2a53c63616d75db0a7165b91c1ef73e537f2427405fa23610a4be657642e"), QsCrypto.SECURE_MESSAGE_SALT)
    }

    @Test fun `code a 4 chiffres`() {
        assertEquals("5095", QsCrypto.pin(ByteArray(32) { it.toByte() }))
        assertEquals("0298", QsCrypto.pin(ByteArray(32) { (0x80 + it).toByte() }))
        assertEquals("6509", QsCrypto.pin(ByteArray(32) { 0xFF.toByte() }))
    }

    @Test fun `annonce mDNS - nom du service et infos de l'appareil`() {
        val name = QsProtocol.serviceName("aB3x")
        val raw = Base64.getUrlDecoder().decode(name)
        assertEquals(10, raw.size)
        assertEquals(0x23.toByte(), raw[0])
        assertEquals("aB3x", String(raw, 1, 4))
        assertArrayEquals(byteArrayOf(0xFC.toByte(), 0x9F.toByte(), 0x5E, 0, 0), raw.copyOfRange(5, 10))
        assertFalse("pas de remplissage « = »", name.contains('='))
        assertEquals("aB3x", QsProtocol.endpointIdOf(name))
        assertNull(QsProtocol.endpointIdOf("autre-service"))

        val info = QsProtocol.endpointInfo("TV du salon é", QsProtocol.TYPE_LAPTOP)
        assertEquals(QsProtocol.TYPE_LAPTOP shl 1, info[0].toInt())
        val back = QsProtocol.parseEndpointInfo(info)
        assertEquals("TV du salon é", back.name)
        assertEquals(QsProtocol.TYPE_LAPTOP, back.deviceType)
    }
}

/** Le récepteur Quick Share de Filezz contre un expéditeur qui suit le protocole d'Android. */
class QuickShareReceiverTest {

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var dest: File
    private lateinit var receiver: QuickShareReceiver
    private val requests = CopyOnWriteArrayList<QuickShareReceiver.Request>()
    private val finished = CopyOnWriteArrayList<Pair<List<File>, String?>>()
    private val ended = CopyOnWriteArrayList<String>()
    private var lastProgress = 0L
    private var decide: (QuickShareReceiver.Request) -> Unit = { it.accept() }
    private var done = CountDownLatch(1)

    @Before fun setUp() {
        dest = File(tmp.root, "Download/Quick Share")
        receiver = QuickShareReceiver({ dest }, object : QuickShareReceiver.Listener {
            override fun onRequest(request: QuickShareReceiver.Request) { requests += request; decide(request) }
            override fun onProgress(id: String, done: Long, total: Long, current: String) { lastProgress = done }
            override fun onFinished(id: String, sender: String, files: List<File>, text: String?, isUrl: Boolean) {
                finished += files to text
                done.countDown()
            }
            override fun onEnded(id: String, sender: String?, reason: String) { ended += reason; done.countDown() }
        })
        receiver.start()
    }

    @After fun tearDown() = receiver.stop()

    private fun sender(name: String = "Pixel de Sara") = QuickShareTestSender("127.0.0.1", receiver.port, name)

    private fun waitDone() = assertTrue("le récepteur doit terminer", done.await(15, TimeUnit.SECONDS))

    @Test fun `accepter - fichiers identiques, code identique, keep-alive, deconnexion`() {
        val photo = Random(3).nextBytes(1_300_000)
        val s = sender()
        s.connect()
        val r = s.sendFiles(
            listOf(
                QuickShareTestSender.Item("Photo été n°1.jpg", photo, "image/jpeg"),
                QuickShareTestSender.Item("devis.pdf", "PDF".toByteArray(), "application/pdf"),
                QuickShareTestSender.Item("vide.txt", ByteArray(0), "text/plain"),
            ),
        )
        waitDone()
        assertEquals(Protocol.ConnectionResponseFrame.Status.ACCEPT, r.status)
        assertTrue("keep-alive renvoyé", r.keepAliveAcked)
        assertTrue("le récepteur se déconnecte à la fin", r.disconnected)
        val req = requests.single()
        assertEquals("Pixel de Sara", req.sender)
        assertEquals(QsProtocol.TYPE_PHONE, req.senderType)
        assertEquals(r.pin, req.pin)
        assertTrue(req.pin.matches(Regex("[0-9]{4}")))
        assertEquals(listOf("Photo été n°1.jpg", "devis.pdf", "vide.txt"), req.files.map { it.name })
        assertEquals(photo.size + 3L, req.totalSize)
        assertArrayEquals(photo, File(dest, "Photo été n°1.jpg").readBytes())
        assertEquals("PDF", File(dest, "devis.pdf").readText())
        assertEquals(0L, File(dest, "vide.txt").length())
        assertTrue(File(dest, "vide.txt").exists())
        assertEquals(3, finished.single().first.size)
        assertEquals(photo.size + 3L, lastProgress)
        assertTrue("aucun fichier partiel", dest.listFiles()!!.none { it.name.endsWith(".filezz-part") })
        assertTrue(ended.isEmpty())
    }

    @Test fun `noms deja pris et noms dangereux`() {
        dest.mkdirs()
        File(dest, "devis.pdf").writeText("ancien")
        val s = sender()
        s.connect()
        s.sendFiles(
            listOf(
                QuickShareTestSender.Item("devis.pdf", "A".toByteArray()),
                QuickShareTestSender.Item("devis.pdf", "B".toByteArray()),
                QuickShareTestSender.Item("../../evil.sh", "x".toByteArray()),
            ),
        )
        waitDone()
        assertEquals("ancien", File(dest, "devis.pdf").readText())
        assertEquals("A", File(dest, "devis (2).pdf").readText())
        assertEquals("B", File(dest, "devis (3).pdf").readText())
        assertEquals("x", File(dest, "evil.sh").readText())
        assertFalse(File(tmp.root, "evil.sh").exists())
    }

    @Test fun `refuser - rien n'est ecrit`() {
        decide = { it.reject() }
        val s = sender()
        s.connect()
        val r = s.sendFiles(listOf(QuickShareTestSender.Item("secret.txt", "chut".toByteArray())))
        waitDone()
        assertEquals(Protocol.ConnectionResponseFrame.Status.REJECT, r.status)
        assertEquals(listOf("Refusé"), ended)
        assertFalse(File(dest, "secret.txt").exists())
        assertTrue(finished.isEmpty())
    }

    @Test fun `annule par l'expediteur en cours de route - fichier partiel supprime`() {
        val big = Random(9).nextBytes(2_000_000)
        val s = sender()
        s.connect()
        s.sendFiles(listOf(QuickShareTestSender.Item("film.mp4", big)), cancelAfter = 600_000)
        waitDone()
        assertTrue(ended.single(), ended.single().contains("annulé", ignoreCase = true))
        assertFalse(File(dest, "film.mp4").exists())
        assertTrue(dest.listFiles().orEmpty().none { it.name.endsWith(".filezz-part") })
    }

    @Test fun `engagement UKEY2 non tenu - connexion refusee`() {
        val s = sender()
        try {
            s.connect(badCommitment = true)
            fail("le récepteur doit refuser un ClientFinish qui ne correspond pas à l'engagement")
        } catch (_: Exception) {
        } finally {
            s.close()
        }
        waitDone()
        assertTrue(requests.isEmpty())
        assertEquals(listOf("Échange de clés refusé"), ended)
    }

    @Test fun `texte et lien`() {
        val s = sender()
        s.connect()
        val r = s.sendText("Adresse du chantier : rue de la Loi 16, Bruxelles")
        waitDone()
        assertEquals(Protocol.ConnectionResponseFrame.Status.ACCEPT, r.status)
        val (files, text) = finished.single()
        assertEquals("Adresse du chantier : rue de la Loi 16, Bruxelles", text)
        assertEquals(text, files.single().readText())
        assertTrue(files.single().name.startsWith("Texte reçu "))

        done = CountDownLatch(1)
        finished.clear()
        val s2 = sender()
        s2.connect()
        s2.sendText("https://filezz.example/aide", url = true)
        waitDone()
        assertEquals("https://filezz.example/aide", finished.single().second)
        assertTrue("un lien n'est pas enregistré en fichier", finished.single().first.isEmpty())
        assertTrue(requests.last().isUrl)
    }

    @Test fun `deux envois en parallele`() {
        done = CountDownLatch(2)
        val a = Random(1).nextBytes(500_000)
        val b = Random(2).nextBytes(700_000)
        val t1 = Thread { sender("A").apply { connect() }.sendFiles(listOf(QuickShareTestSender.Item("a.bin", a))) }
        val t2 = Thread { sender("B").apply { connect() }.sendFiles(listOf(QuickShareTestSender.Item("b.bin", b))) }
        t1.start(); t2.start(); t1.join(20_000); t2.join(20_000)
        assertTrue(done.await(15, TimeUnit.SECONDS))
        assertArrayEquals(a, File(dest, "a.bin").readBytes())
        assertArrayEquals(b, File(dest, "b.bin").readBytes())
    }
}
