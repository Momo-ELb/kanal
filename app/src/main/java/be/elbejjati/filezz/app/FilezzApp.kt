package be.elbejjati.filezz.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.video.VideoFrameDecoder
import org.apache.sshd.common.util.OsUtils
import org.apache.sshd.common.util.io.PathUtils
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Security

class FilezzApp : Application(), SingletonImageLoader.Factory {

    init {
        // MINA SSHD sur Android (voir docs/android.md de SSHD) : à faire avant de charger la moindre classe SSHD.
        runCatching {
            OsUtils.setAndroid(true)
            System.setProperty("user.name", "filezz")
            OsUtils.setCurrentUser("filezz")
        }
    }

    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(be.elbejjati.filezz.app.util.AppLanguage.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        configureSshd()
        installBouncyCastle()
        createChannels()
        be.elbejjati.filezz.app.server.LinkHub.init(this)
        // Copies déchiffrées du coffre laissées par un arrêt brutal : effacées au démarrage.
        runCatching { be.elbejjati.filezz.app.data.VaultSession.openCache(this).deleteRecursively() }
        be.elbejjati.filezz.app.backup.Backups.init(this)
        // Corbeille : efface ce qui y est depuis plus de 30 jours (si l'accès au stockage est déjà accordé).
        Thread {
            runCatching {
                if (be.elbejjati.filezz.app.util.Perms.hasAllFiles(this)) {
                    migrateFromKanal()
                    be.elbejjati.filezz.app.util.DeviceTrash.get(this).purgeExpired()
                }
            }
        }.apply { isDaemon = true; name = "filezz-trash-purge" }.start()
    }

    /**
     * L'app s'appelait Kanal : sa corbeille (`.KanalTrash` de chaque volume) et son coffre (`.KanalVault`) sont repris
     * tels quels sous le nouveau nom, sans rien recopier. Rien n'est fait si le dossier Filezz existe déjà.
     */
    private fun migrateFromKanal() {
        val roots = runCatching { be.elbejjati.filezz.app.data.Storage.volumes(this).map { it.root } }
            .getOrDefault(emptyList()).ifEmpty { listOf(be.elbejjati.filezz.app.data.Storage.internalRoot) }
        for (r in roots) {
            val old = java.io.File(r, ".KanalTrash")
            val now = java.io.File(r, be.elbejjati.filezz.app.data.TrashStore.DIR)
            if (old.isDirectory && !now.exists()) old.renameTo(now)
        }
        val root = be.elbejjati.filezz.app.data.Storage.internalRoot
        val oldVault = java.io.File(root, ".KanalVault")
        val vault = java.io.File(root, be.elbejjati.filezz.app.data.VaultStore.DIR)
        if (oldVault.isDirectory && !vault.exists()) oldVault.renameTo(vault)
    }

    /**
     * SSHD lit `user.home` et `user.dir`, absents sur Android : sans ça, ServerBuilder plante à l'initialisation
     * (ExceptionInInitializerError) et le serveur SFTP ne démarre pas. On les fait pointer vers le dossier privé de l'app.
     */
    private fun configureSshd() {
        runCatching {
            val home = filesDir.toPath()
            System.setProperty("user.home", home.toString())
            System.setProperty("user.dir", home.toString())
            PathUtils.setUserHomeFolderResolver { home }
            OsUtils.setCurrentWorkingDirectoryResolver { home }
        }
    }

    /**
     * Android embarque une version réduite de BouncyCastle sous le même nom « BC ».
     * On la remplace par la version complète pour que le serveur SFTP dispose de tous les algorithmes.
     */
    private fun installBouncyCastle() {
        runCatching {
            Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
            Security.addProvider(BouncyCastleProvider())
        }
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_SERVER,
            getString(R.string.channel_server),
            NotificationManager.IMPORTANCE_LOW,
        )
        channel.description = getString(R.string.channel_server_desc)
        nm.createNotificationChannel(channel)
        val received = NotificationChannel(CHANNEL_RECEIVED, getString(R.string.channel_received), NotificationManager.IMPORTANCE_DEFAULT)
        received.description = getString(R.string.channel_received_desc)
        nm.createNotificationChannel(received)
    }

    // Miniatures : images et vidéos (première image) dans l'explorateur.
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(VideoFrameDecoder.Factory()) }
            .build()

    companion object {
        const val CHANNEL_SERVER = "server"
        const val CHANNEL_RECEIVED = "received"
    }
}
