package be.elbejjati.filezz.app

import android.graphics.Bitmap
import android.os.Environment
import android.view.WindowManager
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import be.elbejjati.filezz.app.backup.Backups
import be.elbejjati.filezz.app.data.BackupConfig
import be.elbejjati.filezz.app.data.ConnType
import be.elbejjati.filezz.app.data.DualPaneMode
import be.elbejjati.filezz.app.data.LinkApi
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.data.RemoteConn
import be.elbejjati.filezz.app.data.Remotes
import be.elbejjati.filezz.app.data.SmbServer
import be.elbejjati.filezz.app.data.SortBy
import be.elbejjati.filezz.app.data.Storage
import be.elbejjati.filezz.app.data.VaultSession
import be.elbejjati.filezz.app.data.VaultStore
import be.elbejjati.filezz.app.server.LinkHub
import be.elbejjati.filezz.app.server.LinkIdentity
import be.elbejjati.filezz.app.server.ServerState
import be.elbejjati.filezz.app.server.TransferService
import be.elbejjati.filezz.app.util.AppLanguage
import be.elbejjati.filezz.app.util.Device
import be.elbejjati.filezz.app.util.I18n
import be.elbejjati.filezz.app.util.tr
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Captures de la fiche Google Play, une langue par passage (workflow `store-shots.yml`, argument `shots`) :
 * 1) `StoreShotsSetup` enregistre la langue et prépare des fichiers de démonstration (sans ouvrir l'app) ; les photos
 *    (`store/art/photos`) et les gros fichiers sont posés par `store-shots.sh`,
 * 2) `StoreShotsTest`, lancé dans un nouveau processus, ouvre Filezz dans cette langue et prend les captures
 *    dans `files/shots/<langue>/` de l'app. Ignorés par les tests E2E ordinaires.
 */
private val args get() = InstrumentationRegistry.getArguments()
private val shotsLang: String? get() = args.getString("shots")
private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
/** Dans l'espace privé de l'app : ni l'explorateur ni l'analyse ne le montrent ; `store-shots.sh` le relit par `run-as`. */
private val shotsRoot get() = File(ctx.filesDir, "shots").apply { mkdirs() }
/** Première photo dans l'ordre des noms (la liste ne compose que ce qui est à l'écran). */
private const val FIRST_PHOTO = "IMG_20261112_190020.jpg"
private const val VAULT_PW = "Coffre-2026"

/** Noms de démonstration dans la langue de la capture : la TV appairée, puis les papiers du coffre. */
private val demoNames = mapOf(
    "fr" to listOf("TV du salon", "Passeport.pdf", "Carte d’identité.jpg", "Contrat de travail.pdf", "Impôts 2026.pdf", "Assurance maison.pdf", "Bulletins de paie.zip"),
    "en" to listOf("Living room TV", "Passport.pdf", "ID card.jpg", "Work contract.pdf", "Taxes 2026.pdf", "Home insurance.pdf", "Payslips.zip"),
    "nl" to listOf("Tv woonkamer", "Paspoort.pdf", "Identiteitskaart.jpg", "Arbeidscontract.pdf", "Belastingen 2026.pdf", "Woningverzekering.pdf", "Loonbrieven.zip"),
    "tr" to listOf("Salon TV", "Pasaport.pdf", "Kimlik kartı.jpg", "İş sözleşmesi.pdf", "Vergi 2026.pdf", "Konut sigortası.pdf", "Maaş bordroları.zip"),
    "ru" to listOf("ТВ в гостиной", "Паспорт.pdf", "Удостоверение.jpg", "Трудовой договор.pdf", "Налоги 2026.pdf", "Страховка дома.pdf", "Расчётные листки.zip"),
    "ar" to listOf("تلفاز الصالون", "جواز السفر.pdf", "بطاقة الهوية.jpg", "عقد العمل.pdf", "الضرائب 2026.pdf", "تأمين المنزل.pdf", "كشوف الراتب.zip"),
    "pt" to listOf("TV da sala", "Passaporte.pdf", "Identidade.jpg", "Contrato de trabalho.pdf", "Imposto de renda 2026.pdf", "Seguro da casa.pdf", "Holerites.zip"),
    "es" to listOf("Tele del salón", "Pasaporte.pdf", "Documento de identidad.jpg", "Contrato de trabajo.pdf", "Impuestos 2026.pdf", "Seguro del hogar.pdf", "Nóminas.zip"),
    "it" to listOf("TV del soggiorno", "Passaporto.pdf", "Carta d’identità.jpg", "Contratto di lavoro.pdf", "Tasse 2026.pdf", "Assicurazione casa.pdf", "Buste paga.zip"),
)

/** Adresse de box plausible si `store-shots.sh` a pu la créer sur l'émulateur, sinon l'adresse réelle du serveur. */
private fun host(nice: String, port: Int, real: String): String =
    if (runCatching { Socket().use { it.connect(InetSocketAddress(nice, port), 1_500) } }.isSuccess) nice else real

@RunWith(AndroidJUnit4::class)
class StoreShotsSetup {
    @Test fun prepare() {
        val lang = shotsLang
        assumeTrue("Captures de la fiche : argument « shots » absent", lang != null)
        TestEnv.shell("appops set --user 0 ${TestEnv.PKG} MANAGE_EXTERNAL_STORAGE allow")
        TestEnv.shell("pm grant ${TestEnv.PKG} android.permission.POST_NOTIFICATIONS")
        repeat(20) { if (!Environment.isExternalStorageManager()) Thread.sleep(250) }
        ctx.getSharedPreferences(AppLanguage.PREFS, 0).edit().putString(AppLanguage.KEY, lang).commit()
        Prefs(ctx).apply {
            grid = false
            showHidden = false
            foldersFirst = true
            sortBy = SortBy.NAME
            sortAsc = true
            dualPane = DualPaneMode.AUTO
            ftpEnabled = true
            sftpEnabled = true
            httpEnabled = true
            anonymous = false
            user = "filezz"
            password = "Kx7p-2Qam"
            rootPath = Storage.internalRoot.absolutePath
            // Connexions réelles pour que la liste affiche « en ligne » : le serveur de Filezz lui-même (FTP, SFTP, démarré
            // à la capture du transfert) et, sur le runner, Samba et WebDAV lancés par le workflow.
            // 192.168.1.x : alias posés par store-shots.sh ; le ping du port 445 du NAS dit s'ils sont en place.
            val nas = host("192.168.1.10", 445, "10.0.2.2")
            val alias = nas.startsWith("192.")
            val cloud = RemoteConn(type = ConnType.WEBDAV, label = "Nextcloud", host = if (alias) "192.168.1.10" else "10.0.2.2", port = 8081, secure = false, user = "filezz", password = "filezz-dav")
            remotes = listOf(
                RemoteConn(type = ConnType.SFTP, label = "PC", host = if (alias) "192.168.1.20" else "127.0.0.1", port = 2222, user = "filezz", password = "Kx7p-2Qam"),
                cloud,
                RemoteConn(type = ConnType.FTP, label = "Raspberry Pi", host = if (alias) "192.168.1.25" else "127.0.0.1", port = 2121, user = "filezz", password = "Kx7p-2Qam"),
            )
            // En majuscules : en turc, jcifs-ng met « filezz » en « FİLEZZ » et le serveur refuse (Samba ignore la casse).
            smbServers = listOf(SmbServer(label = "NAS", host = nas, user = "FILEZZ", password = "filezz-smb"))
            // Sauvegarde vers Nextcloud, pas encore activée : la capture l'active et attend « À jour ».
            runCatching { Remotes.create(cloud).use { it.delete("Photos", true) } }
            listOf("Documents", "Notes", "Agenda").forEach { d -> runCatching { Remotes.create(cloud).use { it.mkdir(d) } } }
            File(ctx.filesDir, "backup").deleteRecursively()
            val camera = File(Environment.getExternalStorageDirectory(), "DCIM/Camera")
            backup = BackupConfig(connId = cloud.id, remoteDir = "Photos", sources = listOf(camera.absolutePath))
        }
        LinkHub.registry.all().forEach { LinkHub.registry.remove(it.id) }
        demoFiles()
        vault(demoNames.getValue(lang!!).drop(1))
    }

    /** Coffre rempli, puis refermé : la capture l'ouvre avec le mot de passe. */
    private fun vault(names: List<String>) = runBlocking {
        VaultSession.dir.deleteRecursively()
        val sizes = listOf(1_842_133, 2_204_518, 604_221, 388_940, 911_006, 5_230_144)
        val tmp = File(ctx.cacheDir, "shots-vault").apply { deleteRecursively(); mkdirs() }
        val store = VaultStore.create(VaultSession.dir, VAULT_PW)
        names.forEachIndexed { i, n -> store.add(File(tmp, n).apply { writeBytes(ByteArray(sizes[i])) }) }
        store.lock()
        tmp.deleteRecursively()
        Unit
    }

    /** Quelques documents dans Download (les photos et les gros fichiers viennent de `store-shots.sh`). */
    private fun demoFiles() {
        val root = Environment.getExternalStorageDirectory()
        val download = File(root, "Download").apply { mkdirs() }
        mapOf(
            "Scan_2026-11-24.pdf" to 482_133, "Photos_2026.zip" to 24_871_440, "Podcast_042.mp3" to 38_220_112,
            "Budget_2026.xlsx" to 61_904, "Presentation.pptx" to 3_904_221, "Video_0712.mp4" to 148_552_104,
            "Notes.txt" to 2_311, "Filezz.apk" to 18_420_771,
        ).entries.forEachIndexed { i, (name, size) ->
            val f = File(download, name)
            if (!f.exists()) java.io.RandomAccessFile(f, "rw").use { it.setLength(size.toLong()) }
            f.setLastModified(System.currentTimeMillis() - i * 3_600_000L * 7)
        }
    }
}

@RunWith(AndroidJUnit4::class)
class StoreShotsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private lateinit var dir: File

    @Before fun setUp() {
        val lang = shotsLang
        assumeTrue("Captures de la fiche : argument « shots » absent", lang != null)
        assertEquals("Langue de l'app", lang, I18n.lang)
        dir = File(shotsRoot, lang!!).apply { deleteRecursively(); mkdirs() }
        compose.waitForText(tr("Catégories"), timeout = 30_000)
    }

    @After fun tearDown() {
        TestEnv.shell("cmd uimode night no")
        if (ServerState.ui.value.running) {
            TransferService.stop(ctx)
            compose.waitUntil(10_000) { !ServerState.ui.value.running }
        }
    }

    private fun shot(name: String, settle: Long = 1_500) {
        TestEnv.shell("am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS")
        compose.waitForIdle()
        Thread.sleep(settle)
        val bmp = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Touche le premier élément cliquable qui porte ce texte, après l'avoir fait défiler à l'écran si besoin. */
    private fun tap(text: String) {
        compose.waitUntil(15_000) { compose.onAllNodes(hasText(text) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        val node = compose.onAllNodes(hasText(text) and hasClickAction()).onFirst()
        runCatching { node.performScrollTo() }
        node.performClick()
        compose.waitForIdle()
    }

    private fun back() = compose.onAllNodes(hasContentDescription(tr("Retour"))).onFirst().performClick()

    private fun startServer() {
        tap(tr("Transfert"))
        compose.onAllNodes(hasText(tr("Démarrer le serveur")) and hasClickAction()).onFirst().performScrollTo().performClick()
        compose.waitUntil(20_000) { ServerState.ui.value.running }
        compose.waitForText(":2121", timeout = 20_000, substring = true)
    }

    @Test fun capture() {
        if (Device.isTv(ctx)) tv() else phone()
    }

    private fun has(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    /** Onglet Fichiers, racine du stockage interne (pastille « Interne »), puis [path] dossier par dossier. */
    private fun openFolder(vararg path: String) {
        tap(tr("Fichiers"))
        if (!has("Download") || !has("DCIM")) tap(tr("Interne"))
        compose.waitForText("DCIM", timeout = 15_000)
        path.forEach { tap(it) }
    }

    private val failed = mutableListOf<String>()

    /** Une étape ratée laisse une capture d'erreur et n'empêche pas les suivantes ; le test échoue à la fin. */
    private fun step(name: String, block: () -> Unit) = try {
        block()
    } catch (e: Throwable) {
        shot("err-$name", 300)
        failed += "$name : ${e.message?.lineSequence()?.firstOrNull()}"
        repeat(3) {
            if (!has(tr("Catégories"))) compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.waitForIdle()
        }
    }

    private fun home() {
        tap(tr("Accueil"))
        compose.waitForText(tr("Catégories"), timeout = 15_000)
        // L'accueil garde sa position : on remonte en haut.
        runCatching { compose.onAllNodes(hasText(tr("Stockage interne"))).onFirst().performScrollTo() }
    }

    private fun view(label: String) {
        compose.onAllNodes(hasContentDescription(label)).onFirst().performClick()
        compose.waitForIdle()
    }

    private fun phone() {
        val names = demoNames.getValue(shotsLang!!)
        val tv = names.first()

        step("transfer") {
            startServer()
            shot("3-transfer")
        }

        step("tv") {
            // L'émulateur s'appaire avec lui-même : il joue la TV du salon.
            val port = ServerState.ui.value.httpPort!!
            val code = LinkHub.pairing.start().code
            val ip = host("192.168.1.30", port, "127.0.0.1")
            val conn = LinkApi.pair(LinkApi.info(ip, port), code, LinkIdentity("shots", "Phone", "phone"))
            LinkHub.pairing.stop()
            Prefs(ctx).saveRemote(conn.copy(label = tv, kind = "tv"))
            home()
            tap(tr("Connexions"))
            compose.waitForText("Nextcloud", timeout = 15_000)
            compose.waitUntil(40_000) { !has(tr("Connexion…")) }
            shot("5-connections")
            tap(tv)
            compose.waitForText(tr("Envoyer des fichiers"), timeout = 15_000)
            compose.waitUntil(20_000) { !has(tr("Connexion…")) }
            shot("7-device")
            tap(tr("Télécommande"))
            shot("7-remote")
            back()
            compose.waitForText(tr("Envoyer des fichiers"), timeout = 15_000)
            back()
            compose.waitForText("Nextcloud", timeout = 15_000)
            back()
        }

        step("backup") {
            home()
            tap(tr("Sauvegarde"))
            compose.waitForText("Nextcloud", timeout = 15_000, substring = true)
            compose.onAllNodes(hasContentDescription(tr("Sauvegarde automatique")) and isToggleable()).onFirst().performClick()
            // La tâche périodique part aussitôt. On l'attend, puis on repart de zéro pour montrer une vraie première passe.
            runCatching { compose.waitForText(tr("À jour"), timeout = 25_000) }
            compose.waitUntil(60_000) { !Backups.state.value.active }
            File(ctx.filesDir, "backup").deleteRecursively()
            Prefs(ctx).remotes.first { it.type == ConnType.WEBDAV }.let { c -> runCatching { Remotes.create(c).use { it.delete("Photos", true) } } }
            tap(tr("Sauvegarder maintenant"))
            compose.waitUntil(60_000) { Backups.state.value.let { !it.active && (it.last?.sent ?: 0) > 0 } }
            compose.waitForText(tr("À jour"), timeout = 15_000)
            shot("8-backup")
            back()
        }

        step("analysis") {
            home()
            tap(tr("Analyse"))
            compose.waitForText(tr("Dossiers les plus lourds"), timeout = 90_000)
            shot("4-analysis")
            back()
        }

        step("home") {
            home()
            shot("1-home", 3_000)
        }

        step("explorer") {
            openFolder("DCIM", "Camera")
            compose.waitForText(FIRST_PHOTO, timeout = 15_000)
            view(tr("Grille"))
            shot("2-explorer", 4_000)
            val picks = listOf(FIRST_PHOTO, "IMG_20261119_103312.jpg", "IMG_20261122_181937.jpg")
            compose.onAllNodes(hasText(picks[0])).onFirst().performTouchInput { longClick() }
            compose.waitForIdle()
            picks.drop(1).forEach { compose.onAllNodes(hasText(it)).onFirst().performClick() }
            shot("2-selection", 2_000)
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.waitForIdle()
            view(tr("Liste"))
        }

        TestEnv.shell("cmd uimode night yes")
        Thread.sleep(3_000)
        compose.waitForIdle()

        step("dark") {
            openFolder("Download")
            compose.waitForText("Notes.txt", timeout = 15_000)
            shot("6-files-dark", 2_500)
            home()
            shot("6-home-dark", 2_500)
        }

        step("vault") {
            home()
            tap(tr("Coffre"))
            compose.waitForText(tr("Coffre verrouillé"), timeout = 15_000)
            compose.onAllNodes(hasSetTextAction() and hasText(tr("Mot de passe du coffre"))).onFirst().performTextInput(VAULT_PW)
            tap(tr("Ouvrir"))
            compose.waitForText(names[1], timeout = 30_000)
            // Filezz bloque les captures du coffre ouvert (FLAG_SECURE) : levé ici, dans le test, pour montrer l'écran sur la fiche.
            Thread.sleep(1_000)
            compose.runOnUiThread { compose.activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
            shot("6-vault", 2_500)
        }

        assertEquals("Étapes ratées", emptyList<String>(), failed)
    }

    private fun tv() {
        step("home") { shot("1-home", 3_000) }

        step("dual-pane") {
            tap(tr("Fichiers"))
            compose.waitForText("DCIM", timeout = 15_000)
            tap("DCIM")
            tap("Camera")
            compose.waitForText(FIRST_PHOTO, timeout = 30_000)
            view(tr("Grille"))
            val right = compose.onAllNodes(hasText("Download") and hasClickAction()).onLast()
            runCatching { right.performScrollTo() }
            right.performClick()
            compose.waitForText("Notes.txt", timeout = 30_000)
            shot("2-dual-pane", 6_000)
        }

        step("transfer") {
            startServer()
            shot("3-transfer")
        }

        step("pairing") {
            tap(tr("Appairer un appareil"))
            compose.waitUntil(30_000) { LinkHub.pairing.session.value != null }
            shot("4-pairing", 2_500)
        }

        assertEquals("Étapes ratées", emptyList<String>(), failed)
    }
}
