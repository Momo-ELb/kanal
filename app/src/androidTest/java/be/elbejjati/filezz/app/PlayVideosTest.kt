package be.elbejjati.filezz.app

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import be.elbejjati.filezz.app.server.ServerState
import be.elbejjati.filezz.app.server.TransferService
import be.elbejjati.filezz.app.util.tr
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Vidéos des déclarations Google Play (workflow `play-videos.yml`, argument `video`) : `adb shell screenrecord` filme
 * l'écran pendant que ce test déroule la fonction lentement. La langue (anglais) et les fichiers de démonstration
 * viennent de `StoreShotsSetup`. Ignoré par les tests E2E ordinaires (argument absent).
 * - `apps` : QUERY_ALL_PACKAGES — gestionnaire d'apps, liste des apps installées, extraction d'un APK.
 * - `install` : REQUEST_INSTALL_PACKAGES — ouvrir un APK depuis l'explorateur, l'installeur d'Android demande l'accord.
 * - `server` : FOREGROUND_SERVICE_SPECIAL_USE — serveur de fichiers local, notification permanente, arrêt.
 */
@RunWith(AndroidJUnit4::class)
class PlayVideosTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val video: String? get() = InstrumentationRegistry.getArguments().getString("video")
    private val device: UiDevice get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before fun setUp() {
        assumeTrue("Vidéos Google Play : argument « video » absent", video != null)
        compose.waitForText(tr("Catégories"), timeout = 30_000)
        pause(2_500)
    }

    @After fun tearDown() {
        if (ServerState.ui.value.running) TransferService.stop(ctx)
    }

    @Test fun record() {
        when (video) {
            "apps" -> apps()
            "install" -> install()
            "server" -> server()
            else -> error("Vidéo inconnue : $video")
        }
    }

    private fun pause(ms: Long = 1_800) {
        compose.waitForIdle()
        Thread.sleep(ms)
    }

    /** Touche le premier élément cliquable qui porte ce texte, après l'avoir fait défiler à l'écran si besoin. */
    private fun tap(text: String, substring: Boolean = false) {
        val m = hasText(text, substring = substring) and hasClickAction()
        compose.waitUntil(20_000) { compose.onAllNodes(m).fetchSemanticsNodes().isNotEmpty() }
        val node = compose.onAllNodes(m).onFirst()
        runCatching { node.performScrollTo() }
        pause(700)
        node.performClick()
        pause()
    }

    private fun has(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun apps() {
        tap(tr("Apps"))
        compose.waitUntil(20_000) { compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().size > 8 }
        pause(3_000)
        // Faire défiler la liste des apps installées, puis revenir en haut.
        repeat(2) { compose.onRoot().performTouchInput { swipeUp(durationMillis = 900) }; pause(1_500) }
        repeat(2) { compose.onRoot().performTouchInput { swipeDown(durationMillis = 900) }; pause(1_000) }
        compose.onAllNodes(hasContentDescription(tr("Rechercher une app"))).onFirst().performClick()
        pause(900)
        compose.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Filezz")
        pause(1_500)
        val row = hasText("Filezz") and hasClickAction() and !hasSetTextAction()
        compose.waitUntil(10_000) { compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(row).onFirst().performClick()
        pause(3_000)
        tap(tr("Extraire l’APK"))
        pause(4_000)
    }

    private fun install() {
        tap(tr("Fichiers"))
        if (!has("Download")) tap(tr("Interne"))
        tap("Download")
        pause(1_500)
        tap("Filezz-1.0.0.apk")
        // L'installeur d'Android (hors de Filezz) demande l'accord de l'utilisateur : on le montre, puis on annule.
        device.wait(Until.hasObject(By.textStartsWith("Cancel")), 15_000)
        Thread.sleep(5_000)
        val cancel = device.findObject(By.text("Cancel")) ?: device.findObject(By.text("CANCEL"))
        if (cancel != null) cancel.click() else device.pressBack()
        Thread.sleep(2_500)
    }

    private fun server() {
        tap(tr("Transfert"))
        pause(1_500)
        tap(tr("Démarrer le serveur"))
        compose.waitUntil(20_000) { ServerState.ui.value.running }
        compose.waitForText(":2121", timeout = 20_000, substring = true)
        pause(3_500)
        // Le serveur continue quand on quitte Filezz : la notification permanente le montre et permet de l'arrêter.
        device.pressHome()
        Thread.sleep(2_500)
        device.openNotification()
        device.wait(Until.hasObject(By.text(tr("Serveur Filezz actif"))), 10_000)
        Thread.sleep(4_000)
        val stop = device.wait(Until.findObject(By.text(tr("Arrêter"))), 5_000)
            ?: device.findObject(By.text(tr("Arrêter").uppercase()))
        stop?.click()
        val t0 = System.currentTimeMillis()
        while (ServerState.ui.value.running && System.currentTimeMillis() - t0 < 10_000) Thread.sleep(200)
        Thread.sleep(2_500)
        device.pressBack()
        Thread.sleep(1_500)
    }
}
