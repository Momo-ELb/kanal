package be.elbejjati.filezz.app.quickshare

import be.elbejjati.filezz.app.util.tr

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Environment
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import be.elbejjati.filezz.app.FilezzApp
import be.elbejjati.filezz.app.MainActivity
import be.elbejjati.filezz.app.R
import be.elbejjati.filezz.app.server.LinkHub
import be.elbejjati.filezz.app.server.LinkIdentity
import be.elbejjati.filezz.app.server.TransferService
import be.elbejjati.filezz.app.util.Intents
import be.elbejjati.filezz.app.util.MediaScan
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Timer
import kotlin.concurrent.schedule

/**
 * Quick Share côté Android : le récepteur, son annonce mDNS (« _FC9F5ED42C8A._tcp ») et les demandes
 * d'envoi à accepter (dialogue dans Filezz, ou notification avec « Accepter » / « Refuser »).
 * Démarré et arrêté avec le serveur (TransferService).
 */
object QuickShareHub {
    private const val TAG = "FilezzQuickShare"
    private const val NOTIF_REQUEST = 4343
    const val FOLDER = "Download/Quick Share"

    data class Progress(val id: String, val sender: String, val done: Long, val total: Long, val current: String)

    private lateinit var app: Context
    private var receiver: QuickShareReceiver? = null
    private var registration: NsdManager.RegistrationListener? = null
    private val pending = HashMap<String, QuickShareReceiver.Request>()
    private val timer = Timer("filezz-quickshare-timeout", true)

    private val _request = MutableStateFlow<QuickShareReceiver.Request?>(null)
    /** Demande en attente de réponse (affichée en dialogue). */
    val request: StateFlow<QuickShareReceiver.Request?> = _request.asStateFlow()
    private val _progress = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = _progress.asStateFlow()
    private val _visibleName = MutableStateFlow<String?>(null)
    /** Nom sous lequel Filezz apparaît dans Quick Share (null : pas visible). */
    val visibleName: StateFlow<String?> = _visibleName.asStateFlow()

    val port: Int get() = receiver?.port ?: 0

    fun inbox(): File = File(Environment.getExternalStorageDirectory(), FOLDER)

    fun deviceType(context: Context): Int = when (LinkHub.kind(context)) {
        LinkIdentity.TV -> QsProtocol.TYPE_LAPTOP
        LinkIdentity.TABLET -> QsProtocol.TYPE_TABLET
        else -> QsProtocol.TYPE_PHONE
    }

    @Synchronized
    fun start(context: Context) {
        app = context.applicationContext
        if (receiver != null) return
        val r = QuickShareReceiver({ inbox() }, listener)
        r.start()
        receiver = r
        advertise(r.port)
    }

    @Synchronized
    fun stop() {
        unadvertise()
        receiver?.stop()
        receiver = null
        synchronized(pending) { pending.values.forEach { it.reject() }; pending.clear() }
        _request.value = null
        _progress.value = null
        _visibleName.value = null
        if (::app.isInitialized) runCatching { NotificationManagerCompat.from(app).cancel(NOTIF_REQUEST) }
    }

    fun answer(id: String, accept: Boolean) {
        val r = synchronized(pending) { pending.remove(id) } ?: return
        if (_request.value?.id == id) _request.value = null
        runCatching { NotificationManagerCompat.from(app).cancel(NOTIF_REQUEST) }
        if (accept) _progress.value = Progress(id, r.sender, 0, r.totalSize, r.files.firstOrNull()?.name ?: "")
        Thread({ if (accept) r.accept() else r.reject() }, "filezz-quickshare-answer").start()
    }

    fun cancel(id: String) {
        receiver?.cancel(id)
        if (_progress.value?.id == id) _progress.value = null
    }

    // --- Annonce mDNS --------------------------------------------------------------------------

    private fun advertise(port: Int) {
        val nsd = app.getSystemService(NsdManager::class.java) ?: return
        val name = LinkHub.identity().name
        val info = NsdServiceInfo().apply {
            serviceName = QsProtocol.serviceName(QsProtocol.randomEndpointId())
            serviceType = QsProtocol.SERVICE_TYPE
            setPort(port)
            setAttribute("n", QsProtocol.endpointInfoTxt(name, deviceType(app)))
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) { _visibleName.value = name; Log.i(TAG, "Visible : $name (${serviceInfo.serviceName})") }
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { Log.w(TAG, "Annonce impossible ($errorCode)") }
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l) }.onSuccess { registration = l }
    }

    private fun unadvertise() {
        val l = registration ?: return
        registration = null
        runCatching { app.getSystemService(NsdManager::class.java)?.unregisterService(l) }
    }

    // --- Événements du récepteur ----------------------------------------------------------------

    private var lastProgress = 0L

    private val listener = object : QuickShareReceiver.Listener {
        override fun onRequest(request: QuickShareReceiver.Request) {
            synchronized(pending) { pending[request.id] = request }
            _request.value = request
            notifyRequest(request)
            // Sans réponse au bout de 2 minutes : refusé (le téléphone abandonne de toute façon).
            timer.schedule(120_000) { answer(request.id, false) }
        }

        override fun onProgress(id: String, done: Long, total: Long, current: String) {
            val now = System.currentTimeMillis()
            if (now - lastProgress < 150 && done < total) return
            lastProgress = now
            val p = _progress.value
            _progress.value = Progress(id, p?.sender ?: "", done, total, current)
        }

        override fun onFinished(id: String, sender: String, files: List<File>, text: String?, isUrl: Boolean) {
            if (_progress.value?.id == id) _progress.value = null
            MediaScan.scan(app, files.map { it.absolutePath })
            if (isUrl && text != null) {
                val open = Intent(Intent.ACTION_VIEW, Uri.parse(text)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (open.resolveActivity(app.packageManager) != null && runCatching { app.startActivity(open) }.isSuccess) return
                Intents.toast(app, tr("Lien reçu de %1\$s : %2\$s", sender, text), long = true)
                return
            }
            LinkHub.announceReceived(files.size, FOLDER, inbox(), sender)
        }

        override fun onEnded(id: String, sender: String?, reason: String) {
            synchronized(pending) { pending.remove(id) }
            if (_request.value?.id == id) _request.value = null
            if (_progress.value?.id == id) _progress.value = null
            runCatching { NotificationManagerCompat.from(app).cancel(NOTIF_REQUEST) }
            if (reason != tr("Refusé") && sender != null) Intents.toast(app, tr("Quick Share : %1\$s", reason))
        }
    }

    private fun describe(r: QuickShareReceiver.Request): String = when {
        r.text != null -> if (r.isUrl) tr("un lien") else tr("un texte")
        r.files.size == 1 -> "« ${r.files[0].name} »"
        r.files.all { it.mime.startsWith("image/") } -> tr("%1\$s photos", r.files.size)
        r.files.all { it.mime.startsWith("video/") } -> tr("%1\$s vidéos", r.files.size)
        else -> tr("%1\$s fichiers", r.files.size)
    }

    fun title(r: QuickShareReceiver.Request) = tr("« %1\$s » veut t’envoyer %2\$s", r.sender, describe(r))

    private fun notifyRequest(r: QuickShareReceiver.Request) {
        fun action(accept: Boolean, code: Int) = PendingIntent.getService(
            app, code,
            Intent(app, TransferService::class.java).setAction(if (accept) TransferService.ACTION_QS_ACCEPT else TransferService.ACTION_QS_REJECT)
                .putExtra(TransferService.EXTRA_QS_ID, r.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(
            app, 9, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(app, FilezzApp.CHANNEL_RECEIVED)
            .setSmallIcon(R.drawable.ic_stat_filezz)
            .setContentTitle(title(r))
            .setContentText(tr("Quick Share · code %1\$s", r.pin))
            .setColor(ContextCompat.getColor(app, R.color.filezz_accent))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(0, tr("Refuser"), action(false, 11))
            .addAction(0, tr("Accepter"), action(true, 12))
            .build()
        if (NotificationManagerCompat.from(app).areNotificationsEnabled()) {
            runCatching { NotificationManagerCompat.from(app).notify(NOTIF_REQUEST, n) }
        }
    }
}
