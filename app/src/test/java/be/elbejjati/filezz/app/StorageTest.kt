package be.elbejjati.filezz.app

import android.content.Context
import be.elbejjati.filezz.app.data.BackupConfig
import be.elbejjati.filezz.app.data.BackupIndex
import be.elbejjati.filezz.app.data.ConnType
import be.elbejjati.filezz.app.data.DualPaneMode
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.data.RemoteConn
import be.elbejjati.filezz.app.data.SmbServer
import be.elbejjati.filezz.app.data.SortBy
import be.elbejjati.filezz.app.data.TrashStore
import be.elbejjati.filezz.app.data.VaultCorruptedException
import be.elbejjati.filezz.app.data.VaultStore
import be.elbejjati.filezz.app.server.LinkClient
import be.elbejjati.filezz.app.server.LinkRegistry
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

// Stockage de Filezz (pas de base SQL : préférences, index JSON et journaux). Données abîmées, coupure au milieu d'une
// écriture, accès simultanés, données d'une ancienne version : rien ne doit planter ni se perdre.

/** Réglages et connexions enregistrées, dans les vraies SharedPreferences d'Android. */
@RunWith(RobolectricTestRunner::class)
class PrefsStorageTest {

    private val app = RuntimeEnvironment.getApplication()
    private val raw get() = app.getSharedPreferences("filezz", Context.MODE_PRIVATE)
    private fun prefs() = Prefs(app)

    @Test fun `valeurs par defaut d'une premiere installation`() {
        val p = prefs()
        assertEquals(SortBy.NAME, p.sortBy)
        assertEquals(DualPaneMode.AUTO, p.dualPane)
        assertFalse("l'accès anonyme doit être un choix", p.anonymous)
        assertFalse(p.backup.enabled)
        assertTrue(p.connections().isEmpty())
        // Mot de passe et identifiant créés une fois, puis gardés.
        assertEquals(p.password, prefs().password)
        assertEquals(p.deviceId, prefs().deviceId)
    }

    @Test fun `tout est relu a l'identique`() {
        val conns = ConnType.entries.filter { it != ConnType.SMB }.map {
            RemoteConn(type = it, label = "Serveur « é » \"$it\"", host = "192.168.1.9", port = 99, user = "momo", password = "p'\"\\é€\n", path = "a/b", hostKey = "SHA256:x", kind = "tv")
        }
        val smb = SmbServer(label = "NAS", host = "nas:4445", user = "u", password = "пароль", domain = "WG", guest = true)
        val backup = BackupConfig(enabled = true, connId = smb.id, remoteDir = "Pixel", sources = listOf("/sdcard/DCIM", "/sdcard/été"), wifiOnly = false, chargingOnly = true)
        prefs().apply {
            conns.forEach { saveRemote(it) }
            saveSmbServer(smb)
            this.backup = backup
            sortBy = SortBy.SIZE; sortAsc = false; dualPane = DualPaneMode.NEVER
            addFavorite("/sdcard/A"); addFavorite("/sdcard/A"); addFavorite("/sdcard/B"); removeFavorite("/sdcard/A")
        }
        val p = prefs()
        assertEquals(conns, p.remotes)
        assertEquals(listOf(smb), p.smbServers)
        assertEquals(backup, p.backup)
        assertEquals(listOf("/sdcard/B"), p.favorites)
        assertEquals(SortBy.SIZE, p.sortBy)
        assertEquals(DualPaneMode.NEVER, p.dualPane)
        // Modifier une connexion la remplace sur place, la supprimer n'en touche pas d'autre.
        p.saveRemote(conns[1].copy(label = "Renommé"))
        assertEquals("Renommé", p.remotes[1].label)
        p.deleteRemote(conns[0].id)
        assertEquals(conns.size - 1, p.remotes.size)
    }

    @Test fun `reglages abimes ou d'une autre version - valeurs par defaut, pas de plantage`() {
        for (bad in listOf("", "{", "null", "[1,2]", "[{\"type\":\"GOPHER\"}]", "\u0000", "[[]]")) {
            raw.edit().putString("remotes", bad).putString("smb_servers", bad).putString("favorites", bad)
                .putString("backup", bad).putString("sort_by", bad).putString("dual_pane", bad).commit()
            val p = prefs()
            p.remotes; p.smbServers; p.favorites; p.connections()
            assertEquals("« $bad »", SortBy.NAME, p.sortBy)
            assertEquals("« $bad »", DualPaneMode.AUTO, p.dualPane)
            assertFalse("« $bad »", p.backup.enabled)
        }
    }

    @Test fun `une connexion illisible ne fait pas disparaitre les autres`() {
        val good = RemoteConn(type = ConnType.SFTP, label = "Bon", host = "h")
        raw.edit().putString("remotes", "[{\"type\":\"INCONNU\"},${good.toJson()}, 42]").commit()
        assertEquals(listOf(good), prefs().remotes)
        val nas = SmbServer(label = "NAS", host = "nas")
        raw.edit().putString("smb_servers", "[\"x\",${nas.toJson()}]").commit()
        assertEquals(listOf(nas), prefs().smbServers)
    }

    @Test fun `l'affichage d'une connexion ne montre jamais son mot de passe`() {
        val p = prefs()
        p.saveRemote(RemoteConn(type = ConnType.FTP, label = "Pro", host = "ftp.exemple.be", user = "momo", password = "TOP-SECRET"))
        p.saveSmbServer(SmbServer(label = "NAS", host = "nas", password = "TOP-SECRET"))
        assertFalse(p.connections().toString().contains("TOP-SECRET"))
    }
}

/** Index écrits par Filezz : corbeille, coffre, sauvegarde, appareils appairés. */
class IndexStorageTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun file(root: File, name: String) = File(root, name).apply { writeText(name) }

    @Test fun `corbeille - une entree illisible ne fait pas perdre les autres`() {
        val root = tmp.newFolder("v")
        val store = TrashStore({ listOf(root) })
        store.moveToTrash(listOf(file(root, "a.txt"), file(root, "b.txt")))
        val index = File(root, "${TrashStore.DIR}/index.json")
        index.writeText(index.readText().replace("\"items\":[", "\"items\":[42,{\"id\":\"sans-nom\"},"))
        assertEquals(setOf("a.txt", "b.txt"), store.list().map { it.name }.toSet())
        store.restore(store.list())
        assertEquals("a.txt", File(root, "a.txt").readText())
    }

    @Test fun `corbeille - index coupe au milieu, garde de cote et les fichiers aussi`() {
        val root = tmp.newFolder("v")
        val store = TrashStore({ listOf(root) })
        val kept = store.moveToTrash(listOf(file(root, "a.txt"))).single()
        val dir = File(root, TrashStore.DIR)
        val index = File(dir, "index.json")
        index.writeText(index.readText().dropLast(20))
        assertTrue(store.list().isEmpty())
        store.moveToTrash(listOf(file(root, "b.txt")))
        store.empty()
        assertTrue("fichier de la corbeille perdu", kept.stored.exists())
        assertTrue("nom d'origine perdu", File(dir, "index.json.bad").readText().contains("a.txt"))
    }

    @Test fun `corbeille - suppressions simultanees, rien ne se perd`() {
        val root = tmp.newFolder("v")
        val store = TrashStore({ listOf(root) })
        val files = List(80) { file(root, "f$it.txt") }
        val pool = Executors.newFixedThreadPool(8)
        files.forEach { f -> pool.execute { store.moveToTrash(listOf(f)) } }
        pool.shutdown()
        assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS))
        assertEquals(80, store.list().size)
        assertEquals(80, store.restore(store.list()).size)
        assertTrue(files.all { it.readText() == it.name })
    }

    @Test fun `coffre - coupure pendant l'ecriture de l'index, l'ancien contenu reste lisible`() = runBlocking {
        val dir = File(tmp.root, "coffre")
        val s = VaultStore.create(dir, "Coffre-2026", 1_000)
        s.add(file(tmp.newFolder("src"), "passeport.txt"))
        // L'app est tuée pendant l'écriture : le nouveau fichier est incomplet, l'ancien n'a pas été remplacé.
        File(dir, "${VaultStore.INDEX}.new").writeBytes(ByteArray(7))
        File(dir, "blobs/reste.kv").writeBytes(ByteArray(3))
        val again = VaultStore.unlock(dir, "Coffre-2026")
        val out = ByteArrayOutputStream()
        again.read(again.entries().single(), out)
        assertEquals("passeport.txt", out.toString())
        // Et le coffre continue de s'écrire.
        again.rename(again.entries().single(), "id.txt")
        assertEquals("id.txt", VaultStore.unlock(dir, "Coffre-2026").entries().single().name)
    }

    @Test fun `coffre - index ou en-tete remplaces, refuses proprement`() = runBlocking {
        val dir = File(tmp.root, "coffre")
        VaultStore.create(dir, "Coffre-2026", 1_000).add(file(tmp.newFolder("src"), "a.txt"))
        val index = File(dir, VaultStore.INDEX)
        val good = index.readBytes()
        for (bad in listOf(ByteArray(0), ByteArray(5), ByteArray(200), good.copyOf(good.size - 1), good + 0)) {
            index.writeBytes(bad)
            try { VaultStore.unlock(dir, "Coffre-2026"); fail("index de ${bad.size} octets accepté") } catch (e: VaultCorruptedException) { assertNotNull(e.message) }
        }
        index.writeBytes(good)
        // L'index d'un autre coffre (même mot de passe) ne s'ouvre pas ici.
        val other = File(tmp.root, "autre").also { VaultStore.create(it, "Coffre-2026", 1_000) }
        index.writeBytes(File(other, VaultStore.INDEX).readBytes())
        try { VaultStore.unlock(dir, "Coffre-2026"); fail("index d'un autre coffre accepté") } catch (_: VaultCorruptedException) { }
    }

    @Test fun `coffre - deux coffres identiques n'ont rien en commun, le vrai reglage est lent`() {
        val a = File(tmp.root, "a").also { VaultStore.create(it, "Coffre-2026", 1_000) }
        val b = File(tmp.root, "b").also { VaultStore.create(it, "Coffre-2026", 1_000) }
        val ja = org.json.JSONObject(File(a, VaultStore.HEADER).readText())
        val jb = org.json.JSONObject(File(b, VaultStore.HEADER).readText())
        for (k in listOf("salt", "key")) assertFalse(k, ja.getString(k) == jb.getString(k))
        assertTrue(VaultStore.DEFAULT_ITERATIONS >= 210_000)
    }

    @Test fun `sauvegarde - journaux abimes, on repart sans planter`() {
        val dir = tmp.newFolder("backup")
        val f = file(tmp.root, "photo.jpg")
        BackupIndex(dir).markDone("nas", f)
        File(dir, "backup-pending.json").writeText("{\"dest\":")
        File(dir, "backup-history.json").writeText("pas du JSON")
        File(dir, "backup-done.log").appendText("ligne coupée")
        val again = BackupIndex(dir)
        assertTrue(again.isDone("nas", f))
        assertFalse(again.isDone("autre", f))
        assertNull(again.pending())
        assertTrue(again.history().isEmpty())
        // Un fichier modifié repart.
        f.appendText("!")
        assertFalse(again.isDone("nas", f))
    }

    @Test fun `appareils appaires - fichier abime, personne n'a acces`() {
        val f = File(tmp.root, "clients.json")
        val token = "jeton"
        LinkRegistry(f).add(LinkClient("tv", "TV", "tv", LinkRegistry.hash(token), 1))
        assertNotNull(LinkRegistry(f).find(token))
        for (bad in listOf("", "[", "[{}]", "[{\"id\":\"x\"}]", "{}")) {
            f.writeText(bad)
            val r = LinkRegistry(f)
            assertNull("« $bad »", r.find(token))
            assertTrue("« $bad »", r.all().isEmpty())
        }
    }
}
