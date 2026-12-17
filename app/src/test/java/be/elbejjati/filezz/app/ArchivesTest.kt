package be.elbejjati.filezz.app

import be.elbejjati.filezz.app.data.ArchiveFormat
import be.elbejjati.filezz.app.data.Archives
import be.elbejjati.filezz.app.data.Compression
import be.elbejjati.filezz.app.data.PasswordNeededException
import be.elbejjati.filezz.app.data.UnsupportedArchiveException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

/** Compression et décompression avec les vraies bibliothèques (zip4j, Commons Compress, junrar). */
class ArchivesTest {

    @get:Rule val tmp = TemporaryFolder()

    private val photo = Random(3).nextBytes(120_000)

    /** Dossier « Chantier » : un sous-dossier au nom accentué, un fichier, un dossier vide. Et un fichier à part. */
    private fun sources(): List<File> {
        val base = tmp.newFolder("src")
        val chantier = File(base, "Chantier")
        File(chantier, "Toiture été").mkdirs()
        File(chantier, "Toiture été/photo 1.jpg").writeBytes(photo)
        File(chantier, "devis.txt").writeText("Devis n° 2026-014 — 1 250,00 €")
        File(chantier, "Vide").mkdirs()
        val note = File(base, "note.txt").also { it.writeText("Rappeler le client") }
        return listOf(chantier, note)
    }

    private fun checkExtracted(dest: File) {
        assertTrue(File(dest, "Chantier/Toiture été/photo 1.jpg").readBytes().contentEquals(photo))
        assertEquals("Devis n° 2026-014 — 1 250,00 €", File(dest, "Chantier/devis.txt").readText())
        assertTrue(File(dest, "Chantier/Vide").isDirectory)
        assertEquals("Rappeler le client", File(dest, "note.txt").readText())
    }

    private fun roundTrip(format: ArchiveFormat, password: String? = null) = runBlocking {
        val src = sources()
        val archive = File(tmp.root, "lot.${format.extension}")
        var progress = 0L
        Archives.create(src, archive, format, Compression.NORMAL, password) { done, _, _ -> progress = done }
        assertTrue(archive.length() > 0)
        assertTrue(progress > 0)

        val entries = Archives.list(archive, password)
        val paths = entries.map { it.path }.toSet()
        assertTrue(paths.containsAll(setOf("Chantier", "Chantier/Toiture été", "Chantier/Toiture été/photo 1.jpg", "Chantier/devis.txt", "note.txt")))
        assertEquals(photo.size.toLong(), entries.first { it.path.endsWith("photo 1.jpg") }.size)

        // Parcourir comme un dossier
        val root = Archives.children(entries, "").associate { (e, n) -> e.name to n }
        assertEquals(setOf("Chantier", "note.txt"), root.keys)
        assertEquals(3, root["Chantier"])
        val inside = Archives.children(entries, "Chantier").map { it.first.name }.toSet()
        assertEquals(setOf("Toiture été", "devis.txt", "Vide"), inside)

        val dest = tmp.newFolder("out-${format.name}")
        val n = Archives.extract(archive, dest, password)
        assertEquals(3, n)
        checkExtracted(dest)
        archive
    }

    @Test fun `zip aller-retour avec noms UTF-8 et dossier vide`() {
        val archive = roundTrip(ArchiveFormat.ZIP)
        assertFalse(Archives.isEncrypted(archive))
    }

    @Test fun `7z aller-retour`() {
        roundTrip(ArchiveFormat.SEVEN_Z)
    }

    @Test fun `tar gz aller-retour`() {
        roundTrip(ArchiveFormat.TAR_GZ)
    }

    @Test fun `zip protege AES-256 demande le mot de passe`() = runBlocking {
        val archive = roundTrip(ArchiveFormat.ZIP, password = "Toit-2026")
        assertTrue(Archives.isEncrypted(archive))
        expectPassword(wrong = false) { Archives.extract(archive, tmp.newFolder("sans"), null) }
        expectPassword(wrong = true) { Archives.extract(archive, tmp.newFolder("faux"), "mauvais") }
    }

    @Test fun `7z protege demande le mot de passe`() = runBlocking {
        val archive = roundTrip(ArchiveFormat.SEVEN_Z, password = "Toit-2026")
        assertTrue(Archives.isEncrypted(archive))
        expectPassword(wrong = false) { Archives.extract(archive, tmp.newFolder("sans"), null) }
        expectPassword(wrong = true) { Archives.extract(archive, tmp.newFolder("faux"), "mauvais") }
    }

    @Test fun `extraire une partie en retirant le chemin de depart`() = runBlocking {
        val archive = File(tmp.root, "part.zip")
        Archives.create(sources(), archive, ArchiveFormat.ZIP)
        val dest = tmp.newFolder("part")
        val n = Archives.extract(archive, dest, only = setOf("Chantier/Toiture été"), stripPrefix = "Chantier")
        assertEquals(1, n)
        assertTrue(File(dest, "Toiture été/photo 1.jpg").readBytes().contentEquals(photo))
        assertFalse(File(dest, "Chantier").exists())
        assertFalse(File(dest, "note.txt").exists())
    }

    @Test fun `rar 4 se lit et s'extrait`() = runBlocking {
        val rar = resource("rar4.rar")
        val files = Archives.list(rar).filter { !it.isDir }
        assertEquals(setOf("FILE1.TXT", "FILE2.TXT"), files.map { it.name }.toSet())
        assertTrue(files.all { it.size == 7L })
        val dest = tmp.newFolder("rar")
        assertEquals(2, Archives.extract(rar, dest))
        assertEquals(7L, File(dest, "FILE1.TXT").length())
        assertEquals(7L, File(dest, "FILE2.TXT").length())
    }

    @Test fun `rar 5 donne un message clair`() {
        val rar = resource("rar5.rar")
        try {
            Archives.list(rar)
            fail("RAR 5 ne devrait pas s'ouvrir")
        } catch (e: UnsupportedArchiveException) {
            assertTrue(e.message!!.contains("RAR 5"))
        }
    }

    @Test fun `zip slip refuse`() = runBlocking {
        val evil = File(tmp.root, "piege.zip")
        ZipOutputStream(evil.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("ok.txt")); z.write("ok".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("../../evade.txt")); z.write("non".toByteArray()); z.closeEntry()
        }
        val dest = File(tmp.newFolder("zone"), "dedans")
        try {
            Archives.extract(evil, dest)
            fail("Un chemin qui sort du dossier doit être refusé")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("refusé"))
        }
        assertFalse(File(tmp.root, "evade.txt").exists())
        assertFalse(File(dest.parentFile, "evade.txt").exists())
    }

    @Test fun `formats et noms`() {
        assertEquals(ArchiveFormat.TAR_GZ, ArchiveFormat.of("photos.tar.gz"))
        assertEquals(ArchiveFormat.TAR_GZ, ArchiveFormat.of("photos.TGZ"))
        assertEquals(ArchiveFormat.ZIP, ArchiveFormat.of("Chantier.ZIP"))
        assertEquals(ArchiveFormat.SEVEN_Z, ArchiveFormat.of("a.7z"))
        assertEquals(ArchiveFormat.RAR, ArchiveFormat.of("a.rar"))
        assertNull(ArchiveFormat.of("photo.jpg"))
        assertEquals("photos", ArchiveFormat.baseName("photos.tar.gz"))
        assertEquals("photos", ArchiveFormat.baseName("photos.tgz"))
        assertEquals("Chantier 2026", ArchiveFormat.baseName("Chantier 2026.zip"))
        assertFalse(ArchiveFormat.RAR.canCreate)
        assertTrue(ArchiveFormat.ZIP.canEncrypt)
        assertFalse(ArchiveFormat.TAR_GZ.canEncrypt)
    }

    @Test fun `creer un rar est refuse`() = runBlocking {
        try {
            Archives.create(sources(), File(tmp.root, "x.rar"), ArchiveFormat.RAR)
            fail()
        } catch (_: IllegalArgumentException) {
        }
    }

    private suspend fun expectPassword(wrong: Boolean, block: suspend () -> Unit) {
        try {
            block()
            fail("Un mot de passe aurait dû être demandé")
        } catch (e: PasswordNeededException) {
            assertEquals(wrong, e.wrong)
        }
    }

    private fun resource(name: String): File {
        val out = File(tmp.root, name)
        javaClass.getResourceAsStream("/rar/$name")!!.use { input -> out.outputStream().use { input.copyTo(it) } }
        return out
    }
}
