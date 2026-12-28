package be.elbejjati.filezz.app

import android.content.Intent
import be.elbejjati.filezz.app.data.LinkApi
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.server.LinkHub
import be.elbejjati.filezz.app.server.LinkIdentity
import be.elbejjati.filezz.app.server.ServerState
import be.elbejjati.filezz.app.server.TransferService
import be.elbejjati.filezz.app.server.webUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ServiceController
import java.io.File
import java.net.ServerSocket

/** Le vrai service, avec un port déjà pris par une autre app : le code d'appairage doit s'afficher quand même. */
@RunWith(RobolectricTestRunner::class)
class TransferServiceTest {

    @get:Rule val tmp = TemporaryFolder()
    private val app get() = RuntimeEnvironment.getApplication()
    private val prefs get() = Prefs(app)
    private var service: ServiceController<TransferService>? = null
    private val me = LinkIdentity("tel-1", "Pixel de Momo", LinkIdentity.PHONE)

    private fun freePort() = ServerSocket(0).use { it.localPort }

    @Before fun setUp() {
        ServerState.reset()
        LinkHub.init(app)
        prefs.apply {
            rootPath = tmp.newFolder("partage").absolutePath
            ftpEnabled = true
            sftpEnabled = false
            httpEnabled = true
            quickShare = false
            ftpPort = freePort()
            httpPort = freePort()
        }
    }

    @After fun tearDown() {
        service?.destroy()
        LinkHub.pairing.stop()
        ServerState.update { it.copy(running = true) }
        ServerState.reset()
    }

    /** Démarre le service et attend la fin du démarrage. */
    private fun start() {
        val c = service ?: Robolectric.buildService(TransferService::class.java, Intent()).create().also { service = it }
        c.startCommand(0, 1)
        await("démarrage terminé") { !ServerState.ui.value.starting }
    }

    private fun await(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 30_000
        while (!ok()) {
            assertTrue("$what : ${ServerState.ui.value}", System.currentTimeMillis() < end)
            Thread.sleep(20)
        }
    }

    private fun pair() = LinkApi.pair(LinkApi.info("127.0.0.1", ServerState.ui.value.httpPort!!), LinkHub.pairing.start().code, me)

    @Test fun `port FTP deja pris - l'appairage marche, la cause est affichee`() {
        ServerSocket(prefs.ftpPort).use {
            start()
            val s = ServerState.ui.value
            assertTrue(s.running)
            assertNull(s.ftpPort)
            assertTrue("${s.error}", s.error!!.contains("FTP (port ${prefs.ftpPort})"))
            assertEquals(prefs.httpPort, s.httpPort)
            assertEquals("tel-1", pair().let { LinkHub.registry.all().single().id })
        }
    }

    @Test fun `port de la page web deja pris - un autre port, sans erreur`() {
        ServerSocket(prefs.httpPort).use {
            start()
            val s = ServerState.ui.value
            assertNotNull(s.httpPort)
            assertNotEquals(prefs.httpPort, s.httpPort)
            assertNull(s.error)
            pair()
        }
    }

    @Test fun `page web desactivee - la liaison s'ajoute quand l'ecran du code s'ouvre`() {
        prefs.httpEnabled = false
        start()
        assertNull("rien à appairer : pas de port ouvert pour rien", ServerState.ui.value.httpPort)
        LinkHub.pairing.start()
        service!!.startCommand(0, 2)
        await("liaison ouverte") { ServerState.ui.value.httpPort != null }
        assertNull("la page web reste désactivée", ServerState.ui.value.webUrl())
        assertNull(ServerState.ui.value.httpKey)
        pair()
    }

    @Test fun `dossier partage disparu - la cause survit a l'arret du service, puis s'efface au bon demarrage`() {
        val root = File(prefs.rootPath)
        root.deleteRecursively()
        start()
        service!!.destroy()
        service = null
        val s = ServerState.ui.value
        assertFalse(s.running)
        assertTrue("${s.error}", s.error!!.contains(root.path))
        root.mkdirs()
        start()
        assertNull(ServerState.ui.value.error)
        assertTrue(ServerState.ui.value.running)
    }

    @Test fun `arret pendant le demarrage - aucun port ne reste pris`() {
        val c = Robolectric.buildService(TransferService::class.java, Intent()).create()
        c.startCommand(0, 1)
        c.destroy()
        for (port in listOf(prefs.ftpPort, prefs.httpPort)) {
            await("port $port libre") { Thread.sleep(300); runCatching { ServerSocket(port).close() }.isSuccess }
        }
        assertFalse(ServerState.ui.value.running)
    }
}
