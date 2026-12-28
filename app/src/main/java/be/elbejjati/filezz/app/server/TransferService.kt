package be.elbejjati.filezz.app.server

import be.elbejjati.filezz.app.util.ltr
import be.elbejjati.filezz.app.util.tr

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import be.elbejjati.filezz.app.FilezzApp
import be.elbejjati.filezz.app.MainActivity
import be.elbejjati.filezz.app.R
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.data.ServerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.net.BindException

/** Service au premier plan qui fait tourner les serveurs FTP et SFTP tant que l'utilisateur ne les arrête pas. */
class TransferService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var ftp: FilezzFtp? = null
    private var sftp: FilezzSftp? = null
    @Volatile private var http: FilezzHttp? = null
    @Volatile private var destroyed = false
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Quick Share : « Accepter » / « Refuser » depuis la notification.
        if (intent?.action == ACTION_QS_ACCEPT || intent?.action == ACTION_QS_REJECT) {
            intent.getStringExtra(EXTRA_QS_ID)?.let { be.elbejjati.filezz.app.quickshare.QuickShareHub.answer(it, intent.action == ACTION_QS_ACCEPT) }
            if (!ServerState.ui.value.running && !ServerState.ui.value.starting) stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP) {
            stopEverything()
            stopSelf()
            return START_NOT_STICKY
        }
        goForeground(buildNotification(tr("Démarrage du serveur…")))
        val state = ServerState.ui.value
        when {
            !state.running && !state.starting -> startServers()
            state.running && http == null && linkWanted() -> addLink()
            state.running -> refreshNotification()
        }
        return START_NOT_STICKY
    }

    private fun goForeground(notification: Notification) {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    /**
     * Chaque serveur démarre à part : un port déjà pris ou un démarrage lent n'empêche pas les autres. La page web
     * passe en premier, car c'est elle qui sert l'appairage : le code s'affiche sans attendre le FTP ni le SFTP
     * (leur premier démarrage peut prendre plus d'une minute sur une TV).
     */
    private fun startServers() {
        ServerState.update { it.copy(starting = true, error = null) }
        scope.launch {
            val cfg = Prefs(this@TransferService).serverConfig()
            val errors = ArrayList<String>()
            val shared = File(cfg.root).isDirectory
            if (!shared) errors += tr("Le dossier partagé n'existe plus : %1\$s", cfg.root)
            if (shared && (cfg.httpEnabled || linkWanted())) {
                startHttp(cfg)?.let { errors += tr("Page web (port %1\$s) : %2\$s", cfg.httpPort, describe(it)) }
            }
            if (shared && cfg.ftpEnabled) {
                runCatching { FilezzFtp(cfg).also { it.start() } }
                    .onSuccess { ftp = it }
                    .onFailure { Log.e(TAG, "Démarrage FTP impossible", it); errors += tr("FTP (port %1\$s) : %2\$s", cfg.ftpPort, describe(it)) }
            }
            if (shared && cfg.sftpEnabled) {
                val key = File(filesDir, "sftp_host_key.pem").toPath()
                runCatching { FilezzSftp(cfg, key).also { it.start() } }
                    .onSuccess { sftp = it }
                    .onFailure { Log.e(TAG, "Démarrage SFTP impossible", it); errors += tr("SFTP (port %1\$s) : %2\$s", cfg.sftpPort, describe(it)) }
            }
            // Appairage ouvert pendant ce démarrage, page web désactivée : la liaison s'ajoute maintenant.
            if (shared && http == null && !cfg.httpEnabled && linkWanted()) startHttp(cfg)
            // Arrêté pendant le démarrage : ne rien laisser tourner sans service (les ports resteraient pris).
            if (destroyed) { stopServers(); return@launch }
            var quickShare = false
            if (shared && cfg.quickShare) {
                runCatching { be.elbejjati.filezz.app.quickshare.QuickShareHub.start(this@TransferService) }
                    .onSuccess { quickShare = true }
                    .onFailure { Log.e(TAG, "Démarrage de Quick Share impossible", it); errors += tr("Quick Share : %1\$s", describe(it)) }
            }
            val ok = ftp != null || sftp != null || http != null || quickShare
            ServerState.update {
                it.copy(
                    running = ok,
                    starting = false,
                    ip = Net.localIp(),
                    ftpPort = if (ftp != null) cfg.ftpPort else null,
                    sftpPort = if (sftp != null) cfg.sftpPort else null,
                    quickShare = quickShare,
                    startedAt = System.currentTimeMillis(),
                    error = errors.joinToString("\n").ifEmpty { null },
                    clients = emptyList(),
                )
            }
            if (ok) {
                acquireLocks()
                watchNetwork()
                refreshNotification()
            } else {
                stopForegroundCompat()
                stopSelf()
            }
        }
    }

    /** Un appareil appairé, ou un appairage en cours : la liaison doit répondre même si la page web est désactivée. */
    private fun linkWanted() = LinkHub.pairing.session.value != null || LinkHub.registry.all().isNotEmpty()

    /**
     * Page web et liaison entre appareils Filezz. Port déjà pris par une autre app : l'un des suivants (l'annonce sur
     * le Wi-Fi, le QR code et l'adresse affichée donnent le bon). Renvoie la cause en cas d'échec.
     */
    @Synchronized private fun startHttp(cfg: ServerConfig): Throwable? {
        if (http != null) return null
        var cause: Throwable? = null
        for (port in (cfg.httpPort..(cfg.httpPort + SPARE_PORTS).coerceAtMost(65535)) + 0) {
            val server = FilezzHttp(
                File(cfg.root), port, Prefs.generateKey(),
                deviceName = deviceName(),
                listener = webListener,
                link = LinkHub.host(),
                web = cfg.httpEnabled,
            )
            val failure = runCatching { server.start() }.exceptionOrNull()
            if (failure == null) {
                if (destroyed) { server.stop(); return null }
                http = server
                ServerState.update { it.copy(ip = Net.localIp(), httpPort = server.localPort, httpKey = if (cfg.httpEnabled) server.key else null) }
                // Les autres Filezz du Wi-Fi voient cet appareil (appairage, envoi, télécommande).
                LinkHub.advertise(server.localPort)
                return null
            }
            Log.w(TAG, "Page web impossible sur le port $port", failure)
            cause = cause ?: failure
            if (failure !is BindException) break
        }
        return cause
    }

    /** « Appairer un appareil » alors que le serveur tourne déjà sans page web : la liaison s'ajoute. */
    private fun addLink() {
        scope.launch {
            val cfg = Prefs(this@TransferService).serverConfig()
            startHttp(cfg)?.let { e -> ServerState.update { it.copy(error = tr("Page web (port %1\$s) : %2\$s", cfg.httpPort, describe(e))) } }
            refreshNotification()
        }
    }

    /** Visiteurs et fichiers de la page web, dans l'activité de l'écran Transfert. */
    private val webListener = object : FilezzHttp.Listener {
        override fun onClient(address: String, userAgent: String?) {
            val filezz = userAgent?.startsWith("Filezz · ") == true
            val id = (if (filezz) "filezz-" else "web-") + address
            if (ServerState.ui.value.clients.any { it.id == id }) return
            ServerState.clientConnected(
                Client(id, address, if (filezz) "Filezz" else tr("Web"), if (filezz) userAgent!!.removePrefix("Filezz · ") else browser(userAgent), System.currentTimeMillis()),
            )
        }

        override fun onTransfer(name: String, incoming: Boolean, size: Long, address: String) {
            ServerState.event(TransferEvent(name, incoming, size, System.currentTimeMillis(), address))
        }
    }

    private fun browser(ua: String?): String? {
        val u = ua ?: return null
        val name = when {
            "Edg/" in u -> "Edge"
            "OPR/" in u -> "Opera"
            "Firefox/" in u -> "Firefox"
            "Chrome/" in u -> "Chrome"
            "Safari/" in u -> "Safari"
            else -> tr("Navigateur")
        }
        val os = when {
            "iPhone" in u -> "iPhone"
            "iPad" in u -> "iPad"
            "Android" in u -> "Android"
            "Windows" in u -> "Windows"
            "Mac OS" in u -> "Mac"
            "Linux" in u -> "Linux"
            else -> null
        }
        return listOfNotNull(name, os).joinToString(" · ")
    }

    private fun deviceName(): String =
        runCatching { android.provider.Settings.Global.getString(contentResolver, "device_name") }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"

    /** Cause première lisible, ex. « BindException : Address already in use ». */
    private fun describe(t: Throwable): String {
        var root = t
        while (root.cause != null && root.cause !== root) root = root.cause!!
        val msg = root.message?.takeIf { it.isNotBlank() }
        return if (msg != null) "${root.javaClass.simpleName} : $msg" else root.javaClass.simpleName
    }

    private fun refreshNotification() {
        val s = ServerState.ui.value
        val ip = s.ip ?: tr("pas de réseau local")
        val parts = buildList {
            s.webUrl()?.let { add(ltr(it.removePrefix("http://"))) }
            s.ftpPort?.let { add(ltr("ftp://$ip:$it")) }
            s.sftpPort?.let { add(ltr("sftp://$ip:$it")) }
            if (s.quickShare) add("Quick Share")
        }
        val n = buildNotification(parts.joinToString("  ·  "))
        if (NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            runCatching { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, n) }
        }
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_TRANSFER),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, TransferService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, FilezzApp.CHANNEL_SERVER)
            .setSmallIcon(R.drawable.ic_stat_filezz)
            .setContentTitle(tr("Serveur Filezz actif"))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setColor(ContextCompat.getColor(this, R.color.filezz_accent))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, tr("Arrêter"), stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifiLock = wm?.createWifiLock(mode, "filezz:server")?.apply { setReferenceCounted(false); acquire() }
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "filezz:server").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun watchNetwork() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = onNetworkChange()
            override fun onAvailable(network: Network) = onNetworkChange()
            override fun onLost(network: Network) = onNetworkChange()
        }
        runCatching { cm.registerDefaultNetworkCallback(cb) }.onSuccess { networkCallback = cb }
    }

    private fun onNetworkChange() {
        val ip = Net.localIp()
        if (ip != ServerState.ui.value.ip) {
            ServerState.update { it.copy(ip = ip) }
            refreshNotification()
        }
    }

    private fun stopServers() {
        ftp?.stop(); ftp = null
        sftp?.stop(); sftp = null
        http?.stop(); http = null
    }

    private fun stopEverything() {
        stopServers()
        LinkHub.stopAdvertising()
        LinkHub.pairing.stop()
        be.elbejjati.filezz.app.quickshare.QuickShareHub.stop()
        runCatching { wifiLock?.release() }; wifiLock = null
        runCatching { wakeLock?.release() }; wakeLock = null
        networkCallback?.let { cb ->
            runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
        ServerState.reset()
        stopForegroundCompat()
    }

    private fun stopForegroundCompat() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        destroyed = true
        stopEverything()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "be.elbejjati.filezz.app.STOP_SERVER"
        const val ACTION_QS_ACCEPT = "be.elbejjati.filezz.app.QUICKSHARE_ACCEPT"
        const val ACTION_QS_REJECT = "be.elbejjati.filezz.app.QUICKSHARE_REJECT"
        const val EXTRA_QS_ID = "quickshare_id"
        private const val TAG = "FilezzServer"
        private const val NOTIFICATION_ID = 42
        /** Ports essayés après celui des réglages, s'il est déjà pris ; ensuite, n'importe quel port libre. */
        private const val SPARE_PORTS = 10

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, TransferService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, TransferService::class.java))
        }
    }
}
