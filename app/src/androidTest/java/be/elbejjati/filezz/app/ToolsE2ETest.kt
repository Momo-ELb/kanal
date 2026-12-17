package be.elbejjati.filezz.app

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.AfterClass
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.random.Random

/**
 * Outils de l'accueil sur un vrai stockage : analyse (gros fichier repéré), doublons (copie supprimée,
 * original gardé), nettoyage (fichier vide, dossier vide et journal retirés, .nomedia gardé).
 */
@RunWith(AndroidJUnit4::class)
class ToolsE2ETest {

    companion object {
        @JvmStatic @BeforeClass fun grant() {
            TestEnv.grantPermissions()
        }

        @JvmStatic @AfterClass fun cleanup() {
            TestEnv.testRoot.deleteRecursively()
        }
    }

    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val dir: File get() = TestEnv.testRoot

    @Before fun home() {
        TestEnv.freshTestDir()
        compose.waitForText("Catégories")
    }

    private fun openTool(name: String) {
        compose.onNode(clickable(name)).performScrollTo().performClick()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    @Test fun analyseRepereLeGrosFichier() {
        // 24 Mo : de loin le plus gros fichier de l'émulateur de test.
        File(dir, "Gros").mkdirs()
        File(dir, "Gros/video-chantier.mp4").outputStream().use { out ->
            val chunk = Random(1).nextBytes(1024 * 1024)
            repeat(24) { out.write(chunk) }
        }
        openTool("Analyse")
        compose.waitForText("Analyse du stockage")
        compose.waitForText("Plus gros fichiers", timeout = 60_000)
        compose.waitForText("video-chantier.mp4")
        compose.waitForText(TestEnv.TEST_DIR) // parmi les dossiers les plus lourds
        compose.onNode(hasContentDescription("Répartition", substring = true)).assertExists()
        back()
        compose.waitForText("Catégories")
    }

    @Test fun doublonsSupprimeLaCopieEtGardeLOriginal() {
        val data = Random(2).nextBytes(300_000)
        val original = File(dir, "Doublons/photo-toiture.jpg").apply { parentFile!!.mkdirs(); writeBytes(data); setLastModified(1_600_000_000_000) }
        val copie = File(dir, "Doublons/Envoyés/photo-toiture-copie.jpg").apply { parentFile!!.mkdirs(); writeBytes(data) }

        openTool("Doublons")
        compose.waitForText("récupérables", timeout = 60_000)
        compose.waitForText("Garder : le plus ancien")
        compose.waitForText("Gardé", substring = false)
        compose.onNode(clickable("Supprimer")).performClick()
        compose.onNode(dialogButton("Supprimer")).performClick()
        compose.waitUntil(15_000) { !copie.exists() }
        assertTrue("l'original reste", original.exists())
        back()
        compose.waitForText("Catégories")
    }

    @Test fun nettoyageRetireCeQuiEstCoche() {
        val clean = File(dir, "Nettoyage").apply { mkdirs() }
        val vide = File(clean, "vide.txt").apply { writeBytes(ByteArray(0)) }
        val nomedia = File(clean, ".nomedia").apply { writeBytes(ByteArray(0)) }
        val dossierVide = File(clean, "Dossier vide").apply { mkdirs() }
        val log = File(clean, "export.log").apply { writeText("journal de l'export") }

        openTool("Nettoyage")
        compose.waitForText("Ce que Filezz peut retirer", timeout = 60_000)
        compose.waitForText("Fichiers vides")
        compose.waitForText("Dossiers vides")
        // Les journaux ne sont pas cochés par défaut : on les coche.
        compose.onNode(hasContentDescription("Journaux et temporaires") and hasClickAction()).performScrollTo().performClick()
        compose.onNode(hasText("Nettoyer", substring = true) and hasClickAction()).performClick()
        compose.onNode(dialogButton("Nettoyer")).performClick()
        compose.waitUntil(15_000) { !vide.exists() && !dossierVide.exists() && !log.exists() }
        assertTrue(".nomedia est gardé", nomedia.exists())
        assertFalse(dossierVide.exists())
        back()
        compose.waitForText("Catégories")
    }
}
