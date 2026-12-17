package be.elbejjati.filezz.app

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.data.SmbRepo
import be.elbejjati.filezz.app.data.SmbServer
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Partage SMB de bout en bout : ajouter un serveur Samba depuis l'écran Réseau, tester, enregistrer,
 * parcourir le partage, envoyer un fichier du téléphone, le rapatrier dans un autre dossier, retirer le serveur.
 * En CI, Samba tourne sur le runner (`.github/scripts/samba.sh`), vu par l'émulateur en 10.0.2.2.
 */
@RunWith(AndroidJUnit4::class)
class SmbE2ETest {

    companion object {
        private val host: String? = InstrumentationRegistry.getArguments().getString("smbHost")?.takeIf { it.isNotBlank() }

        @JvmStatic @BeforeClass fun grant() {
            TestEnv.grantPermissions()
            TestEnv.freshTestDir() // avant le lancement de l'activité, comme un dossier déjà présent sur le téléphone
        }

        @JvmStatic @AfterClass fun cleanup() {
            TestEnv.testRoot.deleteRecursively()
        }
    }

    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val dir: File get() = TestEnv.testRoot
    private val prefs get() = Prefs(InstrumentationRegistry.getInstrumentation().targetContext)
    private val probe get() = SmbServer(id = "e2e-probe", label = "probe", host = host!!, user = "filezz", password = "filezz-smb")

    @Before fun setUp() {
        assumeTrue("Argument smbHost absent : pas de serveur Samba", host != null)
        TestEnv.freshTestDir()
        prefs.smbServers = emptyList()
        runCatching { SmbRepo.delete(probe, "partage/a.txt", isDir = false) }
        compose.waitForText("Catégories")
    }

    @After fun tearDown() {
        if (host != null) {
            runCatching { SmbRepo.delete(probe, "partage/a.txt", isDir = false) }
            SmbRepo.forget(probe.id)
            prefs.smbServers = emptyList()
        }
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun field(label: String) = hasSetTextAction() and hasText(label)

    @Test fun ajouterUnServeurEnvoyerEtRecevoir() {
        // 1) Copier a.txt depuis le téléphone
        compose.onNode(clickable("Fichiers")).performClick()
        compose.waitForText(TestEnv.TEST_DIR)
        compose.onNodeWithText(TestEnv.TEST_DIR).performClick()
        compose.waitForText("a.txt")
        compose.onNodeWithText("a.txt").performTouchInput { longClick() }
        compose.waitForText("sélectionné", substring = true)
        compose.onNode(clickable("Copier")).performClick()
        compose.waitForText("1 élément copié")

        // 2) Accueil → Réseau → ajouter le serveur à la main
        compose.onNode(clickable("Accueil")).performClick()
        compose.waitForText("Catégories")
        compose.onNode(clickable("Connexions")).performScrollTo().performClick()
        compose.waitForText("Trouvés sur le Wi-Fi")
        compose.onNode(clickable("Ajouter une connexion")).performScrollTo().performClick()
        compose.waitForText("Tester")
        compose.onNode(field("Adresse")).performTextInput(host!!)
        compose.onNode(field("Nom affiché")).performTextInput("Samba CI")
        compose.onNode(field("Utilisateur")).performTextInput("filezz")
        compose.onNode(field("Mot de passe")).performTextInput("filezz-smb")
        compose.onNode(clickable("Tester")).performClick()
        compose.waitForText("Connexion réussie", timeout = 30_000, substring = true)
        compose.onNode(clickable("Enregistrer")).performClick()
        compose.waitForText("Samba CI")
        compose.waitForText("1 partage", timeout = 30_000)
        assertEquals(listOf("Samba CI"), prefs.smbServers.map { it.label })

        // 3) Ouvrir le serveur, puis le partage, et coller
        compose.onNode(hasText("Samba CI") and hasClickAction()).performClick()
        compose.waitForText("partage", timeout = 30_000)
        compose.onNode(hasText("partage") and hasClickAction()).performClick()
        compose.waitForText("Coller ici")
        compose.onNode(clickable("Coller ici")).performClick()
        compose.waitUntil(30_000) { runCatching { SmbRepo.exists(probe, "partage/a.txt") }.getOrDefault(false) }
        compose.waitForText("a.txt", timeout = 15_000)
        assertEquals("Bonjour de Filezz", SmbRepo.openRead(probe, "partage/a.txt").use { it.readBytes().toString(Charsets.UTF_8) })

        // 4) Copier depuis le partage vers « Cible » sur le téléphone
        compose.onNodeWithText("a.txt").performTouchInput { longClick() }
        compose.waitForText("sélectionné", substring = true)
        compose.onNode(clickable("Copier")).performClick()
        compose.waitForText("1 élément copié")
        compose.onNode(clickable("Accueil")).performClick()
        compose.waitForText("Catégories")
        compose.onNode(hasText("Stockage interne") and hasClickAction()).performClick()
        compose.waitForText(TestEnv.TEST_DIR)
        compose.onNodeWithText(TestEnv.TEST_DIR).performClick()
        compose.waitForText("Cible")
        compose.onNodeWithText("Cible").performClick()
        compose.waitForText("Ce dossier est vide")
        compose.onNode(clickable("Coller ici")).performClick()
        compose.waitUntil(30_000) { File(dir, "Cible/a.txt").exists() && File(dir, "Cible/a.txt").length() > 0 }
        assertEquals("Bonjour de Filezz", File(dir, "Cible/a.txt").readText())

        // 5) Retirer le serveur
        compose.onNode(clickable("Accueil")).performClick()
        compose.waitForText("Catégories")
        compose.onNode(clickable("Connexions")).performScrollTo().performClick()
        compose.waitForText("Samba CI")
        compose.onNode(hasContentDescription("Modifier Samba CI")).performClick()
        compose.waitForText("Modifier la connexion")
        compose.onNode(clickable("Retirer cette connexion")).performScrollTo().performClick()
        compose.waitUntil(10_000) { prefs.smbServers.isEmpty() }
        compose.waitForText("Trouvés sur le Wi-Fi") // formulaire fermé, retour à la liste
        back()
        compose.waitForText("Catégories")
    }

    @Test fun mauvaisMotDePasseAfficheUneErreur() {
        compose.onNode(clickable("Connexions")).performScrollTo().performClick()
        compose.waitForText("Trouvés sur le Wi-Fi")
        compose.onNode(clickable("Ajouter une connexion")).performScrollTo().performClick()
        compose.onNode(field("Adresse")).performTextInput(host!!)
        compose.onNode(field("Utilisateur")).performTextInput("filezz")
        compose.onNode(field("Mot de passe")).performTextInput("faux")
        compose.onNode(clickable("Tester")).performClick()
        compose.waitForText("Utilisateur ou mot de passe refusé", timeout = 30_000)
        back() // ferme le formulaire
        compose.waitForText("Trouvés sur le Wi-Fi")
        assertEquals(0, prefs.smbServers.size)
    }
}
