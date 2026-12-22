package be.elbejjati.filezz.app

import be.elbejjati.filezz.app.data.SmbRepo
import be.elbejjati.filezz.app.data.SmbServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Locale
import kotlin.random.Random

/**
 * Client SMB (jcifs-ng) contre un vrai serveur Samba.
 * En CI, `.github/scripts/samba.sh` installe Samba et exporte KANAL_SMB_HOST=127.0.0.1.
 * Partage « partage », utilisateur « filezz », mot de passe « filezz-smb ». Sans la variable, les tests sont ignorés.
 */
class SmbIntegrationTest {

    @get:Rule val tmp = TemporaryFolder()

    private val host: String? = System.getenv("KANAL_SMB_HOST")?.takeIf { it.isNotBlank() }
    private lateinit var server: SmbServer
    private lateinit var dir: String

    @Before fun setUp() {
        assumeTrue("KANAL_SMB_HOST non défini : pas de serveur Samba", host != null)
        server = SmbServer(label = "Samba CI", host = host!!, user = "filezz", password = "filezz-smb")
        dir = "partage/filezz-test-${System.nanoTime()}"
        SmbRepo.mkdir(server, dir)
    }

    @After fun tearDown() {
        if (host != null) runCatching { SmbRepo.delete(server, dir, isDir = true) }
        if (::server.isInitialized) SmbRepo.forget(server.id)
    }

    @Test fun `liste les partages sans les partages administratifs`() {
        val shares = SmbRepo.shares(server).map { it.name }
        assertTrue("partage" in shares)
        assertTrue(shares.none { it.endsWith("$") })
        assertTrue(SmbRepo.test(server).getOrThrow() >= 1)
    }

    @Test fun `mauvais mot de passe refuse avec un message clair`() {
        val bad = server.copy(id = "bad", password = "faux")
        val r = SmbRepo.test(bad)
        assertTrue(r.isFailure)
        assertEquals("Utilisateur ou mot de passe refusé", SmbRepo.describe(r.exceptionOrNull()!!))
        SmbRepo.forget(bad.id)
    }

    @Test fun `identifiant avec un i accepte sur un telephone en turc`() {
        val before = Locale.getDefault()
        val turkish = server.copy(id = "tr")
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertTrue(SmbRepo.test(turkish).getOrThrow() >= 1)
            assertTrue(SmbRepo.isDir(turkish, dir))
        } finally {
            Locale.setDefault(before)
            SmbRepo.forget(turkish.id)
        }
    }

    @Test fun `serveur injoignable`() {
        val off = SmbServer(id = "off", label = "Éteint", host = "127.0.0.1:1", user = "x", password = "y")
        val r = SmbRepo.test(off)
        assertTrue(r.isFailure)
        assertEquals("Serveur injoignable", SmbRepo.describe(r.exceptionOrNull()!!))
        SmbRepo.forget(off.id)
    }

    @Test fun `envoi et reception d'un dossier avec noms accentues`() = runBlocking {
        val big = Random(9).nextBytes(700_000)
        val local = tmp.newFolder("Chantier été")
        File(local, "photo toiture.jpg").writeBytes(big)
        File(local, "Facture n°12.txt").writeText("Montant : 1 250,00 €")
        File(local, "Plans").mkdirs()
        File(local, "Plans/étage.txt").writeText("R+1")

        var sent = 0L
        SmbRepo.upload(server, local, dir) { n, _ -> sent += n }
        assertEquals(big.size + "Montant : 1 250,00 €".toByteArray().size + 3L, sent)

        val remote = "$dir/Chantier été"
        val names = SmbRepo.list(server, remote).associateBy { it.name }
        assertEquals(setOf("photo toiture.jpg", "Facture n°12.txt", "Plans"), names.keys)
        assertEquals(big.size.toLong(), names.getValue("photo toiture.jpg").size)
        assertTrue(names.getValue("Plans").isDir)
        assertEquals(SmbRepo.size(server, remote), sent)

        // Pas d'écrasement : un second envoi crée « Facture n°12 (2).txt ».
        SmbRepo.upload(server, File(local, "Facture n°12.txt"), remote) { _, _ -> }
        assertTrue(SmbRepo.exists(server, "$remote/Facture n°12 (2).txt"))

        val dest = tmp.newFolder("reçu")
        var got = 0L
        val back = SmbRepo.download(server, remote, isDir = true, destDir = dest) { n, _ -> got += n }
        assertEquals("Chantier été", back.name)
        assertTrue(File(back, "photo toiture.jpg").readBytes().contentEquals(big))
        assertEquals("Montant : 1 250,00 €", File(back, "Facture n°12.txt").readText())
        assertEquals("R+1", File(back, "Plans/étage.txt").readText())
        assertTrue(got >= sent)
    }

    @Test fun `renommer, copier, deplacer et supprimer sur le serveur`() = runBlocking {
        val f = tmp.newFile("devis.txt").apply { writeText("v1") }
        SmbRepo.upload(server, f, dir) { _, _ -> }
        SmbRepo.mkdir(server, "$dir/Archive")

        SmbRepo.rename(server, "$dir/devis.txt", "devis-2026.txt", isDir = false)
        assertFalse(SmbRepo.exists(server, "$dir/devis.txt"))
        assertTrue(SmbRepo.exists(server, "$dir/devis-2026.txt"))

        SmbRepo.copyWithin(server, "$dir/devis-2026.txt", "$dir/Archive", isDir = false)
        assertTrue(SmbRepo.exists(server, "$dir/Archive/devis-2026.txt"))
        assertTrue(SmbRepo.exists(server, "$dir/devis-2026.txt"))

        SmbRepo.mkdir(server, "$dir/Autre")
        SmbRepo.moveWithin(server, "$dir/devis-2026.txt", "$dir/Autre", isDir = false)
        assertFalse(SmbRepo.exists(server, "$dir/devis-2026.txt"))
        assertEquals("v1", SmbRepo.openRead(server, "$dir/Autre/devis-2026.txt").use { it.readBytes().toString(Charsets.UTF_8) })

        SmbRepo.delete(server, "$dir/Archive", isDir = true)
        assertFalse(SmbRepo.isDir(server, "$dir/Archive"))
    }
}
