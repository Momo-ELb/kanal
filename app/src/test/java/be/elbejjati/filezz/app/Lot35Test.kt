package be.elbejjati.filezz.app

import be.elbejjati.filezz.app.data.BackupIndex
import be.elbejjati.filezz.app.data.BackupOutcome
import be.elbejjati.filezz.app.data.BackupRun
import be.elbejjati.filezz.app.data.BackupRunner
import be.elbejjati.filezz.app.data.BackupSource
import be.elbejjati.filezz.app.data.ConnType
import be.elbejjati.filezz.app.data.FtpFs
import be.elbejjati.filezz.app.data.Junk
import be.elbejjati.filezz.app.data.Reach
import be.elbejjati.filezz.app.data.RemoteConn
import be.elbejjati.filezz.app.data.RemoteFs
import be.elbejjati.filezz.app.data.ServerConfig
import be.elbejjati.filezz.app.data.SftpFs
import be.elbejjati.filezz.app.data.VaultCorruptedException
import be.elbejjati.filezz.app.data.VaultStore
import be.elbejjati.filezz.app.data.WrongPasswordException
import be.elbejjati.filezz.app.server.FilezzFtp
import be.elbejjati.filezz.app.server.FilezzSftp
import be.elbejjati.filezz.app.server.ServerState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.ServerSocket
import kotlin.random.Random

private const val FAST = 1_000 // itérations PBKDF2 réduites pour les tests (le vrai coffre en fait 210 000)

/** Coffre chiffré : création, ouverture, aller-retour, rien en clair, fichiers abîmés refusés, mot de passe, dossiers. */
class VaultTest {

    @get:Rule val tmp = TemporaryFolder()

    private lateinit var dir: File

    @Before fun setUp() { dir = File(tmp.root, ".FilezzVault") }

    private fun newVault(pw: String = "Coffre-2026") = VaultStore.create(dir, pw, FAST)

    private fun VaultStore.bytesOf(name: String): ByteArray = runBlocking {
        val e = entries().first { it.name == name }
        ByteArrayOutputStream().also { read(e, it) }.toByteArray()
    }

    @Test fun `creer puis ouvrir, mauvais mot de passe refuse`() {
        assertFalse(VaultStore.exists(dir))
        newVault().lock()
        assertTrue(VaultStore.exists(dir))
        assertTrue(File(dir, ".nomedia").isFile)
        try { VaultStore.unlock(dir, "faux-mot-de-passe"); fail() } catch (e: WrongPasswordException) { assertEquals("Mot de passe incorrect", e.message) }
        val s = VaultStore.unlock(dir, "Coffre-2026")
        assertTrue(s.entries().isEmpty())
        try { VaultStore.create(dir, "Coffre-2026", FAST); fail() } catch (e: IOException) { }
        try { VaultStore.create(File(tmp.root, "autre"), "court", FAST); fail() } catch (e: IOException) { assertTrue(e.message!!.contains("6 caractères")) }
    }

    @Test fun `aller-retour, tailles aux limites des morceaux, noms accentues`() = runBlocking {
        val s = newVault()
        val sizes = listOf(0, 1, VaultStore.CHUNK - 1, VaultStore.CHUNK, VaultStore.CHUNK + 1, 3 * VaultStore.CHUNK, 1_000_003)
        val src = tmp.newFolder("src")
        val data = sizes.mapIndexed { i, n -> "fichier-$i été.bin" to Random(i).nextBytes(n) }
        data.forEach { (n, b) -> File(src, n).writeBytes(b) }
        var counted = 0L
        data.forEach { (n, _) -> s.add(File(src, n)) { b, _ -> counted += b } }
        assertEquals(sizes.sum().toLong(), counted)
        assertEquals(sizes.sum().toLong(), s.totalSize())
        val reopened = VaultStore.unlock(dir, "Coffre-2026")
        data.forEach { (n, b) -> assertArrayEquals(n, b, reopened.bytesOf(n)) }
        // Les originaux restent en place (c'est l'écran du coffre qui les supprime après vérification).
        data.forEach { (n, _) -> assertTrue(File(src, n).isFile) }
    }

    @Test fun `rien en clair sur le disque, ni noms ni contenu`() = runBlocking {
        val s = newVault()
        val f = File(tmp.newFolder("p"), "Passeport Mohamed é.txt").apply { writeText("NUMERO-SECRET-4242 contenu très privé") }
        s.add(f, "Papiers d’identité")
        val needles = listOf("Passeport", "NUMERO-SECRET-4242", "Papiers", "privé").map { it.toByteArray() }
        dir.walkTopDown().filter { it.isFile }.forEach { file ->
            val bytes = file.readBytes()
            needles.forEach { n -> assertFalse("${String(n)} trouvé en clair dans ${file.name}", indexOf(bytes, n) >= 0) }
        }
        assertEquals(listOf("Papiers d’identité" to 1), s.list("").folders)
    }

    @Test fun `contenu modifie, tronque, morceaux echanges ou fichier d'un autre refuses`() = runBlocking {
        val s = newVault()
        val src = tmp.newFolder("t")
        File(src, "a.bin").writeBytes(Random(1).nextBytes(2 * VaultStore.CHUNK + 10))
        File(src, "b.bin").writeBytes(Random(2).nextBytes(2 * VaultStore.CHUNK + 10))
        s.add(File(src, "a.bin")); s.add(File(src, "b.bin"))
        val a = s.entries().first { it.name == "a.bin" }
        val b = s.entries().first { it.name == "b.bin" }
        val blob = s.blobOf(a)
        val original = blob.readBytes()
        val head = 4 + 8
        val sealed = VaultStore.CHUNK + 16

        fun refused() = try { runBlocking { s.read(a, ByteArrayOutputStream()) }; false } catch (e: VaultCorruptedException) { true }

        // Un octet changé
        blob.writeBytes(original.copyOf().also { it[head + 100] = (it[head + 100] + 1).toByte() })
        assertTrue(refused())
        // Dernier morceau retiré pile à la frontière : l'avant-dernier n'est pas marqué « dernier »
        blob.writeBytes(original.copyOfRange(0, head + 2 * sealed))
        assertTrue(refused())
        // Deux morceaux échangés
        val swapped = original.copyOf()
        System.arraycopy(original, head + sealed, swapped, head, sealed)
        System.arraycopy(original, head, swapped, head + sealed, sealed)
        blob.writeBytes(swapped)
        assertTrue(refused())
        // Le fichier d'un autre élément mis à sa place
        blob.writeBytes(s.blobOf(b).readBytes())
        assertTrue(refused())
        // Remis en état : relu normalement
        blob.writeBytes(original)
        assertArrayEquals(File(src, "a.bin").readBytes(), s.bytesOf("a.bin"))
    }

    @Test fun `dossiers, noms uniques, renommer, supprimer`() = runBlocking {
        val s = newVault()
        val papiers = tmp.newFolder("Papiers")
        File(papiers, "Banque").mkdirs()
        File(papiers, "Banque/relevé.pdf").writeText("relevé")
        File(papiers, "bail.pdf").writeText("bail")
        File(papiers, "vide").mkdirs()
        val added = s.add(papiers)
        assertEquals(2, added.size)
        assertEquals(setOf("Papiers/Banque/relevé.pdf", "Papiers/bail.pdf"), added.map { it.path }.toSet())
        assertEquals(listOf("Papiers" to 2), s.list().folders)
        val inside = s.list("Papiers")
        assertEquals(listOf("Banque" to 1), inside.folders)
        assertEquals(listOf("bail.pdf"), inside.files.map { it.name })
        // Le même dossier une deuxième fois : « Papiers (2) » ; le même fichier : « bail (2).pdf »
        s.add(papiers)
        assertEquals(listOf("Papiers", "Papiers (2)"), s.list().folders.map { it.first })
        s.add(File(papiers, "bail.pdf"), "Papiers")
        assertTrue(s.entries().any { it.path == "Papiers/bail (2).pdf" })
        // Origine retenue (pour « Sortir du coffre »)
        assertEquals(File(papiers, "Banque").absolutePath, s.entries().first { it.path == "Papiers/Banque/relevé.pdf" }.origin)

        val bail = s.entries().first { it.path == "Papiers/bail.pdf" }
        try { s.rename(bail, "bail (2).pdf"); fail() } catch (e: IOException) { assertTrue(e.message!!.contains("existe déjà")) }
        try { s.rename(bail, "a/b"); fail() } catch (e: IOException) { }
        val renamed = s.rename(bail, "contrat-bail.pdf")
        assertEquals("Papiers/contrat-bail.pdf", renamed.path)
        assertEquals("bail", String(s.bytesOf("contrat-bail.pdf")))

        val blob = s.blobOf(renamed)
        s.delete(renamed)
        assertFalse(blob.exists())
        assertEquals(2, s.deleteFolder("Papiers (2)"))
        assertEquals(listOf("Papiers"), s.list().folders.map { it.first })
        // Tout est relu pareil après réouverture
        val again = VaultStore.unlock(dir, "Coffre-2026")
        assertEquals(s.entries().map { it.path }.toSet(), again.entries().map { it.path }.toSet())
        assertEquals(again.entries().size, File(dir, "blobs").listFiles()!!.size)
    }

    @Test fun `sortir un fichier sans ecraser, avec sa date`() = runBlocking {
        val s = newVault()
        val src = tmp.newFolder("docs")
        val f = File(src, "note.txt").apply { writeText("secret"); setLastModified(1_700_000_000_000) }
        s.add(f)
        val e = s.entries().single()
        val out = tmp.newFolder("sortie")
        File(out, "note.txt").writeText("déjà là")
        val back = s.exportTo(e, out)
        assertEquals("note (2).txt", back.name)
        assertEquals("secret", back.readText())
        assertEquals("déjà là", File(out, "note.txt").readText())
        assertEquals(1_700_000_000_000, back.lastModified())
    }

    @Test fun `changer le mot de passe, ouvrir avec la cle maitre`() = runBlocking {
        val s = newVault("Ancien-mdp")
        val f = File(tmp.newFolder("x"), "x.txt").apply { writeText("contenu") }
        s.add(f)
        s.changePassword("Nouveau-mdp-2027", FAST)
        try { VaultStore.unlock(dir, "Ancien-mdp"); fail() } catch (e: WrongPasswordException) { }
        val s2 = VaultStore.unlock(dir, "Nouveau-mdp-2027")
        assertEquals("contenu", String(s2.bytesOf("x.txt")))
        val key = s2.masterKey()
        s2.lock()
        val s3 = VaultStore.unlockWithKey(dir, key)
        assertEquals("contenu", String(s3.bytesOf("x.txt")))
        try { VaultStore.unlockWithKey(dir, ByteArray(32)); fail() } catch (e: VaultCorruptedException) { }
    }

    @Test fun `ajout annule sans reste, puis remplacer le contenu`() = runBlocking {
        val s = newVault()
        val big = File(tmp.newFolder("gros"), "video.mp4").apply { writeBytes(Random(9).nextBytes(20 * VaultStore.CHUNK)) }
        try {
            coroutineScope {
                val job = async { s.add(big) { n, _ -> if (n > 0) this.cancel() } }
                job.await()
            }
            fail()
        } catch (e: CancellationException) { }
        assertTrue(s.entries().isEmpty())
        assertTrue(File(dir, "blobs").listFiles().orEmpty().isEmpty())

        val f = File(tmp.newFolder("t2"), "liste.txt").apply { writeText("v1") }
        s.add(f)
        val e = s.entries().single()
        val oldBlob = s.blobOf(e)
        f.writeText("version deux, plus longue")
        val fresh = s.replace(e, f)
        assertFalse(oldBlob.exists())
        assertEquals(e.path, fresh.path)
        assertEquals(e.added, fresh.added)
        assertEquals("version deux, plus longue", String(VaultStore.unlock(dir, "Coffre-2026").bytesOf("liste.txt")))
    }

    @Test fun `le nettoyage ne touche jamais au coffre`() = runBlocking {
        val root = tmp.newFolder("sd")
        val v = VaultStore.create(File(root, VaultStore.DIR), "Coffre-2026", FAST)
        File(root, "${VaultStore.DIR}/blobs").mkdirs() // dossier vide
        File(root, "${VaultStore.DIR}/vieux.tmp").writeText("x")
        File(root, "${VaultStore.DIR}/vide.log").writeText("")
        v.lock()
        File(root, "Download").mkdirs()
        File(root, "Download/trace.log").writeText("journal")
        val found = Junk.scan(root) { false }.flatMap { it.files }
        assertTrue(found.any { it.name == "trace.log" })
        assertTrue(found.none { it.absolutePath.contains(VaultStore.DIR) })
    }

    private fun indexOf(hay: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..hay.size - needle.size) {
            for (j in needle.indices) if (hay[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }
}

/** Sauvegarde automatique contre les vrais serveurs FTP et SFTP de Filezz. */
class BackupRunnerTest {

    @get:Rule val tmp = TemporaryFolder()

    private lateinit var nas: File
    private lateinit var camera: File
    private lateinit var shots: File
    private var ftp: FilezzFtp? = null
    private var sftp: FilezzSftp? = null
    private val opened = ArrayList<RemoteFs>()
    private val pass = "Nas-2026-ok"

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    @Before fun setUp() {
        ServerState.reset()
        nas = tmp.newFolder("nas")
        camera = tmp.newFolder("DCIM", "Camera")
        shots = tmp.newFolder("Pictures", "Screenshots")
        File(camera, "IMG_001.jpg").writeBytes(Random(1).nextBytes(300_000))
        File(camera, "IMG_002.jpg").writeBytes(Random(2).nextBytes(120_000))
        File(camera, "Été 2026").mkdirs()
        File(camera, "Été 2026/plage é.jpg").writeBytes(Random(3).nextBytes(50_000))
        File(camera, ".pending-123-IMG_003.jpg").writeText("en cours d'écriture")
        File(camera, ".thumbnails").mkdirs()
        File(camera, ".thumbnails/mini.jpg").writeText("miniature")
        File(shots, "Capture 1.png").writeBytes(Random(4).nextBytes(40_000))
    }

    @After fun tearDown() {
        opened.forEach { runCatching { it.close() } }
        ftp?.stop()
        sftp?.stop()
    }

    private fun startFtp(): Int {
        val cfg = ServerConfig(ftpEnabled = true, sftpEnabled = false, ftpPort = freePort(), sftpPort = freePort(), user = "filezz", password = pass, anonymous = false, root = nas.absolutePath)
        ftp = FilezzFtp(cfg).also { it.start() }
        return cfg.ftpPort
    }

    private fun ftpFs(port: Int, password: String = pass) =
        FtpFs(RemoteConn(type = ConnType.FTP, label = "NAS", host = "127.0.0.1", port = port, user = "filezz", password = password)).also { opened += it }

    private val sources get() = listOf(BackupSource(camera, "DCIM/Camera"), BackupSource(shots, "Pictures/Screenshots"))

    private fun runner(fs: RemoteFs, port: Int, index: BackupIndex, dest: String = "nas-ftp") =
        BackupRunner(fs, dest, "Sauvegardes/Pixel de Momo", sources, index, reachable = { Reach.tcp("127.0.0.1", port, 1000) })

    private fun remote(rel: String) = File(nas, "Sauvegardes/Pixel de Momo/$rel")

    @Test fun `premiere passe, rien de nouveau, nouveau fichier, reprise apres redemarrage`() = runBlocking {
        val port = startFtp()
        val fs = ftpFs(port)
        val idxDir = tmp.newFolder("index")
        val progress = ArrayList<Long>()
        val r1 = runner(fs, port, BackupIndex(idxDir)).run { progress += it.bytes }
        assertEquals(BackupOutcome.OK, r1.outcome)
        assertEquals(4, r1.sent)
        assertEquals(510_000L, r1.bytes)
        assertEquals(0, r1.left)
        assertEquals(510_000L, progress.last())
        assertArrayEquals(File(camera, "IMG_001.jpg").readBytes(), remote("DCIM/Camera/IMG_001.jpg").readBytes())
        assertArrayEquals(File(camera, "Été 2026/plage é.jpg").readBytes(), remote("DCIM/Camera/Été 2026/plage é.jpg").readBytes())
        assertTrue(remote("Pictures/Screenshots/Capture 1.png").isFile)
        // Fichiers cachés et miniatures : jamais envoyés
        assertFalse(remote("DCIM/Camera/.thumbnails").exists())
        assertFalse(remote("DCIM/Camera/.pending-123-IMG_003.jpg").exists())

        val r2 = runner(fs, port, BackupIndex(idxDir)).run()
        assertEquals(BackupOutcome.OK, r2.outcome)
        assertEquals(0, r2.sent)

        File(camera, "IMG_004.jpg").writeBytes(Random(5).nextBytes(10_000))
        // Nouvel index sur le même dossier : comme après un redémarrage de l'app
        val r3 = runner(fs, port, BackupIndex(idxDir)).run()
        assertEquals(1, r3.sent)
        assertTrue(remote("DCIM/Camera/IMG_004.jpg").isFile)

        val history = BackupIndex(idxDir).history()
        assertEquals(listOf(1, 0, 4), history.map { it.sent })
        assertEquals(5, BackupIndex(idxDir).countDone("nas-ftp"))
    }

    @Test fun `jamais d'ecrasement - fichier modifie envoye a cote, deja present note sans renvoi`() = runBlocking {
        val port = startFtp()
        val fs = ftpFs(port)
        val idx = tmp.newFolder("i1")
        runner(fs, port, BackupIndex(idx)).run()
        val first = remote("DCIM/Camera/IMG_002.jpg").readBytes()

        File(camera, "IMG_002.jpg").writeBytes(Random(6).nextBytes(130_000))
        val r = runner(fs, port, BackupIndex(idx)).run()
        assertEquals(1, r.sent)
        assertArrayEquals(first, remote("DCIM/Camera/IMG_002.jpg").readBytes())
        assertArrayEquals(File(camera, "IMG_002.jpg").readBytes(), remote("DCIM/Camera/IMG_002 (2).jpg").readBytes())

        // Index perdu (réinstallation) : ce qui est déjà sur le NAS avec la même taille n'est pas renvoyé
        val again = runner(fs, port, BackupIndex(tmp.newFolder("i2"))).run()
        assertEquals(0, again.sent)
        assertEquals(4, again.skipped)
        assertFalse(remote("DCIM/Camera/IMG_001 (2).jpg").exists())
    }

    @Test fun `envoi coupe - fichier incomplet efface puis renvoye en entier`() = runBlocking {
        val port = startFtp()
        // Pas fermée à la fin : la connexion coupée en plein envoi est laissée au serveur (arrêté après le test).
        val fs = FtpFs(RemoteConn(type = ConnType.FTP, label = "NAS", host = "127.0.0.1", port = port, user = "filezz", password = pass))
        val idxDir = tmp.newFolder("i")
        val big = File(camera, "VID_long.mp4").apply { writeBytes(Random(7).nextBytes(3_000_000)); setLastModified(System.currentTimeMillis() + 60_000) }
        val index = BackupIndex(idxDir)
        try {
            coroutineScope {
                val job = async {
                    runner(fs, port, index).run { p -> if (p.name == big.name && p.bytes > 500_000) this.cancel() }
                }
                job.await()
            }
            fail()
        } catch (e: CancellationException) { }
        assertNotNull(index.pending())
        assertEquals(BackupOutcome.CANCELLED, index.history().first().outcome)
        val partial = remote("DCIM/Camera/VID_long.mp4")
        assertTrue(partial.isFile && partial.length() < big.length())

        val r = runner(ftpFs(port), port, BackupIndex(idxDir)).run()
        assertEquals(BackupOutcome.OK, r.outcome)
        assertArrayEquals(big.readBytes(), remote("DCIM/Camera/VID_long.mp4").readBytes())
        assertFalse(remote("DCIM/Camera/VID_long (2).mp4").exists())
        assertEquals(null, BackupIndex(idxDir).pending())
    }

    @Test fun `destination injoignable ou refus - rien n'est note`() = runBlocking {
        val closed = freePort()
        val idxDir = tmp.newFolder("i")
        val off = runner(ftpFs(closed), closed, BackupIndex(idxDir)).run()
        assertEquals(BackupOutcome.UNREACHABLE, off.outcome)
        assertEquals(4, off.left)
        assertEquals(0, BackupIndex(idxDir).countDone("nas-ftp"))

        val port = startFtp()
        val refused = runner(ftpFs(port, "faux"), port, BackupIndex(idxDir)).run()
        assertEquals(BackupOutcome.ERROR, refused.outcome)
        assertTrue(refused.message, refused.message.contains("mot de passe"))
        assertEquals(0, BackupIndex(idxDir).countDone("nas-ftp"))

        // Puis tout passe quand le serveur accepte
        val ok = runner(ftpFs(port), port, BackupIndex(idxDir)).run()
        assertEquals(4, ok.sent)
        assertEquals(listOf(BackupOutcome.OK, BackupOutcome.ERROR, BackupOutcome.UNREACHABLE), BackupIndex(idxDir).history().map { it.outcome })
    }

    @Test fun `SFTP - dossiers crees en cascade`() = runBlocking {
        val cfg = ServerConfig(ftpEnabled = false, sftpEnabled = true, ftpPort = freePort(), sftpPort = freePort(), user = "filezz", password = pass, anonymous = false, root = nas.absolutePath)
        sftp = FilezzSftp(cfg, File(tmp.root, "host.pem").toPath()).also { it.start() }
        val fs = SftpFs(RemoteConn(type = ConnType.SFTP, label = "PC", host = "127.0.0.1", port = cfg.sftpPort, user = "filezz", password = pass)).also { opened += it }
        val r = BackupRunner(fs, "pc", "A/B/C", sources, BackupIndex(tmp.newFolder("i")), reachable = { Reach.tcp("127.0.0.1", cfg.sftpPort) }).run()
        assertEquals(BackupOutcome.OK, r.outcome)
        assertEquals(4, r.sent)
        assertArrayEquals(File(shots, "Capture 1.png").readBytes(), File(nas, "A/B/C/Pictures/Screenshots/Capture 1.png").readBytes())
    }

    @Test fun `historique borne, noms uniques`() {
        val index = BackupIndex(tmp.newFolder("h"))
        repeat(40) { index.addRun(BackupRun(it.toLong(), BackupOutcome.OK, sent = it)) }
        val h = index.history()
        assertEquals(BackupIndex.MAX_HISTORY, h.size)
        assertEquals(39, h.first().sent)
        assertEquals("a.jpg", BackupRunner.uniqueName(setOf("b.jpg"), "a.jpg"))
        assertEquals("a (3).jpg", BackupRunner.uniqueName(setOf("a.jpg", "a (2).jpg"), "a.jpg"))
        assertEquals("LISEZMOI (2)", BackupRunner.uniqueName(setOf("LISEZMOI"), "LISEZMOI"))
        assertTrue(BackupRunner.alreadyThere(mapOf("a.jpg" to 1L, "a (2).jpg" to 5L), "a.jpg", 5L))
        assertFalse(BackupRunner.alreadyThere(mapOf("a.jpg" to 1L, "ba (2).jpg" to 5L), "a.jpg", 5L))
        assertFalse(BackupRunner.alreadyThere(mapOf("a.jpg" to 1L), "a.jpg", 5L))
    }
}
