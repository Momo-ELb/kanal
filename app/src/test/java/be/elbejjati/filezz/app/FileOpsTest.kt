package be.elbejjati.filezz.app

import be.elbejjati.filezz.app.data.FileItem
import be.elbejjati.filezz.app.data.FileOps
import be.elbejjati.filezz.app.data.Kind
import be.elbejjati.filezz.app.data.Kinds
import be.elbejjati.filezz.app.data.SortBy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** Tests d'intégration de la couche fichiers, sur un vrai système de fichiers temporaire. */
class FileOpsTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun file(parent: File, name: String, text: String = name): File =
        File(parent, name).also { it.parentFile?.mkdirs(); it.writeText(text) }

    @Test fun `list masque les fichiers caches sauf demande`() {
        val root = tmp.newFolder("root")
        file(root, "a.txt"); file(root, ".cache")
        File(root, "Photos").mkdir()
        assertEquals(setOf("a.txt", "Photos"), FileOps.list(root, showHidden = false).map { it.name }.toSet())
        assertEquals(3, FileOps.list(root, showHidden = true).size)
        val dir = FileOps.list(root, false).first { it.isDir }
        assertEquals(Kind.DIR, dir.kind)
        assertEquals(0, dir.childCount)
    }

    @Test fun `tri par nom avec dossiers en premier`() {
        val root = tmp.newFolder("tri")
        file(root, "b.txt"); file(root, "A.txt"); File(root, "zeta").mkdir()
        val names = FileOps.sort(FileOps.list(root, false), SortBy.NAME, asc = true).map { it.name }
        assertEquals(listOf("zeta", "A.txt", "b.txt"), names)
        val desc = FileOps.sort(FileOps.list(root, false), SortBy.NAME, asc = false, foldersFirst = false).map { it.name }
        assertEquals(listOf("zeta", "b.txt", "A.txt"), desc)
    }

    @Test fun `tri par taille et par date`() {
        val root = tmp.newFolder("taille")
        file(root, "petit.txt", "x")
        file(root, "grand.txt", "x".repeat(5000))
        val old = file(root, "vieux.txt", "xx").apply { setLastModified(1_000_000_000_000L) }
        val bySize = FileOps.sort(FileOps.list(root, false), SortBy.SIZE, asc = false).map { it.name }
        assertEquals("grand.txt", bySize.first())
        val byDate = FileOps.sort(FileOps.list(root, false), SortBy.DATE, asc = true).map { it.name }
        assertEquals(old.name, byDate.first())
    }

    @Test fun `uniqueTarget numerote les doublons`() {
        val root = tmp.newFolder("doublons")
        file(root, "rapport.pdf")
        assertEquals("rapport (2).pdf", FileOps.uniqueTarget(root, "rapport.pdf").name)
        file(root, "rapport (2).pdf")
        assertEquals("rapport (3).pdf", FileOps.uniqueTarget(root, "rapport.pdf").name)
        File(root, "Dossier").mkdir()
        assertEquals("Dossier (2)", FileOps.uniqueTarget(root, "Dossier").name)
        assertEquals("neuf.txt", FileOps.uniqueTarget(root, "neuf.txt").name)
    }

    @Test fun `copie recursive avec progression complete`() = runBlocking {
        val src = tmp.newFolder("src")
        val dest = tmp.newFolder("dest")
        val a = file(src, "a.txt", "bonjour")
        val dir = File(src, "Chantier").apply { mkdir() }
        file(dir, "photo1.jpg", "1".repeat(300_000))
        file(File(dir, "sous"), "plan.pdf", "plan")
        var last = Triple(0L, 0L, "")
        val n = FileOps.copyOrMove(listOf(a, dir), dest, move = false) { done, total, name -> last = Triple(done, total, name) }
        assertEquals(2, n)
        assertEquals("bonjour", File(dest, "a.txt").readText())
        assertEquals("plan", File(dest, "Chantier/sous/plan.pdf").readText())
        assertEquals(300_000L, File(dest, "Chantier/photo1.jpg").length())
        assertEquals(last.first, last.second)
        assertTrue("la source reste en place", a.exists() && dir.exists())
    }

    @Test fun `copie dans le meme dossier cree une copie numerotee`() = runBlocking {
        val root = tmp.newFolder("meme")
        val a = file(root, "note.txt", "x")
        FileOps.copyOrMove(listOf(a), root, move = false) { _, _, _ -> }
        assertTrue(File(root, "note (2).txt").exists())
    }

    @Test fun `deplacer retire la source`() = runBlocking {
        val src = tmp.newFolder("depl-src")
        val dest = tmp.newFolder("depl-dest")
        val a = file(src, "a.txt", "contenu")
        val d = File(src, "D").apply { mkdir() }
        file(d, "b.txt", "b")
        FileOps.copyOrMove(listOf(a, d), dest, move = true) { _, _, _ -> }
        assertFalse(a.exists())
        assertFalse(d.exists())
        assertEquals("contenu", File(dest, "a.txt").readText())
        assertEquals("b", File(dest, "D/b.txt").readText())
    }

    @Test fun `copier un dossier dans lui-meme est refuse`() = runBlocking {
        val d = tmp.newFolder("boucle")
        val inner = File(d, "inner").apply { mkdir() }
        try {
            FileOps.copyOrMove(listOf(d), inner, move = false) { _, _, _ -> }
            fail("une IOException était attendue")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("boucle"))
        }
        assertFalse(File(inner, "boucle").exists())
    }

    @Test fun `renommer, creer et supprimer`() {
        val root = tmp.newFolder("ops")
        val a = file(root, "a.txt")
        file(root, "b.txt")
        assertNull("nom déjà pris", FileOps.rename(a, "b.txt"))
        assertNull("nom vide", FileOps.rename(a, "  "))
        assertNull("slash interdit", FileOps.rename(a, "x/y"))
        val renamed = FileOps.rename(a, "c.txt")
        assertNotNull(renamed)
        assertTrue(File(root, "c.txt").exists())

        assertNotNull(FileOps.mkdir(root, "Nouveau"))
        assertNull("existe déjà", FileOps.mkdir(root, "Nouveau"))
        assertNull(FileOps.mkdir(root, "a/b"))

        val d = File(root, "Nouveau")
        file(d, "x.txt")
        assertEquals(2, FileOps.delete(listOf(d, File(root, "c.txt"))))
        assertFalse(d.exists())
    }

    @Test fun `recherche dans les sous-dossiers`() = runBlocking {
        val root = tmp.newFolder("recherche")
        file(root, "Facture-2026.pdf")
        file(File(root, "Archives/2025"), "facture-2025.pdf")
        file(root, ".cachee-facture.txt")
        file(root, "photo.jpg")
        val found = FileOps.search(root, "FACTURE", showHidden = false).map { it.name }.toSet()
        assertEquals(setOf("Facture-2026.pdf", "facture-2025.pdf"), found)
        assertEquals(3, FileOps.search(root, "facture", showHidden = true).size)
        assertTrue(FileOps.search(root, "   ", showHidden = false).isEmpty())
        assertEquals(1, FileOps.search(root, "facture", showHidden = false, limit = 1).size)
    }

    @Test fun `types de fichiers`() {
        assertEquals(Kind.IMAGE, Kinds.of("IMG_1.JPG", false))
        assertEquals(Kind.VIDEO, Kinds.of("film.mkv", false))
        assertEquals(Kind.AUDIO, Kinds.of("son.flac", false))
        assertEquals(Kind.DOC, Kinds.of("devis.xlsx", false))
        assertEquals(Kind.APK, Kinds.of("app.apk", false))
        assertEquals(Kind.ARCHIVE, Kinds.of("photos.zip", false))
        assertEquals(Kind.OTHER, Kinds.of("plan.dwg", false))
        assertEquals(Kind.DIR, Kinds.of("Dossier.zip", true))
        assertEquals("xlsx", FileItem.of(file(tmp.root, "x.XLSX")).extension)
    }
}
