package be.elbejjati.filezz.app

import android.os.Environment
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.FileInputStream

/** Préparation commune des tests E2E : autorisations accordées par le shell, dossier de test, réglages. */
object TestEnv {
    const val PKG = "be.elbejjati.filezz.app"
    const val TEST_DIR = "0-FilezzTest"

    val testRoot: File get() = File(Environment.getExternalStorageDirectory(), TEST_DIR)

    fun shell(cmd: String): String {
        val pfd: ParcelFileDescriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)
        return FileInputStream(pfd.fileDescriptor).use { it.readBytes().toString(Charsets.UTF_8) }.also { pfd.close() }
    }

    /** « Accès à tous les fichiers » et notifications, comme si l'utilisateur les avait acceptés. */
    fun grantPermissions() {
        // Les tests trouvent les éléments par leurs textes français : Filezz tourne en français quelle que soit la langue de l'émulateur.
        be.elbejjati.filezz.app.data.Prefs(InstrumentationRegistry.getInstrumentation().targetContext).language = "fr"
        shell("appops set --user 0 $PKG MANAGE_EXTERNAL_STORAGE allow")
        shell("pm grant $PKG android.permission.POST_NOTIFICATIONS")
        shell("pm grant $PKG android.permission.READ_EXTERNAL_STORAGE")
        shell("pm grant $PKG android.permission.WRITE_EXTERNAL_STORAGE")
        // Laisse le temps à MediaProvider de prendre en compte l'autorisation.
        repeat(20) {
            if (Environment.isExternalStorageManager()) return
            Thread.sleep(250)
        }
    }

    /** Dossier de test neuf : /sdcard/0-FilezzTest avec deux fichiers et un sous-dossier. */
    fun freshTestDir(): File {
        testRoot.deleteRecursively()
        testRoot.mkdirs()
        File(testRoot, "a.txt").writeText("Bonjour de Filezz")
        File(testRoot, "b.txt").writeText("Fichier B")
        File(testRoot, "Cible").mkdirs()
        return testRoot
    }
}

/** Le bouton d'une boîte de dialogue (et pas un texte ailleurs à l'écran). */
fun dialogButton(text: String): SemanticsMatcher = hasText(text) and hasClickAction() and hasAnyAncestor(isDialog())

/** Un élément cliquable portant exactement ce texte. */
fun clickable(text: String): SemanticsMatcher = hasText(text) and hasClickAction()

fun ComposeTestRule.waitForText(text: String, timeout: Long = 10_000, substring: Boolean = false) {
    waitUntil(timeout) {
        onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()
    }
}

fun ComposeTestRule.waitForNoText(text: String, timeout: Long = 10_000) {
    waitUntil(timeout) { onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }
}
