package be.kanal.files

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
import be.kanal.files.data.DualPaneMode
import be.kanal.files.data.Prefs
import be.kanal.files.data.Storage
import be.kanal.files.server.ServerState
import be.kanal.files.server.TransferService
import be.kanal.files.util.Device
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
