package be.elbejjati.filezz.app

import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Environment
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.data.Storage
import be.elbejjati.filezz.app.quickshare.QsProtocol
import be.elbejjati.filezz.app.quickshare.QuickShareHub
import be.elbejjati.filezz.app.quickshare.QuickShareTestSender
import be.elbejjati.filezz.app.quickshare.proto.sharing.Protocol
import be.elbejjati.filezz.app.server.LinkHub
import be.elbejjati.filezz.app.server.ServerState
import be.elbejjati.filezz.app.server.TransferService
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random

/**
 * Phase 3, lot 4 : réception Quick Share. Un expéditeur qui suit le protocole d'Android (le même que celui
 * des tests JVM) se connecte au vrai récepteur de l'app ; on vérifie l'annonce mDNS, le dialogue (nom, code),
 * Accepter / Refuser, les fichiers sur le disque, la bannière « reçus » et « Ouvrir ».
 */
@RunWith(AndroidJUnit4::class)
class Lot34E2ETest {

    companion object {
        private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
        val inbox get() = File(Environment.getExternalStorageDirectory(), QuickShareHub.FOLDER)

        @JvmStatic @BeforeClass fun setUpClass() {
            TestEnv.grantPermissions()
            Prefs(ctx).apply {
                ftpEnabled = true
                sftpEnabled = true
                httpEnabled = true
                quickShare = true
                rootPath = Storage.internalRoot.absolutePath
            }
        }

        @JvmStatic @AfterClass fun cleanup() {
            listOf("photo-qs.jpg", "note-qs.txt", "refus.txt").forEach { File(inbox, it).delete() }
            Prefs(ctx).quickShare = be.elbejjati.filezz.app.util.Device.isTv(ctx)
        }
    }

    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Before fun setUp() {
        listOf("photo-qs.jpg", "note-qs.txt", "refus.txt").forEach { File(inbox, it).delete() }
        compose.waitForText("Catégories", timeout = 20_000)
    }

    @After fun tearDown() {
        if (ServerState.ui.value.running) {
            TransferService.stop(compose.activity)
            compose.waitUntil(10_000) { !ServerState.ui.value.running }
        }
    }

    private fun startFromUi() {
        compose.onNode(clickable("Transfert")).performClick()
        compose.waitForText("Serveur arrêté")
        compose.onNodeWithText("Quick Share").assertExists()
        compose.onNode(clickable("Démarrer le serveur")).performClick()
        compose.waitUntil(60_000) { ServerState.ui.value.running && QuickShareHub.port > 0 }
        compose.waitForText("Visible sous le nom", substring = true, timeout = 20_000)
    }

    private fun sendInBackground(items: List<QuickShareTestSender.Item>): Pair<Thread, AtomicReference<QuickShareTestSender.Result?>> {
        val result = AtomicReference<QuickShareTestSender.Result?>(null)
        val t = Thread {
            val s = QuickShareTestSender("127.0.0.1", QuickShareHub.port, "Pixel de test")
            s.connect()
            result.set(s.sendFiles(items))
        }
        t.start()
        return t to result
    }

    @Test fun annonceVisibleSurLeWifi() {
        startFromUi()
        val nsd = ctx.getSystemService(NsdManager::class.java)
        val found = CountDownLatch(1)
        val name = AtomicReference<String?>(null)
        val resolver = object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceResolved(s: NsdServiceInfo) {
                val n = s.attributes["n"] ?: return
                val ep = QsProtocol.parseEndpointInfo(Base64.getUrlDecoder().decode(String(n)))
                if (s.port == QuickShareHub.port) { name.set(ep.name); found.countDown() }
            }
        }
        val discovery = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
            @Suppress("DEPRECATION")
            override fun onServiceFound(info: NsdServiceInfo) {
                if (QsProtocol.endpointIdOf(info.serviceName) != null) runCatching { nsd.resolveService(info, resolver) }
            }
        }
        nsd.discoverServices(QsProtocol.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discovery)
        try {
            assertTrue("service Quick Share annoncé et trouvé sur le réseau", found.await(30, TimeUnit.SECONDS))
            assertEquals(LinkHub.identity().name, name.get())
        } finally {
            runCatching { nsd.stopServiceDiscovery(discovery) }
        }
    }

    @Test fun accepterUnEnvoiDepuisUnTelephone() {
        startFromUi()
        val photo = Random(7).nextBytes(700_000)
        val (thread, result) = sendInBackground(
            listOf(
                QuickShareTestSender.Item("photo-qs.jpg", photo, "image/jpeg"),
                QuickShareTestSender.Item("note-qs.txt", "Rendez-vous à 9 h".toByteArray(), "text/plain"),
            ),
        )
        compose.waitForText("« Pixel de test » veut t’envoyer 2 fichiers", timeout = 20_000)
        val pin = QuickShareHub.request.value!!.pin
        compose.onNodeWithText(pin).assertExists()
        compose.onNode(hasText("Accepter") and hasClickAction()).performClick()
        compose.waitUntil(30_000) { File(inbox, "photo-qs.jpg").length() == photo.size.toLong() && File(inbox, "note-qs.txt").exists() }
        thread.join(20_000)
        assertEquals(Protocol.ConnectionResponseFrame.Status.ACCEPT, result.get()!!.status)
        assertEquals("le code est le même des deux côtés", result.get()!!.pin, pin)
        assertArrayEquals(photo, File(inbox, "photo-qs.jpg").readBytes())
        assertEquals("Rendez-vous à 9 h", File(inbox, "note-qs.txt").readText())

        // Bannière « reçus » puis « Ouvrir » : l'explorateur montre Download/Quick Share.
        compose.waitForText("2 fichiers reçus de Pixel de test", timeout = 15_000)
        compose.onNode(clickable("Ouvrir")).performClick()
        compose.waitForText("photo-qs.jpg", timeout = 10_000)
        compose.waitForText("Quick Share")
    }

    @Test fun refuserUnEnvoi() {
        startFromUi()
        val (thread, result) = sendInBackground(listOf(QuickShareTestSender.Item("refus.txt", "non".toByteArray())))
        compose.waitForText("« Pixel de test » veut t’envoyer « refus.txt »", timeout = 20_000)
        compose.onNode(hasText("Refuser") and hasClickAction()).performClick()
        thread.join(20_000)
        assertEquals(Protocol.ConnectionResponseFrame.Status.REJECT, result.get()!!.status)
        assertFalse(File(inbox, "refus.txt").exists())
        compose.waitUntil(5_000) { QuickShareHub.request.value == null }
    }
}
