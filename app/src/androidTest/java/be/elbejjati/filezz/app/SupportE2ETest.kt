package be.elbejjati.filezz.app

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * « Soutenir Filezz » de bout en bout : Accueil › Réglages › Soutenir Filezz, page des dons, retour.
 * L'émulateur n'a pas de compte Google Play : la page doit le dire au lieu de rester en chargement.
 */
@RunWith(AndroidJUnit4::class)
class SupportE2ETest {

    companion object {
        @JvmStatic @BeforeClass fun setUpClass() = TestEnv.grantPermissions()
    }

    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Before fun setUp() = compose.waitForText("Catégories")

    @Test fun pageDeSoutienDepuisLesReglages() {
        compose.onNode(hasContentDescription("Réglages")).performClick()
        compose.waitForText("Soutenir Filezz")
        compose.onNodeWithText("Un don facultatif pour le développement").assertExists()
        compose.onNode(clickable("Soutenir Filezz")).performScrollTo().performClick()

        compose.waitForText("tout est déjà inclus", substring = true)
        compose.waitForText("Les dons passent par Google Play", timeout = 20_000, substring = true)
        compose.onNodeWithText("Filezz ne reçoit aucune donnée de paiement", substring = true).assertExists()

        compose.onNode(hasContentDescription("Retour")).performClick()
        compose.waitForText("Catégories")
    }
}
