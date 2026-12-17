package be.elbejjati.filezz.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Environment
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import be.elbejjati.filezz.app.data.BackupConfig
import be.elbejjati.filezz.app.data.ConnType
import be.elbejjati.filezz.app.data.DualPaneMode
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.data.RemoteConn
import be.elbejjati.filezz.app.data.SmbServer
import be.elbejjati.filezz.app.data.SortBy
import be.elbejjati.filezz.app.data.Storage
import be.elbejjati.filezz.app.server.ServerState
import be.elbejjati.filezz.app.server.TransferService
import be.elbejjati.filezz.app.util.AppLanguage
import be.elbejjati.filezz.app.util.Device
import be.elbejjati.filezz.app.util.I18n
import be.elbejjati.filezz.app.util.tr
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Captures de la fiche Google Play, une langue par passage (workflow `store-shots.yml`, argument `shots`) :
 * 1) `StoreShotsSetup` enregistre la langue et prépare des fichiers de démonstration (sans ouvrir l'app),
 * 2) `StoreShotsTest`, lancé dans un nouveau processus, ouvre Filezz dans cette langue et prend les captures
 *    dans `Android/data/be.elbejjati.filezz.app/files/shots/<langue>/`. Ignorés par les tests E2E ordinaires.
 */
private val args get() = InstrumentationRegistry.getArguments()
private val shotsLang: String? get() = args.getString("shots")
private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
/** Dans l'espace de l'app (Android/data) : ni l'explorateur ni l'analyse ne le montrent sur les captures. */
private val shotsRoot get() = ctx.getExternalFilesDir("shots")!!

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
            backup = BackupConfig()
            // Connexions réelles pour que la liste affiche « en ligne » : le serveur de Filezz lui-même (FTP, SFTP, démarré
            // à la capture 3) et, sur le runner (10.0.2.2), Samba et WebDAV lancés par le workflow.
            remotes = listOf(
                RemoteConn(type = ConnType.SFTP, label = "PC", host = "127.0.0.1", port = 2222, user = "filezz", password = "Kx7p-2Qam"),
                RemoteConn(type = ConnType.WEBDAV, label = "Nextcloud", host = "10.0.2.2", port = 8081, secure = false, user = "filezz", password = "filezz-dav"),
                RemoteConn(type = ConnType.FTP, label = "Raspberry Pi", host = "127.0.0.1", port = 2121, user = "filezz", password = "Kx7p-2Qam"),
            )
            smbServers = listOf(SmbServer(label = "NAS", host = "10.0.2.2", user = "filezz", password = "filezz-smb"))
        }
        demoFiles()
    }

    /** Photos (dégradés dessinés ici) dans DCIM/Camera et quelques documents dans Download. */
    private fun demoFiles() {
        val root = Environment.getExternalStorageDirectory()
        val camera = File(root, "DCIM/Camera").apply { mkdirs() }
        val skies = listOf(
            0xFF2B59FF to 0xFFF26B1D, 0xFF0E9F6E to 0xFFFFF3D1, 0xFF7038D8 to 0xFFFFEDE2, 0xFF0B6E99 to 0xFFE0F2FB,
            0xFFD9520B to 0xFF1D3FD1, 0xFF3A8419 to 0xFFDFF4EF, 0xFFA86A0C to 0xFF2B59FF, 0xFF0F1218 to 0xFFF26B1D,
        )
        skies.forEachIndexed { i, (a, b) ->
            val f = File(camera, "IMG_20260712_%02d%02d%02d.jpg".format(9 + i, 12 + i * 3, 30 + i))
            if (f.exists()) return@forEachIndexed
            val bmp = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawRect(0f, 0f, 1200f, 900f, Paint().apply { shader = LinearGradient(0f, 0f, 0f, 900f, a.toInt(), b.toInt(), Shader.TileMode.CLAMP) })
            val hill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 }
            c.drawCircle(300f + i * 60, 1100f, 520f, hill)
            c.drawCircle(950f - i * 40, 1200f, 600f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88000000.toInt() })
            c.drawCircle(900f - i * 70, 220f, 70f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt() })
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            f.setLastModified(System.currentTimeMillis() - i * 86_400_000L)
        }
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

    /** En cas d'échec, une capture de l'écran du moment aide à comprendre. */
    private fun step(name: String, block: () -> Unit) = try { block() } catch (e: Throwable) { shot("err-$name", 300); throw e }

    private fun phone() {
        shot("1-home", 3_000)

        step("explorer") {
            openFolder("DCIM", "Camera")
            compose.waitForText("IMG_20260712_091230.jpg", timeout = 15_000)
            shot("2-explorer", 3_000)
        }

        step("transfer") {
            startServer()
            shot("3-transfer")
        }

        step("analysis") {
            tap(tr("Accueil"))
            tap(tr("Analyse"))
            compose.waitForText(tr("Dossiers les plus lourds"), timeout = 90_000)
            shot("4-analysis")
            back()
        }

        step("connections") {
            tap(tr("Connexions"))
            compose.waitForText("Nextcloud", timeout = 15_000)
            compose.waitUntil(40_000) { !has(tr("Connexion…")) }
            shot("5-connections")
            back()
        }

        step("dark") {
            TestEnv.shell("cmd uimode night yes")
            Thread.sleep(3_000)
            compose.waitForIdle()
            openFolder("Download")
            compose.waitForText("Video_0712.mp4", timeout = 15_000)
            shot("6-dark", 2_500)
        }
    }

    private fun tv() {
        shot("1-home", 3_000)

        tap(tr("Fichiers"))
        compose.waitForText("DCIM", timeout = 15_000)
        shot("2-dual-pane", 2_500)

        startServer()
        shot("3-transfer")
    }
}
