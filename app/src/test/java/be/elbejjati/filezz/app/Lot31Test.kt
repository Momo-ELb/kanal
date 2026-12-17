package be.elbejjati.filezz.app

import be.elbejjati.filezz.app.data.ApkExport
import be.elbejjati.filezz.app.data.BinaryFileException
import be.elbejjati.filezz.app.data.BulkRename
import be.elbejjati.filezz.app.data.RenameMode
import be.elbejjati.filezz.app.data.RenameRule
import be.elbejjati.filezz.app.data.TextDocs
import be.elbejjati.filezz.app.data.TooLargeForEditorException
import be.elbejjati.filezz.app.data.TrashStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Calendar
import java.util.zip.ZipFile

/** Corbeille, renommage en masse, éditeur de texte et extraction d'APK, sur un vrai système de fichiers. */
class TrashTest {

    @get:Rule val tmp = TemporaryFolder()

    private var clock = 1_800_000_000_000L
    private fun store(vararg roots: File) = TrashStore({ roots.toList() }, { clock })

    private fun file(parent: File, path: String, text: String = path) = File(parent, path).apply { parentFile?.mkdirs(); writeText(text) }

    @Test fun `mettre a la corbeille puis restaurer a sa place`() {
        val sd = tmp.newFolder("interne")
        val devis = file(sd, "Documents/Devis/devis.pdf", "devis v2")
        val dir = File(sd, "Chantier").apply { mkdirs() }
        file(dir, "photo.jpg", "jpeg"); file(dir, "sous/plan.txt", "plan")
        val trash = store(sd)

        val entries = trash.moveToTrash(listOf(devis, dir))
        assertEquals(2, entries.size)
        assertFalse(devis.exists()); assertFalse(dir.exists())
        assertTrue(File(sd, ".FilezzTrash/.nomedia").exists())

        // L'index survit à un nouvel objet (redémarrage de l'app)
        val listed = store(sd).list()
        assertEquals(setOf("devis.pdf", "Chantier"), listed.map { it.name }.toSet())
        val chantier = listed.first { it.name == "Chantier" }
        assertTrue(chantier.isDir)
        assertEquals("jpeg".length + "plan".length.toLong(), chantier.size)
        assertEquals(sd.absolutePath + "/Documents/Devis", listed.first { it.name == "devis.pdf" }.originalParent)

        val back = store(sd).restore(listed)
        assertEquals(2, back.size)
        assertEquals("devis v2", devis.readText())
        assertEquals("plan", File(dir, "sous/plan.txt").readText())
        assertTrue(store(sd).list().isEmpty())
    }

    @Test fun `restaurer sans ecraser et recreer le dossier d'origine`() {
        val sd = tmp.newFolder("interne")
        val a = file(sd, "Factures/2026/facture.pdf", "ancienne")
        val trash = store(sd)
        trash.moveToTrash(listOf(a))
        File(sd, "Factures").deleteRecursively()
        file(sd, "x/y.txt") // sans rapport
        val restored = trash.restore(trash.list()).single()
        assertEquals(a.absolutePath, restored.absolutePath) // dossier recréé

        trash.moveToTrash(listOf(a))
        file(sd, "Factures/2026/facture.pdf", "nouvelle")
        val renamed = trash.restore(trash.list()).single()
        assertEquals("facture (2).pdf", renamed.name)
        assertEquals("ancienne", renamed.readText())
        assertEquals("nouvelle", a.readText())
    }

    @Test fun `vider, supprimer definitivement et purge apres 30 jours`() {
        val sd = tmp.newFolder("interne")
        val trash = store(sd)
        trash.moveToTrash(listOf(file(sd, "vieux.txt")))
        clock += 10L * 24 * 3600 * 1000
        trash.moveToTrash(listOf(file(sd, "recent.txt"), file(sd, "autre.txt")))
        assertEquals(listOf("recent.txt", "autre.txt").toSet(), trash.list().take(2).map { it.name }.toSet())

        clock += 21L * 24 * 3600 * 1000 // vieux.txt : 31 jours, les autres : 21 jours
        assertEquals(1, trash.purgeExpired())
        assertEquals(setOf("recent.txt", "autre.txt"), trash.list().map { it.name }.toSet())

        assertEquals(1, trash.deleteForever(trash.list().filter { it.name == "autre.txt" }))
        assertEquals(listOf("recent.txt"), trash.list().map { it.name })
        assertEquals(1, trash.empty())
        assertTrue(trash.list().isEmpty())
        assertEquals(listOf(".nomedia", "index.json"), File(sd, ".FilezzTrash").list()!!.sorted())
    }

    @Test fun `chaque volume a sa corbeille`() {
        val interne = tmp.newFolder("interne")
        val carte = tmp.newFolder("carte")
        val trash = store(interne, carte)
        trash.moveToTrash(listOf(file(interne, "a.txt"), file(carte, "DCIM/b.jpg")))
        assertTrue(File(interne, ".FilezzTrash/index.json").exists())
        assertTrue(File(carte, ".FilezzTrash/index.json").exists())
        assertEquals(2, trash.list().size)
        assertEquals(2, trash.restore(trash.list()).size)
        assertTrue(File(carte, "DCIM/b.jpg").exists())
    }

    @Test fun `le nettoyage ne touche pas a la corbeille`() = kotlinx.coroutines.runBlocking {
        val sd = tmp.newFolder("interne")
        val trash = store(sd)
        trash.moveToTrash(listOf(File(sd, "vide.txt").apply { createNewFile() }, File(sd, "Dossier vide").apply { mkdirs() }))
        val groups = be.elbejjati.filezz.app.data.Junk.scan(sd) { false }
        assertTrue(groups.flatMap { it.files }.none { TrashStore.isInsideTrash(it) })
        assertEquals(2, trash.list().size)
    }

    @Test fun `supprimer dans la corbeille elle-meme efface pour de bon`() {
        val sd = tmp.newFolder("interne")
        val trash = store(sd)
        val e = trash.moveToTrash(listOf(file(sd, "a.txt"))).single()
        assertTrue(TrashStore.isInsideTrash(e.stored))
        assertTrue(trash.moveToTrash(listOf(e.stored)).isEmpty())
        assertFalse(e.stored.exists())
        assertTrue(trash.list().isEmpty())
    }
}

class BulkRenameTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun files(dir: File, vararg names: String) = names.map { File(dir, it).apply { writeText(it) } }

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int, s: Int): Long =
        Calendar.getInstance().apply { set(y, m - 1, d, h, min, s); set(Calendar.MILLISECOND, 0) }.timeInMillis

    @Test fun `motif avec numero, date, heure, nom et dossier`() {
        val dir = tmp.newFolder("Chantier Dupont")
        val list = files(dir, "IMG_1.jpg", "IMG_2.JPG", "notes")
        val dates = mapOf(list[0] to at(2026, 11, 2, 14, 15, 30), list[1] to at(2026, 11, 3, 8, 22, 11), list[2] to at(2026, 11, 4, 9, 0, 0))
        val plans = BulkRename.plan(list, RenameRule(pattern = "Toiture-{date}-{n}", start = 1, digits = 3)) { dates.getValue(it) }
        assertEquals(listOf("Toiture-2026-11-02-001.jpg", "Toiture-2026-11-03-002.JPG", "Toiture-2026-11-04-003"), plans.map { it.newName })
        assertTrue(plans.all { it.problem == null })

        val other = BulkRename.plan(list.take(1), RenameRule(pattern = "{dossier} {nom} {heure}")) { dates.getValue(it) }
        assertEquals("Chantier Dupont IMG_1 14-15-30.jpg", other.single().newName)
    }

    @Test fun `rechercher et remplacer sans toucher a l'extension`() {
        val dir = tmp.newFolder("d")
        val list = files(dir, "Photo Toit.jpg", "photo façade.jpg", "plan.photo")
        val plans = BulkRename.plan(list, RenameRule(mode = RenameMode.REPLACE, find = "photo", replace = "Chantier"))
        assertEquals(listOf("Chantier Toit.jpg", "Chantier façade.jpg", "plan.photo"), plans.map { it.newName })
        assertFalse(plans[2].changed)
        val strict = BulkRename.plan(list, RenameRule(mode = RenameMode.REPLACE, find = "photo", replace = "X", ignoreCase = false))
        assertEquals(listOf("Photo Toit.jpg", "X façade.jpg", "plan.photo"), strict.map { it.newName })
    }

    @Test fun `conflits detectes avant de renommer`() {
        val dir = tmp.newFolder("d")
        val list = files(dir, "a.jpg", "b.jpg")
        File(dir, "existant.jpg").writeText("x")
        val same = BulkRename.plan(list, RenameRule(pattern = "photo"))
        assertTrue(same.all { it.problem == "Même nom qu’un autre fichier" })
        val exists = BulkRename.plan(list.take(1), RenameRule(pattern = "EXISTANT"))
        assertEquals("Existe déjà dans le dossier", exists.single().problem)
        val slash = BulkRename.plan(list.take(1), RenameRule(pattern = "a/b"))
        assertEquals("Caractère interdit « / »", slash.single().problem)
        val empty = BulkRename.plan(list.take(1), RenameRule(mode = RenameMode.REPLACE, find = "a", replace = ""))
        assertEquals("Nom vide", empty.single().problem)
        assertEquals(0, BulkRename.apply(same))
        assertTrue(File(dir, "a.jpg").exists())
    }

    @Test fun `appliquer, y compris un echange de noms`() {
        val dir = tmp.newFolder("d")
        val (a, b) = files(dir, "a.txt", "b.txt")
        // a.txt → b.txt et b.txt → a.txt : possible grâce aux noms provisoires
        val plans = listOf(be.elbejjati.filezz.app.data.RenamePlan(a, "b.txt"), be.elbejjati.filezz.app.data.RenamePlan(b, "a.txt"))
        assertEquals(2, BulkRename.apply(plans))
        assertEquals("a.txt", File(dir, "b.txt").readText())
        assertEquals("b.txt", File(dir, "a.txt").readText())

        val list = files(dir, "x1.jpg", "x2.jpg", "x3.jpg")
        val n = BulkRename.apply(BulkRename.plan(list, RenameRule(pattern = "Chantier-{n}")))
        assertEquals(3, n)
        assertEquals(setOf("a.txt", "b.txt", "Chantier-01.jpg", "Chantier-02.jpg", "Chantier-03.jpg"), dir.list()!!.toSet())
        assertEquals("x2.jpg", File(dir, "Chantier-02.jpg").readText())
    }
}

class TextDocTest {

    @get:Rule val tmp = TemporaryFolder()

    @Test fun `utf-8 sans BOM, modifie et reecrit a l'identique`() {
        val f = tmp.newFile("notes.txt").apply { writeText("Bâches posées\nLattes : 12 m\n") }
        val doc = TextDocs.read(f)
        assertEquals("UTF-8", doc.encodingLabel)
        TextDocs.write(f, doc, doc.text + "Gouttière zinc\n")
        assertEquals("Bâches posées\nLattes : 12 m\nGouttière zinc\n", f.readText())
        assertFalse(File(f.parentFile, ".notes.txt.filezz-tmp").exists())
    }

    @Test fun `BOM et CRLF conserves`() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val f = tmp.newFile("windows.txt").apply { writeBytes(bom + "ligne 1\r\nligne é\r\n".toByteArray()) }
        val doc = TextDocs.read(f)
        assertEquals("ligne 1\nligne é\n", doc.text)
        assertEquals("UTF-8 BOM · CRLF", doc.encodingLabel)
        TextDocs.write(f, doc, "ligne 1\nligne 2\n")
        assertArrayEquals(bom + "ligne 1\r\nligne 2\r\n".toByteArray(), f.readBytes())
    }

    @Test fun `ancien fichier Windows-1252 et UTF-16`() {
        val latin = tmp.newFile("ancien.txt").apply { writeBytes(byteArrayOf('d'.code.toByte(), 0xE9.toByte(), 'j'.code.toByte(), 0xE0.toByte())) }
        val d1 = TextDocs.read(latin)
        assertEquals("déjà", d1.text)
        assertEquals("Windows-1252", d1.encodingLabel)
        TextDocs.write(latin, d1, "été")
        assertArrayEquals(byteArrayOf(0xE9.toByte(), 't'.code.toByte(), 0xE9.toByte()), latin.readBytes())

        val u16 = tmp.newFile("u16.txt").apply { writeBytes(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "Toit".toByteArray(Charsets.UTF_16LE)) }
        val d2 = TextDocs.read(u16)
        assertEquals("Toit", d2.text)
        assertEquals("UTF-16", d2.encodingLabel)
    }

    @Test fun `binaire et trop grand refuses`() {
        val bin = tmp.newFile("image.dat").apply { writeBytes(byteArrayOf(1, 2, 0, 4, 5)) }
        try { TextDocs.read(bin); fail() } catch (_: BinaryFileException) {}
        val big = tmp.newFile("gros.log").apply { outputStream().use { o -> val b = ByteArray(1024 * 1024) { 'a'.code.toByte() }; repeat(5) { o.write(b) } } }
        try { TextDocs.read(big); fail() } catch (e: TooLargeForEditorException) { assertEquals(5L * 1024 * 1024, e.size) }
        assertTrue(TextDocs.isText("README"))
        assertTrue(TextDocs.isText("notes.MD"))
        assertFalse(TextDocs.isText("photo.jpg"))
    }
}

class ApkExportTest {

    @get:Rule val tmp = TemporaryFolder()

    @Test fun `nom de fichier propre`() {
        assertEquals("Facturo_1.9.4.apk", ApkExport.fileName("Facturo", "1.9.4", split = false))
        assertEquals("Météo _ Bruxelles_5.0.apks", ApkExport.fileName("Météo / Bruxelles", "5.0", split = true))
        assertEquals("app.apk", ApkExport.fileName("  ", "", split = false))
    }

    @Test fun `apk simple copie, apk partiels regroupes en apks`() {
        val base = tmp.newFile("base.apk").apply { writeBytes(ByteArray(1000) { 7 }) }
        val split = tmp.newFile("split_config.fr.apk").apply { writeBytes(ByteArray(300) { 3 }) }
        val out = tmp.newFolder("Download", "Filezz")

        val single = ApkExport.export(base, emptyList(), out, "Facturo_1.9.4.apk")
        assertEquals(1000L, single.length())
        val again = ApkExport.export(base, emptyList(), out, "Facturo_1.9.4.apk")
        assertEquals("Facturo_1.9.4 (2).apk", again.name)

        val bundle = ApkExport.export(base, listOf(split), out, "Facturo_1.9.4.apks")
        ZipFile(bundle).use { z ->
            assertEquals(setOf("base.apk", "split_config.fr.apk"), z.entries().toList().map { it.name }.toSet())
            assertEquals(300L, z.getEntry("split_config.fr.apk").size)
        }
    }
}
