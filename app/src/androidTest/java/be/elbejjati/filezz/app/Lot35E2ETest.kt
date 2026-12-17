package be.elbejjati.filezz.app

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import be.elbejjati.filezz.app.backup.Backups
import be.elbejjati.filezz.app.data.BackupConfig
import be.elbejjati.filezz.app.data.ConnType
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.data.RemoteConn
import be.elbejjati.filezz.app.data.Remotes
import be.elbejjati.filezz.app.data.Storage
import be.elbejjati.filezz.app.data.VaultBiometric
import be.elbejjati.filezz.app.data.VaultSession
import be.elbejjati.filezz.app.server.LinkHub
import be.elbejjati.filezz.app.server.ServerState
import be.elbejjati.filezz.app.server.TransferService
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Lot 5 de bout en bout : coffre chiffré (créer, mettre un fichier et un dossier au coffre depuis l'explorateur,
 * ouvrir et modifier une copie, verrouiller, mauvais puis bon mot de passe, sortir du coffre) et sauvegarde
 * automatique (destination choisie sur le serveur FTP de Filezz lui-même, dossier ajouté depuis l'explorateur,
 * sauvegarder maintenant, seuls les nouveaux fichiers repartent, tâche planifiée, destination injoignable).
 */
@RunWith(AndroidJUnit4::class)
class Lot35E2ETest {

    companion object {
        const val PW = "Coffre-e2e-2026"
        const val USER = "e2e"
        const val PASS = "Filezz-e2e-2026"
        private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext

        @JvmStatic @BeforeClass fun setUpClass() {
            TestEnv.grantPermissions()
            Prefs(ctx).apply {
                grid = false
                showHidden = false
                foldersFirst = true
                sortBy = be.elbejjati.filezz.app.data.SortBy.NAME
                sortAsc = true
                ftpEnabled = true
                sftpEnabled = false
                httpEnabled = false
                ftpPort = 2121
                user = USER
                password = PASS
                anonymous = false
                rootPath = Storage.internalRoot.absolutePath
                remotes = emptyList()
                smbServers = emptyList()
                backup = BackupConfig()
            }
        }

        @JvmStatic @AfterClass fun cleanup() {
            TestEnv.testRoot.deleteRecursively()
            VaultSession.dir.deleteRecursively()
            Prefs(ctx).apply { remotes = emptyList(); backup = BackupConfig() }
            WorkManager.getInstance(ctx).cancelAllWork()
        }
    }

    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val dir: File get() = TestEnv.testRoot
    private val prefs get() = Prefs(ctx)

    @Before fun setUp() {
        runBlocking { VaultSession.lockNow(ctx) }
        VaultSession.dir.deleteRecursively()
        VaultBiometric.disable(ctx)
        File(ctx.filesDir, "backup").deleteRecursively()
        prefs.backup = BackupConfig()
        TestEnv.freshTestDir()
        File(dir, "Cible/plan.txt").writeText("Plan du rez")
        compose.waitForText("Catégories")
    }

    @After fun tearDown() {
        runBlocking { VaultSession.lockNow(ctx) }
        prefs.remotes.forEach { Remotes.forget(it.id) }
        prefs.remotes = emptyList()
        prefs.backup = BackupConfig()
        if (ServerState.ui.value.running) {
            TransferService.stop(compose.activity)
            compose.waitUntil(10_000) { !ServerState.ui.value.running }
        }
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    /** Pas de passe de sauvegarde en cours (le bouton « Sauvegarder maintenant » est alors grisé). */
    private fun idle() = compose.waitUntil(30_000) { !Backups.state.value.active }

    private fun type(label: String, text: String) {
        compose.onNode(hasSetTextAction() and hasText(label)).performScrollTo().performTextInput(text)
    }

    private fun openTestDir() {
        compose.onNode(clickable("Accueil")).performClick()
        compose.waitForText("Catégories")
        compose.onNode(hasText("Stockage interne") and hasClickAction()).performClick()
        compose.waitForText(TestEnv.TEST_DIR)
        compose.onNodeWithText(TestEnv.TEST_DIR).performClick()
        compose.waitForText("a.txt")
    }

    private fun toVault(name: String) {
        compose.onNodeWithText(name).performTouchInput { longClick() }
        compose.waitForText("sélectionné", substring = true)
        compose.onNode(clickable("Plus")).performClick()
        compose.onNode(clickable("Mettre au coffre")).performClick()
        compose.waitForText("Mettre « $name » au coffre ?")
        compose.onNode(dialogButton("Mettre au coffre")).performClick()
    }

    private fun vaultHasNoClearText(vararg needles: String) {
        VaultSession.dir.walkTopDown().filter { it.isFile }.forEach { f ->
            val text = String(f.readBytes(), Charsets.ISO_8859_1)
            needles.forEach { n -> assertFalse("« $n » en clair dans ${f.name}", text.contains(n)) }
        }
    }

    // --- Coffre ----------------------------------------------------------------------------------

    @Test fun coffreCreerRemplirOuvrirSortir() {
        openTestDir()

        // 1) Mettre a.txt au coffre : il n'existe pas encore, on le crée.
        toVault("a.txt")
        compose.waitForText("Crée ton coffre")
        type("Mot de passe du coffre", PW)
        type("Confirme le mot de passe", PW)
        compose.onNode(clickable("Créer le coffre")).performClick()
        compose.waitUntil(30_000) { !File(dir, "a.txt").exists() }
        compose.waitForText("a.txt", timeout = 10_000)
        compose.waitForText("chiffré", substring = true)
        vaultHasNoClearText("Bonjour de Filezz", "a.txt")

        // 2) Coffre déjà ouvert : le dossier Cible y part directement, avec son contenu.
        back()
        compose.waitForText("Cible")
        compose.waitForNoText("a.txt")
        toVault("Cible")
        compose.waitUntil(20_000) { !File(dir, "Cible").exists() }
        compose.waitForText("1 fichier")
        compose.onNodeWithText("Cible").performClick()
        compose.waitForText("plan.txt")
        back()
        compose.waitForText("a.txt")
        vaultHasNoClearText("Plan du rez", "plan.txt", "Cible")

        // 3) Ouvrir la copie dans l'éditeur, la modifier : elle est rechiffrée au retour.
        compose.onNodeWithText("a.txt").performClick()
        compose.waitForText("Enregistrer", timeout = 10_000)
        compose.onNode(hasSetTextAction()).performTextInput("Note : ")
        compose.waitForText("Modifié", substring = true)
        compose.onNode(clickable("Enregistrer")).performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Modifié", substring = true)).fetchSemanticsNodes().isEmpty() }
        back()
        compose.waitForText("a.txt")
        compose.waitUntil(10_000) { (VaultSession.store.value?.entries()?.firstOrNull { it.name == "a.txt" }?.size ?: 0L) > 17L }

        // 4) Verrouiller, mauvais mot de passe refusé, bon mot de passe accepté.
        compose.onNodeWithContentDescription("Verrouiller").performClick()
        compose.waitForText("Coffre verrouillé")
        compose.waitUntil(5_000) { !VaultSession.openCache(ctx).exists() }
        type("Mot de passe du coffre", "pas-le-bon")
        compose.onNode(clickable("Ouvrir")).performClick()
        compose.waitForText("Mot de passe incorrect", timeout = 15_000)
        compose.onNode(hasSetTextAction() and hasText("Mot de passe du coffre")).performTextClearance()
        type("Mot de passe du coffre", PW)
        compose.onNode(clickable("Ouvrir")).performClick()
        compose.waitForText("a.txt", timeout = 15_000)

        // 5) Sortir a.txt du coffre : il revient à sa place, avec la modification.
        compose.onNodeWithContentDescription("Options pour a.txt").performClick()
        compose.onNode(clickable("Sortir du coffre")).performClick()
        compose.waitUntil(10_000) { File(dir, "a.txt").length() > 17L }
        val text = File(dir, "a.txt").readText()
        assertTrue(text, text.contains("Note : ") && text.contains("Bonjour de Filezz"))
        compose.waitForNoText("a.txt")
        assertEquals(1, VaultSession.store.value?.entries()?.size)
        back()
        compose.waitForText("a.txt")
    }

    // --- Sauvegarde ------------------------------------------------------------------------------

    @Test fun sauvegardeVersLeServeurDeFilezz() {
        val photos = File(dir, "photos").apply { mkdirs() }
        File(photos, "p1.jpg").writeBytes(ByteArray(120_000) { (it % 251).toByte() })
        File(photos, "p2.jpg").writeBytes(ByteArray(80_000) { (it % 13).toByte() })
        File(photos, "Été").mkdirs()
        File(photos, "Été/p3.jpg").writeText("photo d’été")
        File(photos, ".cache").mkdirs()
        File(photos, ".cache/x.tmp").writeText("caché")
        compose.runOnUiThread { TransferService.start(compose.activity) }
        compose.waitUntil(30_000) { ServerState.ui.value.running }
        prefs.saveRemote(RemoteConn(type = ConnType.FTP, label = "NAS-E2E", host = "127.0.0.1", port = 2121, user = USER, password = PASS))

        // 1) Accueil › Sauvegarde › Choisir : 0-FilezzTest, nouveau dossier « nas ».
        compose.onNode(clickable("Sauvegarde")).performScrollTo().performClick()
        compose.waitForText("Pas encore prête")
        compose.onNode(clickable("Choisir")).performClick()
        compose.waitForText("Où sauvegarder ?")
        compose.waitForText(TestEnv.TEST_DIR, timeout = 15_000)
        compose.onNode(hasText(TestEnv.TEST_DIR) and hasClickAction()).performScrollTo().performClick()
        compose.waitForText("Nouveau dossier", timeout = 15_000)
        compose.onNode(clickable("Nouveau dossier")).performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).performTextInput("nas")
        compose.onNode(dialogButton("Créer")).performClick()
        compose.waitForText("Sauvegarder dans « nas »", timeout = 15_000)
        // Le bouton n'est actif qu'une fois le nouveau dossier relu.
        compose.waitForText("Aucun sous-dossier", timeout = 15_000)
        compose.onNode(clickable("Sauvegarder dans « nas »")).performClick()
        compose.waitForText("NAS-E2E · FTP")
        val device = LinkHub.deviceName(ctx).replace('/', '-').trim()
        assertEquals("${TestEnv.TEST_DIR}/nas/$device", prefs.backup.remoteDir)

        // 2) Le dossier « photos » ajouté depuis l'explorateur (menu du dossier).
        back()
        compose.waitForText("Catégories")
        openTestDir()
        compose.onNodeWithContentDescription("Options pour photos").performClick()
        compose.onNode(clickable("Sauvegarder automatiquement")).performClick()
        compose.waitForText("Sauvegarde automatique")
        compose.waitUntil(5_000) { photos.absolutePath in prefs.backup.sources }

        // 3) Sauvegarder maintenant : les trois photos partent, pas le dossier caché.
        val remote = File(dir, "nas/$device/${TestEnv.TEST_DIR}/photos")
        idle()
        compose.onNode(clickable("Sauvegarder maintenant")).performScrollTo().performClick()
        compose.waitUntil(30_000) { File(remote, "p1.jpg").length() == 120_000L && File(remote, "p2.jpg").length() == 80_000L && File(remote, "Été/p3.jpg").isFile }
        compose.waitForText("À jour", timeout = 15_000)
        compose.waitForText("3 fichiers", substring = true)
        assertFalse(File(remote, ".cache").exists())

        // 4) Une nouvelle photo : elle seule repart.
        File(photos, "p4.jpg").writeText("nouvelle")
        idle()
        compose.onNode(clickable("Sauvegarder maintenant")).performScrollTo().performClick()
        compose.waitUntil(30_000) { File(remote, "p4.jpg").isFile }
        compose.waitForText("1 fichier,", substring = true, timeout = 15_000)
        assertFalse(File(remote, "p1 (2).jpg").exists())
        assertEquals(setOf("p1.jpg", "p2.jpg", "p4.jpg", "Été"), remote.list()!!.toSet())

        // 5) Activer : tâche planifiée toutes les 15 minutes ; désactiver : annulée.
        compose.onNode(hasContentDescription("Sauvegarde automatique") and isToggleable()).performClick()
        compose.waitUntil(5_000) { prefs.backup.enabled }
        compose.waitUntil(10_000) {
            WorkManager.getInstance(ctx).getWorkInfosForUniqueWork("filezz-backup").get().any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }
        }
        compose.onNode(hasContentDescription("Sauvegarde automatique") and isToggleable()).performClick()
        compose.waitUntil(5_000) { !prefs.backup.enabled }
        compose.waitUntil(10_000) {
            WorkManager.getInstance(ctx).getWorkInfosForUniqueWork("filezz-backup").get().none { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }
        }

        // 6) Serveur arrêté : la sauvegarde attend la destination, sans rien noter.
        TransferService.stop(compose.activity)
        compose.waitUntil(10_000) { !ServerState.ui.value.running }
        File(photos, "p5.jpg").writeText("plus tard")
        idle()
        compose.onNode(clickable("Sauvegarder maintenant")).performScrollTo().performClick()
        compose.waitForText("En attente de la destination", timeout = 30_000)
        assertFalse(File(remote, "p5.jpg").exists())
        // Ouverte depuis l'explorateur : Retour y ramène.
        back()
        compose.waitForText("photos")
    }
}
