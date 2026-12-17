package be.kanal.files

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import be.kanal.files.data.ConnType
import be.kanal.files.data.DualPaneMode
import be.kanal.files.data.Prefs
import be.kanal.files.data.Remotes
import be.kanal.files.data.Storage
import be.kanal.files.server.ServerState
import be.kanal.files.server.TransferService
import be.kanal.files.server.webUrl
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Phase 3, lot 2, de bout en bout : connexions FTP et SFTP (vers le serveur Kanal du téléphone lui-même),
 * WebDAV (rclone sur le runner, vu en 10.0.2.2:8081), onglets, double volet avec glisser-déposer
 * et « Vers l'autre volet », page web d'envoi (QR code, envoi par HTTP, activité à l'écran).
 */
@RunWith(AndroidJUnit4::class)
class Lot32E2ETest {

    companion object {
        const val USER = "e2e"
        const val PASS = "Kanal-e2e-2026"
        private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
        private val davHost: String? = InstrumentationRegistry.getArguments().getString("davHost")?.takeIf { it.isNotBlank() }

        @JvmStatic @BeforeClass fun setUpClass() {
            TestEnv.grantPermissions()
            Prefs(ctx).apply {
                grid = false
                showHidden = false
                foldersFirst = true
                sortBy = be.kanal.files.data.SortBy.NAME
                sortAsc = true
                dualPane = DualPaneMode.AUTO
                ftpEnabled = true
                sftpEnabled = true
                httpEnabled = true
                ftpPort = 2121
                sftpPort = 2222
                httpPort = 8080
                user = USER
                password = PASS
                anonymous = false
                rootPath = Storage.internalRoot.absolutePath
                remotes = emptyList()
            }
        }

        @JvmStatic @AfterClass fun cleanup() {
            TestEnv.testRoot.deleteRecursively()
            Prefs(ctx).apply { remotes = emptyList(); dualPane = DualPaneMode.AUTO }
        }
    }

    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val dir: File get() = TestEnv.testRoot
    private val prefs get() = Prefs(ctx)

    @Before fun setUp() {
        TestEnv.freshTestDir()
        compose.waitForText("Catégories")
    }

    @After fun tearDown() {
        prefs.remotes.forEach { Remotes.forget(it.id) }
        prefs.remotes = emptyList()
        prefs.dualPane = DualPaneMode.AUTO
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

    private fun type(label: String, text: String) {
        compose.onNode(field(label)).performScrollTo().performTextInput(text)
    }

    private fun startServer() {
        compose.runOnUiThread { TransferService.start(compose.activity) }
        compose.waitUntil(30_000) { ServerState.ui.value.running }
    }

    private fun openTestDir() {
        compose.onNode(clickable("Accueil")).performClick()
        compose.waitForText("Catégories")
        compose.onNode(hasText("Stockage interne") and hasClickAction()).performClick()
        compose.waitForText(TestEnv.TEST_DIR)
        compose.onNodeWithText(TestEnv.TEST_DIR).performClick()
        compose.waitForText("a.txt")
    }

    private fun copy(name: String) {
        compose.onNodeWithText(name).performTouchInput { longClick() }
        compose.waitForText("sélectionné", substring = true)
        compose.onNode(clickable("Copier")).performClick()
        compose.waitForText("1 élément copié")
    }

    /** Accueil → Connexions → formulaire d'ajout, type choisi. */
    private fun addConnection(type: String) {
        compose.onNode(clickable("Accueil")).performClick()
        compose.waitForText("Catégories")
        compose.onNode(clickable("Connexions")).performScrollTo().performClick()
        compose.waitForText("Trouvés sur le Wi-Fi")
        compose.onNode(clickable("Ajouter une connexion")).performScrollTo().performClick()
        compose.waitForText("Tester")
        compose.onNode(clickable(type)).performClick()
    }

    private fun testAndSave(label: String, expect: String = "Connexion réussie") {
        compose.onNode(clickable("Tester")).performClick()
        compose.waitForText(expect, timeout = 30_000, substring = true)
        compose.onNode(clickable("Enregistrer")).performClick()
        compose.waitForText("Mes connexions", timeout = 15_000)
        compose.waitForText(label)
    }

    // --- Connexions -------------------------------------------------------------------------------

    @Test fun connexionFtpRapatrierUnFichier() {
        startServer()
        addConnection("FTP")
        type("Adresse", "127.0.0.1")
        type("Port", "2121")
        type("Nom affiché", "Kanal FTP")
        type("Utilisateur", USER)
        type("Mot de passe", PASS)
        type("Dossier de départ", TestEnv.TEST_DIR)
        testAndSave("Kanal FTP")
        compose.waitForText("3 éléments", timeout = 20_000)
        assertEquals(ConnType.FTP, prefs.remotes.single().type)

        // Ouvrir la connexion : le dossier de test est le dossier de départ.
        compose.onNode(hasText("Kanal FTP") and hasClickAction()).performClick()
        compose.waitForText("a.txt", timeout = 20_000)
        copy("a.txt")

        // Coller dans Cible sur le téléphone : téléchargement FTP.
        openTestDir()
        compose.onNodeWithText("Cible").performClick()
        compose.waitForText("Ce dossier est vide")
        compose.onNode(clickable("Coller ici")).performClick()
        compose.waitUntil(20_000) { File(dir, "Cible/a.txt").length() == 16L }
        compose.waitForText("a.txt", timeout = 10_000)
        assertEquals("Bonjour de Kanal", File(dir, "Cible/a.txt").readText())
    }

    @Test fun connexionSftpEnvoyerUnFichierEtCleRetenue() {
        startServer()
        addConnection("SFTP")
        type("Adresse", "127.0.0.1")
        type("Port", "2222")
        type("Nom affiché", "Kanal SFTP")
        type("Utilisateur", USER)
        type("Mot de passe", PASS)
        type("Dossier de départ", TestEnv.TEST_DIR)
        compose.onNode(clickable("Tester")).performClick()
        compose.waitForText("Connexion réussie", timeout = 30_000, substring = true)
        compose.waitForText("Clé du serveur : SHA256:", substring = true)
        compose.onNode(clickable("Enregistrer")).performClick()
        compose.waitForText("Mes connexions", timeout = 15_000)
        compose.waitForText("Kanal SFTP")
        assertTrue("clé d'hôte retenue", prefs.remotes.single().hostKey.startsWith("SHA256:"))

        // Envoyer b.txt du téléphone dans Cible, sur le serveur SFTP.
        back() // quitter l'écran Connexions
        compose.waitForText("Catégories")
        openTestDir()
        copy("b.txt")
        compose.onNode(clickable("Accueil")).performClick()
        compose.waitForText("Catégories")
        compose.onNode(clickable("Connexions")).performScrollTo().performClick()
        compose.waitForText("Kanal SFTP")
        compose.onNode(hasText("Kanal SFTP") and hasClickAction()).performClick()
        compose.waitForText("Cible", timeout = 20_000)
        compose.onNodeWithText("Cible").performClick()
        compose.waitForText("Ce dossier est vide", timeout = 20_000)
        compose.onNode(clickable("Coller ici")).performClick()
        compose.waitUntil(20_000) { File(dir, "Cible/b.txt").exists() && File(dir, "Cible/b.txt").length() == 9L }
        compose.waitForText("b.txt", timeout = 10_000)
        assertEquals("Fichier B", File(dir, "Cible/b.txt").readText())
        assertTrue("l'original reste", File(dir, "b.txt").exists())
    }

    @Test fun mauvaisMotDePasseSftp() {
        startServer()
        addConnection("SFTP")
        type("Adresse", "127.0.0.1")
        type("Port", "2222")
        type("Utilisateur", USER)
        type("Mot de passe", "faux")
        compose.onNode(clickable("Tester")).performClick()
        compose.waitForText("Utilisateur ou mot de passe refusé", timeout = 30_000)
        back()
        compose.waitForText("Trouvés sur le Wi-Fi")
    }

    @Test fun connexionWebDavEnvoyerUnFichier() {
        assumeTrue("Argument davHost absent : pas de serveur WebDAV", davHost != null)
        openTestDir()
        copy("a.txt")
        addConnection("WebDAV")
        type("Adresse", "http://$davHost")
        type("Nom affiché", "Nextcloud CI")
        type("Utilisateur", "kanal")
        type("Mot de passe", "kanal-dav")
        val folder = "e2e-${System.currentTimeMillis()}"
        testAndSave("Nextcloud CI")
        val conn = prefs.remotes.single()
        assertEquals(ConnType.WEBDAV, conn.type)
        assertFalse("http:// : pas de chiffrement", conn.secure)
        val fs = Remotes.create(conn)
        try {
            fs.mkdir(folder)
            compose.onNode(hasText("Nextcloud CI") and hasClickAction()).performClick()
            compose.waitForText(folder, timeout = 20_000)
            compose.onNodeWithText(folder).performClick()
            compose.waitForText("Ce dossier est vide", timeout = 20_000)
            compose.onNode(clickable("Coller ici")).performClick()
            compose.waitForText("a.txt", timeout = 20_000)
            val sent = fs.list(folder).single { it.name == "a.txt" }
            assertEquals(16L, sent.size)
        } finally {
            runCatching { fs.delete(folder, true) }
            fs.close()
        }
    }

    // --- Onglets ----------------------------------------------------------------------------------

    @Test fun ongletsOuvrirBasculerFermer() {
        openTestDir()
        compose.onNode(hasContentDescription("Plus d’options")).performClick()
        compose.onNode(clickable("Nouvel onglet")).performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription("Onglet ${TestEnv.TEST_DIR}")).fetchSemanticsNodes().size == 2 }

        // Le nouvel onglet est actif : on y ouvre Cible.
        compose.onNodeWithText("Cible").performClick()
        compose.waitForText("Ce dossier est vide")
        compose.onNodeWithContentDescription("Onglet Cible").assertExists()

        // Retour au premier onglet : il est resté sur le dossier de test.
        compose.onNodeWithContentDescription("Onglet ${TestEnv.TEST_DIR}").performClick()
        compose.waitForText("a.txt")

        // Fermer l'onglet Cible : la barre d'onglets disparaît.
        compose.onNodeWithContentDescription("Fermer l’onglet Cible").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription("Onglet Cible")).fetchSemanticsNodes().isEmpty() }
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription("Onglet ${TestEnv.TEST_DIR}")).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("a.txt").assertExists()
    }

    // --- Double volet -----------------------------------------------------------------------------

    private fun inPane(pane: Int, text: String) = hasText(text) and hasClickAction() and hasAnyAncestor(hasTestTag("pane-$pane"))

    private fun enableDualPane() {
        compose.onNode(hasContentDescription("Réglages")).performClick()
        compose.waitForText("Double volet")
        compose.onNode(clickable("Toujours")).performClick()
        assertEquals(DualPaneMode.ALWAYS, prefs.dualPane)
        // La feuille de réglages a sa propre fenêtre : vraie touche Retour (répétée si la feuille n'a pas encore le focus).
        fun sheetOpen() = compose.onAllNodes(hasText("Double volet")).fetchSemanticsNodes().isNotEmpty()
        repeat(4) {
            if (sheetOpen()) {
                InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                compose.waitForIdle()
                runCatching { compose.waitUntil(2_000) { !sheetOpen() } }
            }
        }
        compose.waitUntil(5_000) { !sheetOpen() }
        compose.onNode(clickable("Fichiers")).performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("pane-1")).fetchSemanticsNodes().isNotEmpty() }
    }

    /** Volet 0 : dossier de test ; volet 1 : Cible (vide). */
    private fun openBothPanes() {
        compose.waitUntil(10_000) { compose.onAllNodes(inPane(0, TestEnv.TEST_DIR)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(inPane(0, TestEnv.TEST_DIR)).performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(inPane(0, "a.txt")).fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(10_000) { compose.onAllNodes(inPane(1, TestEnv.TEST_DIR)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(inPane(1, TestEnv.TEST_DIR)).performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(inPane(1, "Cible")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(inPane(1, "Cible")).performClick()
        compose.waitForText("Ce dossier est vide")
    }

    @Test fun doubleVoletGlisserDeposerPuisVersLAutreVolet() {
        enableDualPane()
        openBothPanes()

        // 1) Appui long sur a.txt (volet gauche), glisser jusqu'au volet droit, lâcher, puis « Copier ».
        val target = compose.onNodeWithTag("pane-1").fetchSemanticsNode().boundsInRoot
        val source = compose.onNode(inPane(0, "a.txt"))
        val from = source.fetchSemanticsNode().boundsInRoot
        source.performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 300)
            val dx = target.center.x - from.center.x
            val dy = target.center.y - from.center.y
            repeat(24) { moveBy(Offset(dx / 24, dy / 24), delayMillis = 16) }
            advanceEventTime(200)
            up()
        }
        compose.waitForText("« a.txt » vers « Cible »", timeout = 10_000)
        compose.onNode(dialogButton("Copier")).performClick()
        compose.waitUntil(15_000) { File(dir, "Cible/a.txt").length() == 16L }
        assertEquals("Bonjour de Kanal", File(dir, "Cible/a.txt").readText())
        assertTrue("copier garde l'original", File(dir, "a.txt").exists())
        // Le volet droit se met à jour tout seul.
        compose.waitUntil(10_000) { compose.onAllNodes(inPane(1, "a.txt")).fetchSemanticsNodes().isNotEmpty() }

        // 2) Sélection de b.txt, menu « Plus » → « Vers l'autre volet » → « Déplacer ».
        compose.onNode(inPane(0, "b.txt")).performTouchInput { longClick() }
        compose.waitForText("sélectionné", substring = true)
        compose.onNode(clickable("Plus") and hasAnyAncestor(hasTestTag("pane-0"))).performClick()
        compose.onNode(clickable("Vers l’autre volet")).performClick()
        compose.waitForText("« b.txt » vers « Cible »")
        compose.onNode(dialogButton("Déplacer")).performClick()
        compose.waitUntil(15_000) { File(dir, "Cible/b.txt").length() == 9L && !File(dir, "b.txt").exists() }
        compose.waitUntil(10_000) { compose.onAllNodes(inPane(1, "b.txt")).fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(10_000) { compose.onAllNodes(inPane(0, "b.txt")).fetchSemanticsNodes().isEmpty() }
    }

    // --- Page web ---------------------------------------------------------------------------------

    private fun http(method: String, url: String, body: ByteArray? = null): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 5000
        c.readTimeout = 10_000
        if (body != null) {
            c.doOutput = true
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
        }
        val code = c.responseCode
        val text = runCatching { (if (code < 400) c.inputStream else c.errorStream)?.readBytes()?.toString(Charsets.UTF_8) ?: "" }.getOrDefault("")
        c.disconnect()
        return code to text
    }

    @Test fun pageWebQrCodeEtEnvoiDepuisUnNavigateur() {
        compose.onNode(clickable("Transfert")).performClick()
        compose.waitForText("Serveur arrêté")
        compose.onNodeWithText("Page web").assertExists()
        compose.onNode(clickable("Démarrer le serveur")).performClick()
        compose.waitUntil(30_000) { ServerState.ui.value.running && ServerState.ui.value.httpKey != null }
        compose.waitForText("Page web")
        compose.onNodeWithContentDescription("QR code de la page web").assertExists()
        val state = ServerState.ui.value
        val url = state.webUrl()!!
        assertTrue(url, url.matches(Regex("http://[0-9.]+:8080/\\?k=[A-Z2-9]{6}")))
        compose.waitForText(url.removePrefix("http://"))

        val base = "http://127.0.0.1:${state.httpPort}"
        val k = state.httpKey!!
        // Sans la clé : refusé.
        assertEquals(403, http("GET", "$base/api/list?path=${TestEnv.TEST_DIR}").first)
        // Avec la clé : liste puis envoi d'un fichier (comme le glisser-déposer de la page).
        val (code, list) = http("GET", "$base/api/list?k=$k&path=${TestEnv.TEST_DIR}")
        assertEquals(200, code)
        assertTrue(list, list.contains("\"a.txt\""))
        val name = URLEncoder.encode("envoi web é.txt", "UTF-8").replace("+", "%20")
        val (up, _) = http("PUT", "$base/api/upload?k=$k&path=${TestEnv.TEST_DIR}&name=$name", "Depuis le navigateur".toByteArray())
        assertTrue("envoi : $up", up in 200..201)
        assertEquals("Depuis le navigateur", File(dir, "envoi web é.txt").readText())

        // L'écran Transfert montre l'envoi dans l'activité et le navigateur parmi les appareils.
        compose.waitForText("envoi web é.txt")
        compose.waitForText("Reçu de 127.0.0.1", substring = true)
        compose.waitForText("Web", substring = true)

        // Téléchargement du fichier envoyé.
        val (dl, content) = http("GET", "$base/api/file?k=$k&path=${TestEnv.TEST_DIR}/$name")
        assertEquals(200, dl)
        assertEquals("Depuis le navigateur", content)
    }
}
