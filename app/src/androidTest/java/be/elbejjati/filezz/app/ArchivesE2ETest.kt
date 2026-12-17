package be.elbejjati.filezz.app

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import be.elbejjati.filezz.app.data.Archives
import be.elbejjati.filezz.app.data.Prefs
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Archives de bout en bout : compresser une sélection en ZIP, parcourir l'archive comme un dossier,
 * « Extraire ici », extraire un seul fichier par le presse-papiers, archive protégée par mot de passe.
 */
@RunWith(AndroidJUnit4::class)
class ArchivesE2ETest {

    companion object {
        @JvmStatic @BeforeClass fun grant() {
            TestEnv.grantPermissions()
            TestEnv.freshTestDir() // avant le lancement de l'activité, comme un dossier déjà présent sur le téléphone
            Prefs(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext).apply {
                grid = false
                showHidden = false
                foldersFirst = true
                sortBy = be.elbejjati.filezz.app.data.SortBy.NAME
                sortAsc = true
            }
        }

        @JvmStatic @AfterClass fun cleanup() {
            TestEnv.testRoot.deleteRecursively()
        }
    }

    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val dir: File get() = TestEnv.testRoot

    @Before fun openTestFolder() {
        TestEnv.freshTestDir()
        compose.waitForText("Catégories")
        compose.onNode(clickable("Fichiers")).performClick()
        compose.waitForText(TestEnv.TEST_DIR)
        compose.onNodeWithText(TestEnv.TEST_DIR).performClick()
        compose.waitForText("a.txt")
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    /** Sélectionne [names] puis ouvre « Compresser » dans le menu « Plus ». */
    private fun compress(vararg names: String) {
        compose.onNodeWithText(names.first()).performTouchInput { longClick() }
        compose.waitForText("sélectionné", substring = true)
        names.drop(1).forEach { compose.onNodeWithText(it).performClick() }
        compose.onNode(clickable("Plus")).performClick()
        compose.onNode(clickable("Compresser")).performClick()
        compose.waitForText("Nom de l’archive")
    }

    private fun archiveName(name: String) {
        val field = hasSetTextAction() and hasText("Nom de l’archive")
        compose.onNode(field).performTextClearance()
        compose.onNode(field).performTextInput(name)
    }

    @Test fun compresserParcourirEtExtraireIci() {
        compress("a.txt", "b.txt")
        compose.waitForText("Compresser 2 éléments")
        archiveName("lot")
        compose.onNode(clickable("Compresser")).performClick()
        val zip = File(dir, "lot.zip")
        compose.waitUntil(15_000) { zip.exists() && runCatching { Archives.list(zip).size == 2 }.getOrDefault(false) }
        compose.waitForText("lot.zip")

        // Parcourir l'archive comme un dossier
        compose.onNodeWithText("lot.zip").performClick()
        compose.waitForText("Archive en lecture seule")
        compose.waitForText("a.txt")
        compose.onNodeWithText("b.txt").assertExists()

        compose.onNode(clickable("Extraire ici")).performClick()
        compose.waitUntil(15_000) { File(dir, "lot/a.txt").exists() && File(dir, "lot/b.txt").exists() }
        assertEquals("Bonjour de Filezz", File(dir, "lot/a.txt").readText())
        assertEquals("Fichier B", File(dir, "lot/b.txt").readText())
    }

    @Test fun extraireUnFichierDansUnAutreDossier() {
        compress("b.txt")
        archiveName("seul")
        compose.onNode(clickable("Compresser")).performClick()
        val zip = File(dir, "seul.zip")
        compose.waitUntil(15_000) { zip.exists() && runCatching { Archives.list(zip).isNotEmpty() }.getOrDefault(false) }
        compose.waitForText("seul.zip")
        compose.onNodeWithText("seul.zip").performClick()
        compose.waitForText("Archive en lecture seule")

        // Sélection dans l'archive → « Extraire » met le fichier dans le presse-papiers
        compose.onNodeWithText("b.txt").performTouchInput { longClick() }
        compose.waitForText("sélectionné", substring = true)
        compose.onNode(clickable("Extraire")).performClick()
        compose.waitForText("à extraire", substring = true)

        // Retour au dossier, puis dans « Cible »
        back()
        compose.waitForText("Cible")
        compose.onNodeWithText("Cible").performClick()
        compose.waitForText("Ce dossier est vide")
        compose.onNode(clickable("Extraire ici")).performClick()
        compose.waitUntil(15_000) { File(dir, "Cible/b.txt").exists() }
        assertEquals("Fichier B", File(dir, "Cible/b.txt").readText())
    }

    @Test fun archiveProtegeeParMotDePasse() {
        compress("a.txt")
        archiveName("secret")
        compose.onNode(isToggleable()).performClick()
        compose.onNode(hasSetTextAction() and hasText("Mot de passe de l’archive")).performTextInput("Toit-2026")
        compose.onNode(clickable("Compresser")).performClick()
        val zip = File(dir, "secret.zip")
        compose.waitUntil(15_000) { zip.exists() && Archives.isEncrypted(zip) }
        compose.waitForText("secret.zip")

        compose.onNodeWithText("secret.zip").performClick()
        compose.waitForText("Archive en lecture seule")
        compose.onNode(clickable("Extraire ici")).performClick()

        // Mauvais mot de passe, puis le bon
        compose.waitForText("Archive protégée")
        compose.onNode(hasSetTextAction() and hasText("Mot de passe")).performTextInput("mauvais")
        compose.onNode(dialogButton("Déverrouiller")).performClick()
        compose.waitForText("Mot de passe incorrect, réessaie.")
        val field = hasSetTextAction() and hasText("Mot de passe")
        compose.onNode(field).performTextClearance()
        compose.onNode(field).performTextInput("Toit-2026")
        compose.onNode(dialogButton("Déverrouiller")).performClick()

        compose.waitUntil(15_000) { File(dir, "secret/a.txt").exists() }
        assertEquals("Bonjour de Filezz", File(dir, "secret/a.txt").readText())
        assertTrue("pas de dossier « secret (2) » laissé par l'essai raté", !File(dir, "secret (2)").exists())
    }
}
