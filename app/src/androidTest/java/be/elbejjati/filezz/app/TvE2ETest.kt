package be.elbejjati.filezz.app

import android.text.InputType
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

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

    /** Capture gardée avec le rapport (dossier « captures » de l'archive) : ce que la TV affiche vraiment. */
    private fun capture(name: String) {
        compose.waitForIdle()
        val dir = File(android.os.Environment.getExternalStorageDirectory(), "Pictures/filezz-e2e").apply { mkdirs() }
        val bmp = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        File(dir, "$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun imeDump() = TestEnv.shell("dumpsys input_method")
    private fun keyboardShown() = "mInputShown=true" in imeDump()

    /** Le clavier a le temps de s'ouvrir (émulateur lent) : il doit rester fermé. */
    private fun assertKeyboardStaysClosed(where: String, shot: String) {
        val end = System.currentTimeMillis() + 3_000
        while (System.currentTimeMillis() < end && !keyboardShown()) { compose.waitForIdle(); Thread.sleep(200) }
        val shown = keyboardShown()
        capture(shot)
        assertFalse("clavier ouvert tout seul : $where", shown)
    }

    /** OK ouvre le clavier ; renvoie le type de clavier demandé (InputType.TYPE_CLASS_…). */
    private fun okOpensKeyboard(where: String, shot: String): Int {
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        runCatching { compose.waitUntil(15_000) { keyboardShown() } }
        Thread.sleep(1_000)
        capture(shot)
        val dump = imeDump()
        assertTrue("OK n'ouvre pas le clavier : $where\n${dump.take(4_000)}", "mInputShown=true" in dump)
        // Le champ en cours, pas l'historique des champs précédents que le système affiche avant.
        val type = Regex("inputType=0x([0-9a-f]+)").find(dump.substringAfter("mCurrentTextBoxAttribute:"))?.groupValues?.get(1)?.toInt(16)
        assertNotNull("type de clavier introuvable : $where", type)
        return type!! and InputType.TYPE_MASK_CLASS
    }

    private fun closeKeyboard() {
        key(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(10_000) { !keyboardShown() }
    }

    private fun focus(text: String) {
        compose.onNode(hasText(text) and hasClickAction()).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitUntil(5_000) { compose.onAllNodes(isFocused() and hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun defilerALaTelecommandeSansIconeDActualisation() {
        val dir = File(TestEnv.testRoot, "Longue liste").apply { mkdirs() }
        for (i in 1..40) File(dir, "fichier-%02d.txt".format(i)).writeText("x")
        compose.runOnUiThread { compose.activity.requestedTab.value = MainActivity.OPEN_PREFIX + dir.absolutePath }
        compose.waitForText("fichier-01.txt")
        key(KeyEvent.KEYCODE_DPAD_DOWN) // une touche fait sortir du mode tactile
        focus("fichier-01.txt")
        for (i in 2..6) {
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.waitForText("fichier-%02d.txt".format(i))
            capture("defilement-$i")
            // L'icône d'actualisation s'annonce comme une progression.
            assertEquals(
                "icône d'actualisation pendant le défilement (ligne $i)", 0,
                compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).fetchSemanticsNodes().size,
            )
        }
        assertTrue(compose.onAllNodes(isFocused() and hasText("fichier-06.txt")).fetchSemanticsNodes().isNotEmpty())
        key(KeyEvent.KEYCODE_DPAD_DOWN, 19)
        compose.waitUntil(10_000) { compose.onAllNodes(isFocused() and hasText("fichier-25.txt")).fetchSemanticsNodes().isNotEmpty() }
        capture("defilement-25")
    }

    @Test fun clavierSeulementAvecOkEtNumeriquePourLesPorts() {
        TestEnv.shell("settings put secure show_ime_with_hard_keyboard 1") // l'émulateur a un clavier physique
        compose.onNode(hasText("Transfert") and hasClickAction()).performClick()
        compose.onNodeWithContentDescription("Réglages du serveur").performClick()
        compose.waitForText("Port FTP")
        compose.onNode(hasText("Port FTP") and hasClickAction()).performScrollTo()
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        focus("Port FTP")
        assertKeyboardStaysClosed("focus sur « Port FTP »", "clavier-port-focus")
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("les flèches quittent le champ", compose.onAllNodes(isFocused() and hasText("Port FTP")).fetchSemanticsNodes().isEmpty())
        assertKeyboardStaysClosed("en passant sur le champ suivant", "clavier-champ-suivant")
        focus("Port FTP")
        assertEquals("clavier numérique", InputType.TYPE_CLASS_NUMBER, okOpensKeyboard("« Port FTP »", "clavier-port-ok"))
        closeKeyboard()
        assertTrue("OK le rouvre après Retour", okOpensKeyboard("« Port FTP », deuxième fois", "clavier-port-ok-2") == InputType.TYPE_CLASS_NUMBER)
        closeKeyboard()
        focus("Nom d’utilisateur")
        assertKeyboardStaysClosed("focus sur « Nom d’utilisateur »", "clavier-utilisateur-focus")
        assertEquals("clavier complet", InputType.TYPE_CLASS_TEXT, okOpensKeyboard("« Nom d’utilisateur »", "clavier-utilisateur-ok"))
        closeKeyboard()
    }

    @Test fun clavierDansLesBoitesDeDialogue() {
        TestEnv.shell("settings put secure show_ime_with_hard_keyboard 1")
        // Adresse d'un appareil : des chiffres et des points, donc clavier numérique.
        compose.onNode(hasText("Connexions") and hasClickAction()).performScrollTo().performClick()
        compose.waitForText("Appareils Filezz à proximité")
        compose.onNode(hasText("Ajouter un appareil Filezz par son adresse") and hasClickAction()).performScrollTo().performClick()
        compose.waitForText("Adresse de l’appareil")
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        focus("Adresse de l’appareil")
        assertKeyboardStaysClosed("focus sur « Adresse de l’appareil »", "clavier-adresse-focus")
        assertEquals("clavier numérique", InputType.TYPE_CLASS_NUMBER, okOpensKeyboard("« Adresse de l’appareil »", "clavier-adresse-ok"))
        closeKeyboard()
        key(KeyEvent.KEYCODE_BACK) // ferme la boîte de dialogue

        // Nouveau dossier : le champ a le focus dès l'ouverture, le clavier attend quand même OK.
        compose.runOnUiThread { compose.activity.requestedTab.value = MainActivity.OPEN_PREFIX + TestEnv.testRoot.absolutePath }
        compose.waitForText("a.txt")
        compose.onAllNodes(hasContentDescription("Nouveau dossier") and hasClickAction()).onFirst().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(isFocused() and hasAnyAncestor(isDialog())).fetchSemanticsNodes().isNotEmpty() }
        assertKeyboardStaysClosed("ouverture de « Nouveau dossier »", "clavier-dossier-focus")
        assertEquals("clavier complet", InputType.TYPE_CLASS_TEXT, okOpensKeyboard("« Nouveau dossier »", "clavier-dossier-ok"))
        compose.onNode(hasSetTextAction()).performTextInput("Films TV")
        compose.onNode(dialogButton("Créer")).performClick()
        compose.waitUntil(10_000) { File(TestEnv.testRoot, "Films TV").isDirectory }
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

    /** Le téléphone touche « Appairer » : la TV affiche le code sans passer par Transfert, même avec le port FTP pris. */
    @Test fun demandeDuTelephoneAfficheLeCodeSurLaTv() {
        LinkHub.asks.reset()
        java.net.ServerSocket(Prefs(ctx).ftpPort).use {
            compose.runOnUiThread { be.elbejjati.filezz.app.server.TransferService.start(compose.activity) }
            compose.waitUntil(60_000) { ServerState.ui.value.httpPort != null }
            val phone = be.elbejjati.filezz.app.server.LinkIdentity("tel-e2e", "Téléphone de test", "phone")
            val peer = LinkApi.info("127.0.0.1", ServerState.ui.value.httpPort!!)
            assertTrue("code affiché", LinkApi.ask(peer, phone))
            compose.waitForText("« Téléphone de test » veut s’appairer")
            val code = LinkHub.pairing.session.value!!.code
            compose.onNode(hasContentDescription("Code d’appairage ${code.toList().joinToString(" ")}")).assertExists()
            capture("appairage-demande")
            LinkApi.pair(peer, code, phone)
            compose.waitUntil(10_000) { LinkHub.asks.current.value == null }
            LinkHub.registry.remove("tel-e2e")
            // Le SFTP finit de démarrer derrière : l'arrêt de fin de test attend le serveur complet.
            compose.waitUntil(120_000) { !ServerState.ui.value.starting }
        }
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
