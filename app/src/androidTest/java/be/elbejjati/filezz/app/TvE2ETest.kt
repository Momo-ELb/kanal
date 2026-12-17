package be.elbejjati.filezz.app

import android.view.KeyEvent
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import be.elbejjati.filezz.app.data.DualPaneMode
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.data.Storage
import be.elbejjati.filezz.app.server.ServerState
import be.elbejjati.filezz.app.server.TransferService
import be.elbejjati.filezz.app.util.Device
import be.elbejjati.filezz.app.data.FilezzLinkFs
import be.elbejjati.filezz.app.data.LinkApi
import be.elbejjati.filezz.app.server.LinkHub
import org.junit.Assert.assertEquals
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Version Android TV (émulateur TV, job séparé) : lanceur « leanback » et bannière, navigation à gauche,
 * double volet par défaut, déplacement au D-pad avec focus visible, transfert avec QR code.
 * Ignoré sur téléphone.
 */
@RunWith(AndroidJUnit4::class)
class TvE2ETest {

    companion object {
        private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext

        @JvmStatic @BeforeClass fun setUpClass() {
            TestEnv.grantPermissions()
            TestEnv.freshTestDir()
            Prefs(ctx).apply {
                dualPane = DualPaneMode.AUTO
                grid = false
                showHidden = false
                ftpEnabled = true
                sftpEnabled = true
                httpEnabled = true
                rootPath = Storage.internalRoot.absolutePath
            }
        }

        @JvmStatic @AfterClass fun cleanup() {
            TestEnv.testRoot.deleteRecursively()
        }
    }

    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Before fun onlyOnTv() {
        assumeTrue("Pas une TV : test ignoré", Device.isTv(ctx))
        compose.waitForText("Catégories", timeout = 20_000)
    }

    @After fun stopServer() {
        if (ServerState.ui.value.running) {
            TransferService.stop(compose.activity)
            compose.waitUntil(10_000) { !ServerState.ui.value.running }
        }
    }

    private fun key(code: Int, times: Int = 1) = repeat(times) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(code)
        compose.waitForIdle()
    }

    @Test fun lanceurTvEtBanniere() {
        val pm = ctx.packageManager
        assertNotNull("activité LEANBACK_LAUNCHER", pm.getLeanbackLaunchIntentForPackage(ctx.packageName))
        assertNotNull("bannière", pm.getApplicationBanner(ctx.packageName))
    }

    @Test fun navigationAGaucheEtDoubleVoletParDefaut() {
        // La barre de gauche remplace la barre du bas : les trois entrées sont là.
        listOf("Accueil", "Fichiers", "Transfert").forEach { compose.onNode(hasText(it) and hasClickAction()).assertExists() }
        compose.onNode(hasText("Fichiers") and hasClickAction()).performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("pane-0")).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodes(hasTestTag("pane-1")).fetchSemanticsNodes().isNotEmpty()
        }
        // Une barre d'onglets par volet, chacune avec son « + ».
        assertTrue(compose.onAllNodes(hasContentDescription("Nouvel onglet")).fetchSemanticsNodes().size == 2)
    }

    @Test fun deplacementAuDpad() {
        compose.onNode(hasText("Fichiers") and hasClickAction()).performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("pane-1")).fetchSemanticsNodes().isNotEmpty() }
        // Au D-pad, le focus entre dans l'interface puis se déplace d'un élément à l'autre.
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.waitUntil(5_000) { compose.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
        val first = compose.onAllNodes(isFocused()).fetchSemanticsNodes().first().id
        key(KeyEvent.KEYCODE_DPAD_DOWN, 2)
        val now = compose.onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()?.id
        assertTrue("le focus a bougé ($first → $now)", now != null && now != first)
        // OK ouvre l'élément qui a le focus (le volet ou la barre réagit sans erreur).
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitForIdle()
    }

    @Test fun appairageSurTvPuisTelecommande() {
        compose.onNode(hasText("Transfert") and hasClickAction()).performClick()
        compose.onNode(hasText("Appairer un appareil") and hasClickAction()).performScrollTo().performClick()
        runCatching { compose.waitUntil(120_000) { ServerState.ui.value.running && LinkHub.pairing.session.value != null } }
        val session = LinkHub.pairing.session.value
        assertNotNull("appairage ouvert (serveur : ${ServerState.ui.value})", session)
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasContentDescription("Code d’appairage ${session!!.code.toList().joinToString(" ")}")).fetchSemanticsNodes().isNotEmpty()
        }
        // Un téléphone (simulé) tape le code : la TV l'affiche comme appairé.
        val peer = LinkApi.info("127.0.0.1", ServerState.ui.value.httpPort!!)
        assertEquals("tv", peer.kind)
        val conn = LinkApi.pair(peer, session!!.code, be.elbejjati.filezz.app.server.LinkIdentity("tel-e2e", "Téléphone de test", "phone"))
        compose.waitForText("« Téléphone de test » est appairé", timeout = 10_000)
        // Télécommande : « Fichiers » puis « Accueil » arrivent par le réseau et pilotent la TV.
        val fs = FilezzLinkFs(conn)
        fs.key("files")
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("pane-1")).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForText("Télécommande : Téléphone de test")
        fs.key("down"); fs.key("down")
        fs.key("home")
        compose.waitForText("Catégories", timeout = 10_000)
        LinkHub.registry.remove("tel-e2e")
    }

    @Test fun quickShareSurTvAccepteALaTelecommande() {
        Prefs(ctx).quickShare = true
        compose.onNode(hasText("Transfert") and hasClickAction()).performClick()
        compose.onNode(hasText("Démarrer le serveur") and hasClickAction()).performScrollTo().performClick()
        runCatching { compose.waitUntil(120_000) { ServerState.ui.value.running && be.elbejjati.filezz.app.quickshare.QuickShareHub.port > 0 } }
        assertTrue("Quick Share actif (serveur : ${ServerState.ui.value})", be.elbejjati.filezz.app.quickshare.QuickShareHub.port > 0)
        val inbox = java.io.File(android.os.Environment.getExternalStorageDirectory(), be.elbejjati.filezz.app.quickshare.QuickShareHub.FOLDER)
        java.io.File(inbox, "photo-tv.jpg").delete()
        val data = kotlin.random.Random(5).nextBytes(400_000)
        val t = Thread {
            val s = be.elbejjati.filezz.app.quickshare.QuickShareTestSender("127.0.0.1", be.elbejjati.filezz.app.quickshare.QuickShareHub.port, "Téléphone de test")
            s.connect()
            s.sendFiles(listOf(be.elbejjati.filezz.app.quickshare.QuickShareTestSender.Item("photo-tv.jpg", data, "image/jpeg")))
        }
        t.start()
        compose.waitForText("« Téléphone de test » veut t’envoyer « photo-tv.jpg »", timeout = 30_000)
        // « Accepter » a le focus : la touche OK de la télécommande suffit.
        compose.waitUntil(5_000) { compose.onAllNodes(isFocused() and hasText("Accepter")).fetchSemanticsNodes().isNotEmpty() }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(30_000) { java.io.File(inbox, "photo-tv.jpg").length() == data.size.toLong() }
        t.join(20_000)
        compose.waitForText("1 fichier reçu de Téléphone de test", timeout = 15_000)
        java.io.File(inbox, "photo-tv.jpg").delete()
    }

    @Test fun transfertSurTvAvecQrCode() {
        compose.onNode(hasText("Transfert") and hasClickAction()).performClick()
        compose.waitForText("Serveur arrêté")
        // Écran TV peu haut : le bouton est sous le pli, on fait défiler comme le ferait le D-pad.
        compose.onNode(hasText("Démarrer le serveur") and hasClickAction()).performScrollTo().performClick()
        // Émulateur TV 32 bits, lent : la première clé d'hôte SFTP peut prendre du temps à générer.
        runCatching { compose.waitUntil(120_000) { ServerState.ui.value.let { it.running && it.httpKey != null || it.error != null && !it.starting } } }
        val st = ServerState.ui.value
        assertTrue("serveur : $st", st.running && st.httpKey != null)
        compose.waitForText("Page web")
        compose.onNodeWithContentDescription("QR code de la page web").assertExists()
    }
}
