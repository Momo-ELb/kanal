package be.elbejjati.filezz.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Environment
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.util.DeviceTrash
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.DataOutputStream
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/**
 * Phase 3, lot 1, de bout en bout : corbeille (mettre, restaurer, supprimer définitivement, vider),
 * renommage en masse, favoris, visionneuses (texte, images, PDF, audio) et gestionnaire d'apps.
 */
@RunWith(AndroidJUnit4::class)
class Lot31E2ETest {

    companion object {
        private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext

        @JvmStatic @BeforeClass fun setUpClass() {
            TestEnv.grantPermissions()
            TestEnv.freshTestDir()
            Prefs(ctx).apply {
                grid = false
                showHidden = false
                foldersFirst = true
                sortBy = be.elbejjati.filezz.app.data.SortBy.NAME
                sortAsc = true
                favorites = emptyList()
            }
        }

        @JvmStatic @AfterClass fun cleanup() {
            TestEnv.testRoot.deleteRecursively()
            runCatching { DeviceTrash.get(ctx).empty() }
            Prefs(ctx).favorites = emptyList()
        }
    }

    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val dir: File get() = TestEnv.testRoot
    private val trash get() = DeviceTrash.get(ctx)

    @Before fun home() {
        TestEnv.freshTestDir()
        trash.empty()
        compose.waitForText("Catégories")
    }

    private fun openTestFolder() {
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

    private fun openTool(name: String) {
        compose.onNode(clickable(name)).performScrollTo().performClick()
    }

    // --- Corbeille ------------------------------------------------------------------------------

    @Test fun corbeilleMettrePuisRestaurer() {
        openTestFolder()
        longPress("a.txt")
        compose.onNode(clickable("Supprimer")).performClick()
        compose.waitForText("Mettre « a.txt » à la corbeille ?")
        compose.onNode(dialogButton("Mettre à la corbeille")).performClick()
        compose.waitUntil(10_000) { !File(dir, "a.txt").exists() && trash.list().any { it.name == "a.txt" } }

        compose.onNode(clickable("Accueil")).performClick()
        compose.waitForText("Catégories")
        openTool("Corbeille")
        compose.waitForText("30 jours", substring = true)
        compose.waitForText("a.txt")
        compose.onNode(hasContentDescription("Restaurer a.txt") and hasClickAction()).performClick()
        compose.waitUntil(10_000) { File(dir, "a.txt").exists() }
        assertEquals("Bonjour de Filezz", File(dir, "a.txt").readText())
        compose.waitForText("La corbeille est vide")
        back()
        compose.waitForText("Catégories")
    }

    @Test fun corbeilleSupprimerDefinitivement() {
        openTestFolder()
        longPress("b.txt")
        compose.onNode(clickable("Supprimer")).performClick()
        compose.onNode(isToggleable() and hasAnyAncestor(isDialog())).performClick()
        compose.waitForText("Supprimer « b.txt » ?")
        compose.onNode(dialogButton("Supprimer")).performClick()
        compose.waitUntil(10_000) { !File(dir, "b.txt").exists() }
        assertTrue("rien dans la corbeille", trash.list().none { it.name == "b.txt" })
    }

    @Test fun corbeilleVider() {
        trash.moveToTrash(listOf(File(dir, "a.txt"), File(dir, "b.txt")))
        val stored = trash.list().map { it.stored }
        assertEquals(2, stored.size)
        openTool("Corbeille")
        compose.waitForText("2 éléments", substring = true)
        compose.onNode(clickable("Vider")).performClick()
        compose.onNode(dialogButton("Vider")).performClick()
        compose.waitUntil(10_000) { trash.list().isEmpty() }
        assertTrue(stored.none { it.exists() })
        compose.waitForText("La corbeille est vide")
    }

    // --- Renommage en masse ---------------------------------------------------------------------

    @Test fun renommageEnMasse() {
        val photos = File(dir, "Photos").apply { mkdirs() }
        (1..3).forEach { File(photos, "IMG_000$it.jpg").writeBytes(ByteArray(100 * it)) }
        openTestFolder()
        compose.onNodeWithText("Photos").performClick()
        compose.waitForText("IMG_0001.jpg")
        longPress("IMG_0001.jpg")
        compose.onNodeWithContentDescription("Tout sélectionner").performClick()
        compose.waitForText("3 sélectionnés")
        compose.onNode(clickable("Plus")).performClick()
        compose.onNode(clickable("Renommer en masse")).performClick()
        compose.waitForText("Renommer 3 photos")
        val field = hasSetTextAction() and hasText("Nouveau nom")
        compose.onNode(field).performTextClearance()
        compose.onNode(field).performTextInput("Toiture-{n}")
        compose.onNode(field).performImeAction() // ferme le clavier : l'aperçu redevient visible
        compose.waitForText("Toiture-01.jpg")
        compose.waitForText("Aucun conflit")
        compose.onNode(clickable("Renommer 3 fichiers")).performClick()
        compose.waitUntil(10_000) { File(photos, "Toiture-03.jpg").exists() }
        assertEquals(setOf("Toiture-01.jpg", "Toiture-02.jpg", "Toiture-03.jpg"), photos.list()!!.toSet())
        assertEquals(200L, File(photos, "Toiture-02.jpg").length())
        compose.waitForText("Toiture-02.jpg")
    }

    // --- Favoris --------------------------------------------------------------------------------

    @Test fun epinglerUnDossierSurLAccueil() {
        openTestFolder()
        compose.onNodeWithContentDescription("Options pour Cible").performClick()
        compose.onNode(clickable("Épingler sur l’accueil")).performClick()
        compose.waitUntil(5_000) { Prefs(ctx).favorites.contains(File(dir, "Cible").absolutePath) }
        compose.onNode(clickable("Accueil")).performClick()
        compose.waitForText("Favoris")
        compose.onNode(hasText("Cible") and hasClickAction()).performScrollTo().performClick()
        compose.waitForText("Ce dossier est vide")

        compose.onNode(clickable("Accueil")).performClick()
        compose.waitForText("Favoris")
        compose.onNode(hasText("Cible") and hasClickAction()).performScrollTo().performTouchInput { longClick() }
        compose.onNode(clickable("Retirer des favoris")).performClick()
        compose.waitForNoText("Favoris")
        assertTrue(Prefs(ctx).favorites.isEmpty())
    }

    // --- Visionneuses ---------------------------------------------------------------------------

    @Test fun editeurDeTexte() {
        openTestFolder()
        compose.onNodeWithText("a.txt").performClick()
        compose.waitForText("Enregistrer")
        compose.waitForText("UTF-8", substring = true)
        compose.onNode(hasSetTextAction()).performTextInput("Note : ")
        compose.waitForText("Modifié", substring = true)
        compose.onNode(clickable("Enregistrer")).performClick()
        compose.waitUntil(5_000) { File(dir, "a.txt").readText().let { it.contains("Note : ") && it.contains("Bonjour de Filezz") } }
        // L'éditeur ne se croit « enregistré » qu'après le retour de l'écriture : sinon Retour demande confirmation.
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Modifié", substring = true)).fetchSemanticsNodes().isEmpty() }
        back()
        compose.waitForText("b.txt")
    }

    @Test fun visionneuseDImages() {
        val images = File(dir, "Images").apply { mkdirs() }
        listOf(Color.BLUE, Color.rgb(242, 107, 29)).forEachIndexed { i, c ->
            val bmp = Bitmap.createBitmap(320, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(c) }
            File(images, "photo-${i + 1}.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        openTestFolder()
        compose.onNodeWithText("Images").performClick()
        compose.waitForText("photo-1.png")
        compose.onNodeWithText("photo-1.png").performClick()
        compose.waitForText("1 sur 2", substring = true)
        compose.onNode(hasContentDescription("photo-1.png")).performTouchInput { swipeLeft() }
        compose.waitForText("2 sur 2", substring = true)
        compose.onNode(hasContentDescription("Diaporama")).assertExists()
        back()
        compose.waitForText("photo-2.png")
    }

    @Test fun lecteurPdf() {
        val pdf = PdfDocument()
        repeat(2) { i ->
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
            page.canvas.drawText("Page ${i + 1} du devis", 72f, 72f, Paint().apply { textSize = 24f })
            pdf.finishPage(page)
        }
        File(dir, "devis.pdf").outputStream().use { pdf.writeTo(it) }
        pdf.close()
        openTestFolder()
        compose.onNodeWithText("devis.pdf").performClick()
        compose.waitForText("PDF · 2 pages", substring = true)
        compose.waitForText("Page 1 sur 2")
        compose.onNode(hasContentDescription("Page 1")).assertExists()
        compose.onNode(hasContentDescription("Zoomer") and hasClickAction()).performClick()
        back()
        compose.waitForText("devis.pdf")
    }

    @Test fun lecteurAudio() {
        writeWav(File(dir, "reunion.wav"), seconds = 2)
        openTestFolder()
        compose.onNodeWithText("reunion.wav").performClick()
        compose.waitForText("Lecture")
        compose.waitForText("reunion.wav")
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasContentDescription("Pause") or hasContentDescription("Lecture")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(hasContentDescription("Avancer de 10 secondes")).assertExists()
        back()
        compose.waitForText("reunion.wav")
    }

    // --- Apps -----------------------------------------------------------------------------------

    @Test fun extraireLApkDeFilezz() {
        val out = File(Environment.getExternalStorageDirectory(), "Download/Filezz")
        out.listFiles()?.filter { it.name.startsWith("Filezz_") }?.forEach { it.delete() }
        openTool("Apps")
        compose.waitForText("Par toi", substring = true, timeout = 20_000)
        compose.onNodeWithContentDescription("Rechercher une app").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Filezz")
        // La ligne de l'app (et pas le champ de recherche, qui contient aussi « Filezz »)
        val row = hasText("Filezz") and hasClickAction() and !hasSetTextAction()
        compose.waitUntil(10_000) { compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(row).onFirst().performClick()
        compose.waitForText("Extraire l’APK")
        compose.onNode(clickable("Extraire l’APK")).performClick()
        compose.waitUntil(20_000) { out.listFiles()?.any { it.name.startsWith("Filezz_") && it.length() > 100_000 } == true }
        val apk = out.listFiles()!!.first { it.name.startsWith("Filezz_") }
        assertTrue(apk.name, apk.name.endsWith(".apk") || apk.name.endsWith(".apks"))
        apk.delete()
        assertFalse(apk.exists())
    }

    /** WAV PCM 16 bits mono 8 kHz, un la à 440 Hz. */
    private fun writeWav(f: File, seconds: Int) {
        val rate = 8000
        val samples = rate * seconds
        DataOutputStream(f.outputStream().buffered()).use { o ->
            fun le32(v: Int) { o.write(v and 0xFF); o.write((v shr 8) and 0xFF); o.write((v shr 16) and 0xFF); o.write((v shr 24) and 0xFF) }
            fun le16(v: Int) { o.write(v and 0xFF); o.write((v shr 8) and 0xFF) }
            o.writeBytes("RIFF"); le32(36 + samples * 2); o.writeBytes("WAVE")
            o.writeBytes("fmt "); le32(16); le16(1); le16(1); le32(rate); le32(rate * 2); le16(2); le16(16)
            o.writeBytes("data"); le32(samples * 2)
            repeat(samples) { i -> le16((sin(2 * PI * 440 * i / rate) * 8000).toInt()) }
        }
    }
}
