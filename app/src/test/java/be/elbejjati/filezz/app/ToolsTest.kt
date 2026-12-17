package be.elbejjati.filezz.app

import be.elbejjati.filezz.app.data.Analyzer
import be.elbejjati.filezz.app.data.Duplicates
import be.elbejjati.filezz.app.data.Junk
import be.elbejjati.filezz.app.data.JunkKind
import be.elbejjati.filezz.app.data.KeepPolicy
import be.elbejjati.filezz.app.data.Kind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.random.Random

/** Analyse du stockage, doublons et nettoyage, sur un vrai système de fichiers temporaire. */
class ToolsTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun bytes(parent: File, name: String, data: ByteArray): File =
        File(parent, name).also { it.parentFile?.mkdirs(); it.writeBytes(data) }

    private fun sized(parent: File, name: String, size: Int) = bytes(parent, name, ByteArray(size) { (it % 251).toByte() })

    // --- Analyse --------------------------------------------------------------------------------

    @Test fun `analyse par type, par dossier et plus gros fichiers`() = runBlocking {
        val root = tmp.newFolder("sd")
        sized(root, "Photos/p1.jpg", 3000)
        sized(root, "Photos/p2.png", 2000)
        sized(root, "Videos/v.mp4", 10_000)
        sized(root, "Docs/a.pdf", 500)
        sized(root, "Docs/sous/b.txt", 100)
        sized(root, "racine.zip", 700)

        var lastProgress = -1
        val r = Analyzer.scan(root, topN = 3) { n, _ -> lastProgress = n }

        assertEquals(6, r.fileCount)
        assertEquals(6, lastProgress)
        assertEquals(16_300L, r.scannedBytes)
        assertEquals(5000L, r.byKind[Kind.IMAGE])
        assertEquals(10_000L, r.byKind[Kind.VIDEO])
        assertEquals(600L, r.byKind[Kind.DOC])
        assertEquals(700L, r.byKind[Kind.ARCHIVE])
        // Dossiers de premier niveau, du plus lourd au plus léger (les fichiers à la racine ne comptent pas).
        assertEquals(listOf("Videos", "Photos", "Docs"), r.topFolders.map { it.dir.name })
        assertEquals(2, r.topFolders.first { it.dir.name == "Docs" }.files)
        // Les N plus gros, du plus gros au plus petit.
        assertEquals(listOf("v.mp4", "p1.jpg", "p2.png"), r.largest.map { it.name })
    }

    // --- Doublons -------------------------------------------------------------------------------

    @Test fun `doublons trouves par contenu, pas par nom`() = runBlocking {
        val root = tmp.newFolder("sd")
        val big = Random(42).nextBytes(100 * 1024)
        val a = bytes(root, "DCIM/IMG_1.jpg", big)
        val b = bytes(root, "Download/copie.jpg", big)
        val c = bytes(root, "WhatsApp/Media/IMG-2026.jpg", big)
        // Même taille, même début et même fin, mais le milieu diffère : ce n'est pas un doublon.
        val tricky = big.copyOf().also { it[50 * 1024] = (it[50 * 1024] + 1).toByte() }
        bytes(root, "Autre/presque.jpg", tricky)
        // Petits fichiers identiques (l'empreinte partielle suffit).
        bytes(root, "notes/a.txt", "Liste de courses".toByteArray())
        bytes(root, "notes/b.txt", "Liste de courses".toByteArray())
        // Même nom, contenu différent : pas un doublon.
        bytes(root, "x/devis.pdf", "version 1".toByteArray())
        bytes(root, "y/devis.pdf", "version 22".toByteArray())
        // Les dossiers cachés sont ignorés.
        bytes(root, ".thumbnails/IMG_1.jpg", big)

        val phases = HashSet<String>()
        val groups = Duplicates.find(root) { phase, _, _ -> phases += phase }

        assertEquals(2, groups.size)
        val photos = groups.first()
        assertEquals(big.size.toLong(), photos.size)
        assertEquals(setOf(a.path, b.path, c.path), photos.files.map { it.path }.toSet())
        assertEquals(2L * big.size, photos.wasted)
        val notes = groups[1]
        assertEquals(setOf("a.txt", "b.txt"), notes.files.map { it.name }.toSet())
        assertTrue("Comparaison" in phases)
    }

    @Test fun `selection automatique garde une copie selon la regle`() = runBlocking {
        val root = tmp.newFolder("sd")
        val data = Random(7).nextBytes(40_000)
        val old = bytes(root, "a/ancien.bin", data).apply { setLastModified(1_600_000_000_000) }
        val mid = bytes(root, "b/milieu.bin", data).apply { setLastModified(1_700_000_000_000) }
        val new = bytes(root, "c/recent.bin", data).apply { setLastModified(1_750_000_000_000) }
        val groups = Duplicates.find(root)
        assertEquals(1, groups.size)

        val keepOldest = Duplicates.selectToDelete(groups, KeepPolicy.OLDEST)
        assertEquals(setOf(mid.path, new.path), keepOldest)
        val keepNewest = Duplicates.selectToDelete(groups, KeepPolicy.NEWEST)
        assertEquals(setOf(old.path, mid.path), keepNewest)
    }

    @Test fun `aucun doublon`() = runBlocking {
        val root = tmp.newFolder("sd")
        bytes(root, "a.txt", "un".toByteArray())
        bytes(root, "b.txt", "deux".toByteArray())
        assertTrue(Duplicates.find(root).isEmpty())
    }

    // --- Nettoyage ------------------------------------------------------------------------------

    @Test fun `nettoyage trouve vides, journaux, miniatures et APK installes`() = runBlocking {
        val root = tmp.newFolder("sd")
        val empty = bytes(root, "Documents/vide.txt", ByteArray(0))
        val nomedia = bytes(root, "Pictures/.nomedia", ByteArray(0))
        val emptyDir = File(root, "Projets/Ancien").also { it.mkdirs() }
        File(root, "Download").mkdirs() // dossier standard vide : jamais proposé
        File(root, "Movies").mkdirs()
        val log = bytes(root, "Logs/app.log", "erreur".toByteArray())
        val tmpFile = bytes(root, "x.tmp", "temp".toByteArray())
        val thumb = sized(root, "DCIM/.thumbnails/t1.jpg", 1234)
        val apk = sized(root, "Download/ancienne-app.apk", 5000)
        val keptApk = sized(root, "Download/nouvelle-app.apk", 6000)
        bytes(root, "Android/data/be.app/cache/vide.bin", ByteArray(0)) // dossier Android : jamais parcouru
        val photo = sized(root, "DCIM/Camera/IMG.jpg", 800)

        val groups = Junk.scan(root) { it.name == "ancienne-app.apk" }
        val byKind = groups.associateBy { it.kind }

        assertEquals(listOf(empty), byKind.getValue(JunkKind.EMPTY_FILES).files)
        assertEquals(listOf(emptyDir.path), byKind.getValue(JunkKind.EMPTY_DIRS).files.map { it.path })
        assertEquals(setOf(log, tmpFile), byKind.getValue(JunkKind.LOGS).files.toSet())
        assertEquals(listOf(thumb), byKind.getValue(JunkKind.THUMBNAILS).files)
        assertEquals(1234L, byKind.getValue(JunkKind.THUMBNAILS).bytes)
        assertEquals(listOf(apk), byKind.getValue(JunkKind.INSTALLED_APKS).files)

        val removed = Junk.clean(groups)
        assertEquals(6, removed)
        assertFalse(empty.exists()); assertFalse(emptyDir.exists()); assertFalse(log.exists())
        assertFalse(thumb.exists()); assertFalse(apk.exists()); assertFalse(tmpFile.exists())
        assertTrue(nomedia.exists()); assertTrue(keptApk.exists()); assertTrue(photo.exists())
        assertTrue(File(root, "Download").isDirectory)
        assertTrue(File(root, "Android/data/be.app/cache/vide.bin").exists())
    }

    @Test fun `un dossier vide qui recoit un fichier n'est pas supprime`() = runBlocking {
        val root = tmp.newFolder("sd")
        val dir = File(root, "Vide").also { it.mkdirs() }
        val groups = Junk.scan(root) { false }
        File(dir, "nouveau.txt").writeText("arrivé entre-temps")
        assertEquals(0, Junk.clean(groups))
        assertTrue(File(dir, "nouveau.txt").exists())
    }
}
