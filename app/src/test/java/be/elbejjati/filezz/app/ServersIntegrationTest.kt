package be.elbejjati.filezz.app

import be.elbejjati.filezz.app.data.ServerConfig
import be.elbejjati.filezz.app.server.FilezzFtp
import be.elbejjati.filezz.app.server.FilezzSftp
import be.elbejjati.filezz.app.server.ServerState
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.sshd.client.SshClient
import org.apache.sshd.client.config.hosts.HostConfigEntryResolver
import org.apache.sshd.client.keyverifier.AcceptAllServerKeyVerifier
import org.apache.sshd.common.keyprovider.KeyIdentityProvider
import org.apache.sshd.sftp.client.SftpClientFactory
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.ServerSocket
import java.util.concurrent.TimeUnit

/**
 * Tests d'intégration des serveurs : on démarre les vrais serveurs Filezz sur un dossier temporaire
 * et on s'y connecte avec de vrais clients (Apache Commons Net pour FTP, MINA SSHD pour SFTP),
 * comme le ferait FileZilla.
 */
class ServersIntegrationTest {

    @get:Rule val tmp = TemporaryFolder()

    private lateinit var root: File
    private var ftp: FilezzFtp? = null
    private var sftp: FilezzSftp? = null

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private fun config(anonymous: Boolean = false) = ServerConfig(
        ftpEnabled = true, sftpEnabled = true,
        ftpPort = freePort(), sftpPort = freePort(),
        user = "filezz", password = "k7Hq-29xP-m4",
        anonymous = anonymous, root = root.absolutePath,
    )

    @Before fun setUp() {
        root = tmp.newFolder("partage")
        File(root, "Documents").mkdir()
        File(root, "Documents/devis.txt").writeText("Devis toiture")
        ServerState.reset()
    }

    @After fun tearDown() {
        ftp?.stop()
        sftp?.stop()
    }

    private fun ftpClient(cfg: ServerConfig, user: String = cfg.user, pass: String = cfg.password): Pair<FTPClient, Boolean> {
        val c = FTPClient()
        c.controlEncoding = "UTF-8"
        c.connectTimeout = 5_000
        c.connect("127.0.0.1", cfg.ftpPort)
        val ok = c.login(user, pass)
        if (ok) {
            c.enterLocalPassiveMode()
            c.setFileType(FTP.BINARY_FILE_TYPE)
        }
        return c to ok
    }

    @Test fun `FTP - lister, envoyer, recevoir, supprimer`() {
        val cfg = config()
        ftp = FilezzFtp(cfg).also { it.start() }
        val (c, ok) = ftpClient(cfg)
        assertTrue("connexion refusée : ${c.replyString}", ok)

        assertTrue(c.listNames().toList().contains("Documents"))
        assertTrue(c.changeWorkingDirectory("/Documents"))

        // PC → téléphone
        val payload = ByteArray(200_000) { (it % 251).toByte() }
        assertTrue(c.storeFile("photo.jpg", ByteArrayInputStream(payload)))
        assertArrayEquals(payload, File(root, "Documents/photo.jpg").readBytes())

        // Téléphone → PC
        val out = ByteArrayOutputStream()
        assertTrue(c.retrieveFile("devis.txt", out))
        assertEquals("Devis toiture", out.toString(Charsets.UTF_8.name()))

        // Dossiers, renommage, suppression
        assertTrue(c.makeDirectory("Chantier"))
        assertTrue(c.rename("photo.jpg", "Chantier/photo-1.jpg"))
        assertTrue(File(root, "Documents/Chantier/photo-1.jpg").exists())
        assertTrue(c.deleteFile("Chantier/photo-1.jpg"))
        assertFalse(File(root, "Documents/Chantier/photo-1.jpg").exists())

        // Noms avec accents (UTF-8)
        assertTrue(c.storeFile("réunion été.txt", ByteArrayInputStream("ok".toByteArray())))
        assertTrue(File(root, "Documents/réunion été.txt").exists())

        // L'écran Transfert voit la connexion et les transferts
        val s = ServerState.ui.value
        assertTrue(s.clients.any { it.protocol == "FTP" && it.address == "127.0.0.1" })
        assertTrue(s.events.any { it.name == "photo.jpg" && it.incoming && it.size == 200_000L })
        assertTrue(s.events.any { it.name == "devis.txt" && !it.incoming })

        c.logout(); c.disconnect()
    }

    @Test fun `FTP - mauvais mot de passe et anonyme refuses`() {
        val cfg = config(anonymous = false)
        ftp = FilezzFtp(cfg).also { it.start() }
        assertFalse(ftpClient(cfg, pass = "faux").second)
        assertFalse(ftpClient(cfg, user = "anonymous", pass = "a@b.c").second)
    }

    @Test fun `FTP - anonyme en lecture seule`() {
        val cfg = config(anonymous = true)
        ftp = FilezzFtp(cfg).also { it.start() }
        val (c, ok) = ftpClient(cfg, user = "anonymous", pass = "a@b.c")
        assertTrue(ok)
        val out = ByteArrayOutputStream()
        assertTrue(c.retrieveFile("/Documents/devis.txt", out))
        assertFalse("l'anonyme ne doit pas pouvoir écrire", c.storeFile("/pirate.txt", ByteArrayInputStream(byteArrayOf(1))))
        assertFalse(File(root, "pirate.txt").exists())
        assertFalse(c.deleteFile("/Documents/devis.txt"))
        assertTrue(File(root, "Documents/devis.txt").exists())
        c.disconnect()
    }

    @Test fun `FTP - impossible de sortir du dossier partage`() {
        val cfg = config()
        File(tmp.root, "secret.txt").writeText("secret")
        ftp = FilezzFtp(cfg).also { it.start() }
        val (c, _) = ftpClient(cfg)
        c.changeWorkingDirectory("/../")
        val names = c.listNames()?.toList().orEmpty()
        assertFalse(names.contains("secret.txt"))
        assertFalse(c.retrieveFile("/../secret.txt", ByteArrayOutputStream()))
        c.disconnect()
    }

    private fun sshClient(): SshClient = SshClient.setUpDefaultClient().apply {
        setServerKeyVerifier(AcceptAllServerKeyVerifier.INSTANCE)
        setKeyIdentityProvider(KeyIdentityProvider.EMPTY_KEYS_PROVIDER)
        setHostConfigEntryResolver(HostConfigEntryResolver.EMPTY)
        start()
    }

    @Test fun `SFTP - envoyer, recevoir, dossiers, cle d'hote stable`() {
        val cfg = config()
        val hostKey = File(tmp.root, "hostkey.pem").toPath()
        sftp = FilezzSftp(cfg, hostKey).also { it.start() }
        val client = sshClient()
        try {
            val session = client.connect(cfg.user, "127.0.0.1", cfg.sftpPort).verify(10, TimeUnit.SECONDS).session
            session.addPasswordIdentity(cfg.password)
            session.auth().verify(10, TimeUnit.SECONDS)
            SftpClientFactory.instance().createSftpClient(session).use { s ->
                val payload = ByteArray(300_000) { (it * 7 % 256).toByte() }
                s.write("/Documents/video.mp4").use { it.write(payload) }
                assertArrayEquals(payload, File(root, "Documents/video.mp4").readBytes())

                val text = s.read("/Documents/devis.txt").use { it.readBytes().toString(Charsets.UTF_8) }
                assertEquals("Devis toiture", text)

                s.mkdir("/Photos été")
                assertTrue(File(root, "Photos été").isDirectory)
                s.remove("/Documents/video.mp4")
                assertFalse(File(root, "Documents/video.mp4").exists())

                // Enfermé dans le dossier partagé : la racine SFTP est le dossier partagé
                val top = s.readDir("/").map { it.filename }.toSet()
                assertTrue(top.contains("Documents"))
                assertFalse(top.contains("hostkey.pem"))
            }
            session.close()
        } finally {
            client.stop()
        }
        val s = ServerState.ui.value
        assertTrue(s.events.any { it.name == "video.mp4" && it.incoming })
        assertTrue(s.events.any { it.name == "devis.txt" && !it.incoming })

        // Redémarrage : la même clé d'hôte est réutilisée
        val keyBefore = hostKey.toFile().readBytes()
        sftp?.stop()
        sftp = FilezzSftp(cfg, hostKey).also { it.start() }
        assertArrayEquals(keyBefore, hostKey.toFile().readBytes())
    }

    @Test fun `SFTP - mauvais mot de passe refuse`() {
        val cfg = config()
        sftp = FilezzSftp(cfg, File(tmp.root, "hk.pem").toPath()).also { it.start() }
        val client = sshClient()
        try {
            val session = client.connect(cfg.user, "127.0.0.1", cfg.sftpPort).verify(10, TimeUnit.SECONDS).session
            session.addPasswordIdentity("faux")
            try {
                session.auth().verify(10, TimeUnit.SECONDS)
                fail("l'authentification aurait dû échouer")
            } catch (_: Exception) {
                // attendu
            }
        } finally {
            client.stop()
        }
    }
}
