package be.elbejjati.filezz.app.server

import be.elbejjati.filezz.app.util.tr
import be.elbejjati.filezz.app.util.trn

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import be.elbejjati.filezz.app.FilezzApp
import be.elbejjati.filezz.app.MainActivity
import be.elbejjati.filezz.app.R
import be.elbejjati.filezz.app.data.LinkPeer
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.util.Device
import be.elbejjati.filezz.app.util.Intents
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Filezz Link côté Android : qui est cet appareil, ses appareils appairés, la session d'appairage,
 * et ce qu'il fait des demandes reçues (télécommande, fichiers reçus). Initialisé par [FilezzApp].
 */
object LinkHub {
    private const val TAG = "FilezzLink"
    const val SERVICE_TYPE = "_filezz._tcp."
    private lateinit var app: Context

    lateinit var registry: LinkRegistry
        private set
    lateinit var pairing: LinkPairing
        private set
    /** Demandes d'appairage venues du Wi-Fi, affichées par-dessus l'écran en cours (PairAskDialog). */
    lateinit var asks: PairAsks
        private set

    /** Filezz est au premier plan (MainActivity) : un code peut être montré. */
    @Volatile var visible = false

    /** Fichiers reçus (appareil appairé ou Quick Share) : bannière « 3 fichiers reçus · Ouvrir ». [dir] : dossier sur le disque. */
    data class Received(val count: Int, val folder: String, val from: String, val at: Long, val dir: String)

    /** Dernière touche de télécommande : qui pilote, et quand. */
    data class Remote(val from: String, val at: Long)

    /** Touches de la télécommande, lues par MainActivity quand Filezz est au premier plan. */
    val keys = MutableSharedFlow<String>(extraBufferCapacity = 64)
    private val _received = MutableStateFlow<Received?>(null)
    val received: StateFlow<Received?> = _received.asStateFlow()
    private val _remote = MutableStateFlow<Remote?>(null)
    val remote: StateFlow<Remote?> = _remote.asStateFlow()
    val paired = MutableSharedFlow<LinkClient>(extraBufferCapacity = 4)

    fun init(context: Context) {
        app = context.applicationContext
        registry = LinkRegistry(File(app.filesDir, "link_clients.json"))
        pairing = LinkPairing(registry)
        asks = PairAsks(pairing)
    }

    fun identity(): LinkIdentity = LinkIdentity(Prefs(app).deviceId, deviceName(app), kind(app))

    fun kind(context: Context): String = when {
        Device.isTv(context) -> LinkIdentity.TV
        context.resources.configuration.smallestScreenWidthDp >= 600 -> LinkIdentity.TABLET
        else -> LinkIdentity.PHONE
    }

    fun deviceName(context: Context): String =
        runCatching { Settings.Global.getString(context.contentResolver, "device_name") }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: runCatching { Settings.Secure.getString(context.contentResolver, "bluetooth_name") }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"

    fun consumeReceived() { _received.value = null }

    val events = object : LinkEvents {
        override fun onAsk(id: String, name: String, kind: String) = asks.ask(id, name, kind, visible)

        override fun onKey(key: String, from: LinkClient) {
            _remote.value = Remote(from.name, System.currentTimeMillis())
            keys.tryEmit(key)
        }

        override fun onReceived(count: Int, folder: String, from: LinkClient) {
            announceReceived(count, folder, receivedDir(folder), from.name)
        }

        override fun onPaired(client: LinkClient) {
            if (asks.current.value != null) {
                asks.close(paired = true)
                Intents.toast(app, tr("« %1\$s » appairé", client.name))
            }
            paired.tryEmit(client)
        }
    }

    fun host(): LinkHost = LinkHost(::identity, registry, pairing, events)

    /** Dossier local (dans le dossier partagé) où sont arrivés les fichiers. */
    fun receivedDir(folder: String): File = File(Prefs(app).rootPath, folder.trim('/'))

    /** Bannière dans Filezz et notification « N fichiers reçus de X ». */
    fun announceReceived(count: Int, folder: String, dir: File, from: String) {
        if (count <= 0) return
        _received.value = Received(count, folder, from, System.currentTimeMillis(), dir.absolutePath)
        notifyReceived(count, folder, dir, from)
    }

    private fun notifyReceived(count: Int, folder: String, dir: File, from: String) {
        val text = tr("%1\$s de %2\$s", trn(count, tr("1 fichier reçu"), tr("%1\$s fichiers reçus", count)), from)
        val open = PendingIntent.getActivity(
            app, 7,
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_TAB, MainActivity.OPEN_PREFIX + dir.absolutePath),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(app, FilezzApp.CHANNEL_RECEIVED)
            .setSmallIcon(R.drawable.ic_stat_filezz)
            .setContentTitle(text)
            .setContentText(folder)
            .setColor(ContextCompat.getColor(app, R.color.filezz_accent))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        if (NotificationManagerCompat.from(app).areNotificationsEnabled()) {
            runCatching { NotificationManagerCompat.from(app).notify(4242, n) }
        }
    }

    // --- Annonce sur le Wi-Fi (NSD / mDNS) -----------------------------------------------------

    private var registration: NsdManager.RegistrationListener? = null

    /** Le serveur tourne : on se signale aux autres Filezz du réseau (« _filezz._tcp »). */
    fun advertise(port: Int) {
        stopAdvertising()
        val nsd = app.getSystemService(NsdManager::class.java) ?: return
        val me = identity()
        val info = NsdServiceInfo().apply {
            serviceName = me.name.take(60)
            serviceType = SERVICE_TYPE
            setPort(port)
            setAttribute("id", me.id)
            setAttribute("kind", me.kind)
            setAttribute("v", "1")
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) { Log.i(TAG, "Annoncé : ${serviceInfo.serviceName}") }
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { Log.w(TAG, "Annonce impossible ($errorCode)") }
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l) }.onSuccess { registration = l }
    }

    fun stopAdvertising() {
        val l = registration ?: return
        registration = null
        runCatching { app.getSystemService(NsdManager::class.java)?.unregisterService(l) }
    }
}

/**
 * Recherche des autres Filezz sur le Wi-Fi (NSD). Les résolutions se font une par une
 * (contrainte de NsdManager avant Android 14).
 */
class LinkDiscovery(context: Context) {
    private val app = context.applicationContext
    private val nsd = app.getSystemService(NsdManager::class.java)
    private val _found = MutableStateFlow<List<LinkPeer>>(emptyList())
    val found: StateFlow<List<LinkPeer>> = _found.asStateFlow()
    private var listener: NsdManager.DiscoveryListener? = null
    private val queue = ConcurrentLinkedQueue<NsdServiceInfo>()
    private val resolving = AtomicBoolean(false)
    private val self = Prefs(app).deviceId

    fun start() {
        if (listener != null || nsd == null) return
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { listener = null }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceFound(info: NsdServiceInfo) { queue.add(info); next() }
            override fun onServiceLost(info: NsdServiceInfo) {
                _found.update { list -> list.filterNot { it.name == info.serviceName } }
            }
        }
        listener = l
        runCatching { nsd.discoverServices(LinkHub.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { listener = null }
    }

    @Suppress("DEPRECATION")
    private fun next() {
        if (nsd == null || !resolving.compareAndSet(false, true)) return
        val info = queue.poll() ?: run { resolving.set(false); return }
        runCatching {
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { done() }
                override fun onServiceResolved(s: NsdServiceInfo) {
                    val id = s.attributes["id"]?.toString(Charsets.UTF_8) ?: ""
                    val kind = s.attributes["kind"]?.toString(Charsets.UTF_8) ?: LinkIdentity.PHONE
                    val host = s.host?.hostAddress
                    if (id.isNotEmpty() && id != self && host != null && !host.contains(':')) {
                        val peer = LinkPeer(id, s.serviceName, kind, host, s.port)
                        _found.update { list -> list.filterNot { it.id == id } + peer }
                    }
                    done()
                }
            })
        }.onFailure { done() }
    }

    private fun done() {
        resolving.set(false)
        next()
    }

    fun stop() {
        val l = listener ?: return
        listener = null
        runCatching { nsd?.stopServiceDiscovery(l) }
        queue.clear()
    }
}
