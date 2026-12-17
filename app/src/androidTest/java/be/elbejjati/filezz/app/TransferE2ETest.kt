package be.elbejjati.filezz.app

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.data.Storage
import be.elbejjati.filezz.app.server.ServerState
import be.elbejjati.filezz.app.server.TransferService
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.sshd.client.SshClient
import org.apache.sshd.client.config.hosts.HostConfigEntryResolver
import org.apache.sshd.client.keyverifier.AcceptAllServerKeyVerifier
import org.apache.sshd.common.keyprovider.KeyIdentityProvider
import org.apache.sshd.sftp.client.SftpClientFactory
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Parcours de bout en bout du transfert Wi-Fi sur Android : on démarre le serveur depuis l'interface,
 * puis on s'y connecte depuis le téléphone lui-même (127.0.0.1) avec de vrais clients FTP et SFTP,
 * comme FileZilla le ferait depuis le PC. On vérifie les fichiers sur le disque et l'écran « Activité ».
 */
@RunWith(AndroidJUnit4::class)
class TransferE2ETest {

    companion object {
        const val USER = "e2e"
        const val PASS = "Filezz-e2e-2026"

        @JvmStatic @BeforeClass fun setUp() {
            TestEnv.grantPermissions()
            TestEnv.freshTestDir()
            Prefs(InstrumentationRegistry.getInstrumentation().targetContext).apply {
                ftpEnabled = true
                sftpEnabled = true
                ftpPort = 2121
                sftpPort = 2222
                user = USER
                password = PASS
                anonymous = false
                rootPath = Storage.internalRoot.absolutePath
            }
        }

        @JvmStatic @AfterClass fun cleanup() {
            TestEnv.testRoot.deleteRecursively()
        }
    }

    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @After fun stopServer() {
        TransferService.stop(compose.activity)
        compose.waitUntil(10_000) { !ServerState.ui.value.running }
    }

    private fun startFromUi() {
        compose.waitForText("Catégories")
        compose.onNode(clickable("Transfert")).performClick()
        compose.waitForText("Serveur arrêté")
        compose.onNode(clickable("Démarrer le serveur")).performClick()
        // Le premier démarrage génère la clé d'hôte SFTP : on laisse de la marge.
        compose.waitUntil(30_000) { ServerState.ui.value.running }
        compose.waitForText("Arrêter")
        val s = ServerState.ui.value
        assertEquals("erreur au démarrage : ${s.error}", null, s.error)
        assertEquals(2121, s.ftpPort)
        assertEquals(2222, s.sftpPort)
    }

    private fun ftp(user: String = USER, pass: String = PASS): Pair<FTPClient, Boolean> {
        val c = FTPClient()
        c.controlEncoding = "UTF-8"
        c.connectTimeout = 10_000
        c.connect("127.0.0.1", 2121)
        val ok = c.login(user, pass)
        if (ok) {
            c.enterLocalPassiveMode()
            c.setFileType(FTP.BINARY_FILE_TYPE)
        }
        return c to ok
    }

    @Test fun ftpDepuisLePc() {
        startFromUi()
        compose.onNodeWithText("127.0.0.1", substring = true).assertDoesNotExist() // l'écran montre l'IP du réseau, pas la boucle locale

        assertFalse("un mauvais mot de passe doit être refusé", ftp(pass = "faux").second)

        val (c, ok) = ftp()
        assertTrue("connexion FTP refusée : ${c.replyString}", ok)
        assertTrue(c.changeWorkingDirectory("/${TestEnv.TEST_DIR}"))
        assertTrue(c.listNames().toList().containsAll(listOf("a.txt", "b.txt", "Cible")))

        // PC → téléphone
        val payload = ByteArray(1_000_000) { (it % 253).toByte() }
        assertTrue("envoi refusé : ${c.replyString}", c.storeFile("depuis-pc.bin", ByteArrayInputStream(payload)))
        assertArrayEquals(payload, File(TestEnv.testRoot, "depuis-pc.bin").readBytes())

        // Téléphone → PC
        val out = ByteArrayOutputStream()
        assertTrue(c.retrieveFile("a.txt", out))
        assertEquals("Bonjour de Filezz", out.toString("UTF-8"))
        c.logout(); c.disconnect()

        // L'écran Transfert affiche l'activité
        compose.waitForText("depuis-pc.bin")
        compose.waitForText("Reçu de ", substring = true)
        compose.waitForText("Envoyé à ", substring = true)
    }

    @Test fun sftpDepuisLePc() {
        startFromUi()
        val client = SshClient.setUpDefaultClient().apply {
            setServerKeyVerifier(AcceptAllServerKeyVerifier.INSTANCE)
            setKeyIdentityProvider(KeyIdentityProvider.EMPTY_KEYS_PROVIDER)
            setHostConfigEntryResolver(HostConfigEntryResolver.EMPTY)
            start()
        }
        try {
            // Mauvais mot de passe
            client.connect(USER, "127.0.0.1", 2222).verify(15, TimeUnit.SECONDS).session.use { bad ->
                bad.addPasswordIdentity("faux")
                try {
                    bad.auth().verify(15, TimeUnit.SECONDS)
                    fail("l'authentification SFTP aurait dû échouer")
                } catch (_: Exception) {
                }
            }

            val session = client.connect(USER, "127.0.0.1", 2222).verify(15, TimeUnit.SECONDS).session
            session.addPasswordIdentity(PASS)
            session.auth().verify(15, TimeUnit.SECONDS)
            SftpClientFactory.instance().createSftpClient(session).use { s ->
                val names = s.readDir("/${TestEnv.TEST_DIR}").map { it.filename }
                assertTrue(names.containsAll(listOf("a.txt", "b.txt", "Cible")))

                val payload = ByteArray(800_000) { (it * 31 % 256).toByte() }
                s.write("/${TestEnv.TEST_DIR}/Cible/sftp-photo.jpg").use { it.write(payload) }
                assertArrayEquals(payload, File(TestEnv.testRoot, "Cible/sftp-photo.jpg").readBytes())

                val text = s.read("/${TestEnv.TEST_DIR}/b.txt").use { it.readBytes().toString(Charsets.UTF_8) }
                assertEquals("Fichier B", text)

                s.mkdir("/${TestEnv.TEST_DIR}/Photos été")
                assertTrue(File(TestEnv.testRoot, "Photos été").isDirectory)
            }
            compose.waitForText("Appareils connectés · 1")
            session.close()
        } finally {
            client.stop()
        }
        compose.waitForText("sftp-photo.jpg")
    }

    @Test fun arreterLeServeurDepuisLInterface() {
        startFromUi()
        compose.onNode(clickable("Arrêter")).performClick()
        compose.waitUntil(10_000) { !ServerState.ui.value.running }
        compose.waitForText("Serveur arrêté")
        try {
            val c = FTPClient()
            c.connectTimeout = 3_000
            c.connect("127.0.0.1", 2121)
            c.disconnect()
            fail("le serveur FTP répond encore après l'arrêt")
        } catch (_: java.io.IOException) {
            // attendu : connexion refusée
        }
    }
}
