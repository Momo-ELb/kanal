package be.elbejjati.filezz.app

import android.os.Environment
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import be.elbejjati.filezz.app.data.AuthRefusedException
import be.elbejjati.filezz.app.data.ConnType
import be.elbejjati.filezz.app.data.DualPaneMode
import be.elbejjati.filezz.app.data.FilezzLinkFs
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.data.Remotes
import be.elbejjati.filezz.app.data.Storage
import be.elbejjati.filezz.app.server.LinkHub
import be.elbejjati.filezz.app.server.ServerState
import be.elbejjati.filezz.app.server.TransferService
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Phase 3, lot 3 : Filezz Link de bout en bout. L'émulateur s'appaire avec lui-même (127.0.0.1) :
 * écran du code côté « TV », saisie du code côté « téléphone », parcourir, télécommande (touche « Accueil »
 * reçue et appliquée), envoi depuis l'explorateur avec la bannière « fichier reçu », retrait de l'appareil.
 */
@RunWith(AndroidJUnit4::class)
class Lot33E2ETest {

    companion object {
        private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
        private val inbox get() = File(Environment.getExternalStorageDirectory(), "Download/Filezz")

        @JvmStatic @BeforeClass fun setUpClass() {
            TestEnv.grantPermissions()
            Prefs(ctx).apply {
                grid = false
                showHidden = false
                foldersFirst = true
                sortBy = be.elbejjati.filezz.app.data.SortBy.NAME
                sortAsc = true
                dualPane = DualPaneMode.AUTO
                ftpEnabled = true
                sftpEnabled = true
                httpEnabled = true
                httpPort = 8080
                rootPath = Storage.internalRoot.absolutePath
                remotes = emptyList()
            }
        }

        @JvmStatic @AfterClass fun cleanup() {
            TestEnv.testRoot.deleteRecursively()
            File(inbox, "b.txt").delete()
            Prefs(ctx).remotes = emptyList()
            LinkHub.registry.all().forEach { LinkHub.registry.remove(it.id) }
        }
    }

    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val prefs get() = Prefs(ctx)
    private val myName get() = LinkHub.identity().name

    @Before fun setUp() {
        TestEnv.freshTestDir()
        File(inbox, "b.txt").delete()
        LinkHub.registry.all().forEach { LinkHub.registry.remove(it.id) }
        LinkHub.asks.reset()
        prefs.remotes = emptyList()
        compose.waitForText("Catégories")
    }

    @After fun tearDown() {
        LinkHub.pairing.stop()
        prefs.remotes.forEach { Remotes.forget(it.id) }
        if (ServerState.ui.value.running) {
            TransferService.stop(compose.activity)
            compose.waitUntil(10_000) { !ServerState.ui.value.running }
        }
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun field(label: String) = hasSetTextAction() and hasText(label)

    private fun startServer() {
        compose.runOnUiThread { TransferService.start(compose.activity) }
        compose.waitUntil(30_000) { ServerState.ui.value.running && ServerState.ui.value.httpPort != null }
    }

    /** Accueil → Connexions → appareil par son adresse → code. */
    private fun pairByAddress(code: String) {
        compose.onNode(clickable("Accueil")).performClick()
        compose.waitForText("Catégories")
        compose.onNode(clickable("Connexions")).performScrollTo().performClick()
        compose.waitForText("Appareils Filezz à proximité")
        compose.onNode(clickable("Ajouter un appareil Filezz par son adresse")).performScrollTo().performClick()
        compose.onNode(field("Adresse de l’appareil")).performTextInput("127.0.0.1:${ServerState.ui.value.httpPort}")
        compose.onNode(hasText("Continuer") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        compose.waitForText("Tape le code affiché", substring = true, timeout = 15_000)
        compose.onNode(field("Code à 6 chiffres")).performTextInput(code)
    }

    @Test fun appairerParcourirTelecommanderEnvoyerRetirer() {
        // 1) Côté « TV » : Transfert › Appairer un appareil démarre le serveur et affiche le code.
        compose.onNode(clickable("Transfert")).performClick()
        compose.onNode(clickable("Appairer un appareil")).performScrollTo().performClick()
        compose.waitUntil(30_000) { ServerState.ui.value.running && LinkHub.pairing.session.value != null }
        val shown = LinkHub.pairing.session.value!!.code
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasContentDescription("Code d’appairage ${shown.toList().joinToString(" ")}")).fetchSemanticsNodes().isNotEmpty()
        }
        back() // quitter l'écran ferme l'appairage
        compose.waitUntil(5_000) { LinkHub.pairing.session.value == null }

        // 2) Côté « téléphone » : on rouvre l'appairage (même appareil) et on tape le code.
        val code = LinkHub.pairing.start().code
        pairByAddress(code)
        compose.waitForText("Envoyer des fichiers", timeout = 20_000)
        val conn = prefs.linkedDevices().single()
        assertEquals(ConnType.FILEZZ, conn.type)
        assertEquals(LinkHub.identity().id, conn.user)
        assertEquals(myName, LinkHub.registry.all().single().name)
        compose.waitForText("En ligne · appairé", substring = true, timeout = 15_000)

        // 3) Parcourir l'appareil : son dossier partagé, comme une connexion.
        compose.onNode(clickable("Parcourir l’appareil")).performClick()
        compose.waitForText(TestEnv.TEST_DIR, timeout = 20_000)
        compose.onNodeWithText(TestEnv.TEST_DIR).performClick()
        compose.waitForText("a.txt", timeout = 20_000)

        // 4) Télécommande : « Accueil de Filezz » arrive par le réseau et ramène l'appareil à l'accueil.
        compose.onNode(clickable("Accueil")).performClick()
        compose.onNode(clickable("Connexions")).performScrollTo().performClick()
        compose.waitForText(conn.label)
        compose.onNode(hasText(conn.label) and hasClickAction()).performClick()
        compose.waitForText("Télécommande")
        compose.onNode(clickable("Télécommande")).performClick()
        compose.onNodeWithContentDescription("Bas").performClick()
        compose.waitUntil(10_000) { LinkHub.remote.value?.from == myName }
        compose.onNodeWithContentDescription("Accueil de Filezz").performClick()
        compose.waitForText("Catégories", timeout = 10_000)

        // 5) Envoyer depuis l'explorateur : Plus › Envoyer vers… › l'appareil, puis la bannière « reçu ».
        compose.onNode(hasText("Stockage interne") and hasClickAction()).performClick()
        compose.waitForText(TestEnv.TEST_DIR)
        compose.onNodeWithText(TestEnv.TEST_DIR).performClick()
        compose.waitForText("b.txt")
        compose.onNodeWithText("b.txt").performTouchInput { longClick() }
        compose.waitForText("sélectionné", substring = true)
        compose.onNode(clickable("Plus")).performClick()
        compose.onNode(clickable("Envoyer vers…")).performClick()
        compose.waitForText("Envoyer « b.txt » vers…")
        compose.onNode(hasText(conn.label) and hasClickAction()).performClick()
        compose.waitUntil(20_000) { File(inbox, "b.txt").length() == 9L }
        assertEquals("Fichier B", File(inbox, "b.txt").readText())
        compose.waitForText("1 fichier reçu de $myName", timeout = 10_000)
        compose.onNode(clickable("Ouvrir")).performClick()
        // « Ouvrir » mène à Download/Filezz (fil d'Ariane : Stockage interne › Download › Filezz).
        compose.waitForText("Download", timeout = 10_000)
        compose.waitForText("b.txt")

        // 6) Retirer l'appareil côté « TV » : son jeton ne vaut plus rien.
        compose.onNode(clickable("Transfert")).performClick()
        compose.onNode(clickable("Appairer un appareil")).performScrollTo().performClick()
        compose.waitForText("Appareils appairés")
        compose.onNode(hasText("Retirer") and hasClickAction()).performScrollTo().performClick()
        compose.waitUntil(5_000) { LinkHub.registry.all().isEmpty() }
        try {
            FilezzLinkFs(conn).list("")
            fail("un appareil retiré ne doit plus avoir accès")
        } catch (e: AuthRefusedException) {
            assertTrue(e.message!!.contains("appaire"))
        }
    }

    @Test fun codeFauxRefuse() {
        startServer()
        LinkHub.pairing.start()
        val good = LinkHub.pairing.session.value!!.code
        pairByAddress(if (good == "111111") "222222" else "111111")
        compose.waitForText("Code faux · encore 4 essais", timeout = 15_000)
        assertTrue(prefs.linkedDevices().isEmpty())
        assertTrue(LinkHub.registry.all().isEmpty())
    }

    private fun waitForCode(): String {
        compose.waitUntil(30_000) { LinkHub.pairing.session.value != null }
        val code = LinkHub.pairing.session.value!!.code
        compose.waitUntil(30_000) {
            compose.onAllNodes(hasContentDescription("Code d’appairage ${code.toList().joinToString(" ")}")).fetchSemanticsNodes().isNotEmpty()
        }
        return code
    }

    /** Une autre app occupe le port FTP : l'écran restait bloqué sur « Démarrage du serveur… », sans code. */
    @Test fun portFtpDejaPrisLeCodeSAfficheQuandMeme() {
        java.net.ServerSocket(prefs.ftpPort).use {
            compose.onNode(clickable("Transfert")).performClick()
            compose.onNode(clickable("Appairer un appareil")).performScrollTo().performClick()
            val code = waitForCode()
            compose.waitUntil(60_000) { !ServerState.ui.value.starting }
            assertTrue("${ServerState.ui.value}", ServerState.ui.value.running && ServerState.ui.value.ftpPort == null)
            val peer = be.elbejjati.filezz.app.data.LinkApi.info("127.0.0.1", ServerState.ui.value.httpPort!!)
            be.elbejjati.filezz.app.data.LinkApi.pair(peer, code, be.elbejjati.filezz.app.server.LinkIdentity("tv-e2e", "TV de test", "tv"))
            compose.waitForText("« TV de test » est appairé")
        }
    }

    /** « Appairer » touché sur l'autre appareil : le code s'ouvre ici tout seul ; refusé, il disparaît. */
    @Test fun demandeDUnAutreAppareilAfficheLeCode() {
        startServer()
        val api = be.elbejjati.filezz.app.data.LinkApi
        val tv = be.elbejjati.filezz.app.server.LinkIdentity("tv-e2e", "TV de test", "tv")
        val peer = api.info("127.0.0.1", ServerState.ui.value.httpPort!!)
        assertTrue("code affiché", api.ask(peer, tv))
        compose.waitForText("« TV de test » veut s’appairer")
        api.pair(peer, waitForCode(), tv)
        compose.waitForNoText("« TV de test » veut s’appairer")
        assertEquals("tv-e2e", LinkHub.registry.all().single().id)

        assertTrue("nouvelle demande", api.ask(peer, tv))
        waitForCode()
        compose.onNode(dialogButton("Refuser")).performClick()
        compose.waitForNoText("« TV de test » veut s’appairer")
        assertTrue(LinkHub.pairing.session.value == null)
        assertTrue("pas redemandé aussitôt", !api.ask(peer, tv))
    }
}
