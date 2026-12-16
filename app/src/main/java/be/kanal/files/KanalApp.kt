package be.kanal.files

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.video.VideoFrameDecoder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Security

class KanalApp : Application(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        installBouncyCastle()
        createChannels()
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
    }

    // Miniatures : images et vidéos (première image) dans l'explorateur.
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(VideoFrameDecoder.Factory()) }
            .build()

    companion object {
        const val CHANNEL_SERVER = "server"
    }
}
