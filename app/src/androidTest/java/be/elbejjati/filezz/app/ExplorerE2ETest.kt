package be.elbejjati.filezz.app

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import be.elbejjati.filezz.app.data.Prefs
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Parcours de bout en bout dans l'explorateur, sur l'app réelle et un vrai stockage :
 * naviguer, créer, renommer, copier-coller, déplacer, supprimer, changer d'affichage, rechercher.
 */
@RunWith(AndroidJUnit4::class)
class ExplorerE2ETest {

    companion object {
        @JvmStatic @BeforeClass fun grant() {
            TestEnv.grantPermissions()
            TestEnv.freshTestDir()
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

    private fun longPress(name: String) {
        compose.onNodeWithText(name).performTouchInput { longClick() }
        compose.waitForText("sélectionné", substring = true)
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    @Test fun accueilEtContenuDuDossier() {
        compose.onNodeWithText("Cible").assertExists()
        compose.onNodeWithText("b.txt").assertExists()
        compose.onNodeWithText("3 éléments").assertExists()
        // Retour à l'accueil depuis le fil d'Ariane puis l'onglet
        back()
        back()
        compose.waitForText("Catégories")
    }

    @Test fun creerUnDossier() {
        compose.onNodeWithContentDescription("Nouveau dossier").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Projet Toiture")
        compose.onNode(dialogButton("Créer")).performClick()
        compose.waitUntil(5_000) { File(dir, "Projet Toiture").isDirectory }
        compose.waitForText("Projet Toiture")
    }

    @Test fun renommerUnFichier() {
        longPress("b.txt")
        compose.onNode(clickable("Plus")).performClick()
        compose.onNode(clickable("Renommer")).performClick()
        compose.onNode(hasSetTextAction()).performTextClearance()
        compose.onNode(hasSetTextAction()).performTextInput("facture-2026.txt")
        compose.onNode(dialogButton("Renommer")).performClick()
        compose.waitUntil(5_000) { File(dir, "facture-2026.txt").exists() }
        assertFalse(File(dir, "b.txt").exists())
        assertEquals("Fichier B", File(dir, "facture-2026.txt").readText())
        compose.waitForText("facture-2026.txt")
    }

    @Test fun copierCollerDansUnSousDossier() {
        longPress("a.txt")
        compose.onNode(clickable("Copier")).performClick()
        compose.waitForText("1 élément copié")
        compose.onNodeWithText("Cible").performClick()
        compose.waitForText("Ce dossier est vide")
        compose.onNode(clickable("Coller ici")).performClick()
        compose.waitUntil(10_000) { File(dir, "Cible/a.txt").exists() }
        assertEquals("Bonjour de Filezz", File(dir, "Cible/a.txt").readText())
        assertTrue("l'original reste", File(dir, "a.txt").exists())
        compose.waitForText("a.txt")
    }

    @Test fun deplacerPuisSupprimer() {
        longPress("a.txt")
        compose.onNode(clickable("Déplacer")).performClick()
        compose.waitForText("1 élément à déplacer")
        compose.onNodeWithText("Cible").performClick()
        compose.onNode(clickable("Déplacer ici")).performClick()
        compose.waitUntil(10_000) { File(dir, "Cible/a.txt").exists() && !File(dir, "a.txt").exists() }

        // Suppression avec confirmation
        compose.waitForText("a.txt")
        longPress("a.txt")
        compose.onNode(clickable("Supprimer")).performClick()
        compose.onNode(dialogButton("Mettre à la corbeille")).performClick()
        compose.waitUntil(5_000) { !File(dir, "Cible/a.txt").exists() }
        compose.waitForText("Ce dossier est vide")
    }

    @Test fun selectionMultipleEtToutSelectionner() {
        longPress("a.txt")
        compose.onNodeWithText("b.txt").performClick()
        compose.waitForText("2 sélectionnés")
        compose.onNodeWithContentDescription("Tout sélectionner").performClick()
        compose.waitForText("3 sélectionnés")
        compose.onNodeWithContentDescription("Quitter la sélection").performClick()
        compose.waitForNoText("3 sélectionnés")
    }

    @Test fun grilleEtTri() {
        compose.onNodeWithContentDescription("Grille").performClick()
        compose.onNodeWithText("a.txt").assertExists()
        compose.onNodeWithText("Cible").assertExists()
        compose.onNodeWithContentDescription("Liste").performClick()
        compose.onNode(hasText("Nom", substring = true) and hasText("A → Z", substring = true)).performClick()
        compose.onNode(clickable("Taille")).performClick()
        compose.waitForText("Taille", substring = true)
        compose.onNodeWithText("b.txt").assertExists()
    }

    @Test fun rechercherDansLesSousDossiers() {
        File(dir, "Cible/devis-toiture.pdf").writeText("pdf")
        compose.onNode(hasContentDescription("Rechercher")).performClick()
        compose.onNode(hasSetTextAction()).performTextInput("devis")
        compose.waitForText("devis-toiture.pdf")
        compose.onNodeWithContentDescription("Fermer la recherche").performClick()
        compose.waitForText("a.txt")
    }

    @Test fun actionsDepuisLeMenuDUnFichier() {
        compose.onNodeWithContentDescription("Options pour a.txt").performClick()
        compose.waitForText("Détails")
        compose.onNode(clickable("Détails")).performClick()
        compose.waitForText("Emplacement")
        compose.onNode(dialogButton("Fermer")).performClick()
        compose.waitForNoText("Emplacement")
    }
}
