package be.elbejjati.filezz.app.server

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.net.Inet4Address
import java.net.NetworkInterface

data class Client(
    val id: String,
    val address: String,
    val protocol: String,
    val software: String?,
    val since: Long,
)

data class TransferEvent(
    val name: String,
    /** true : reçu du PC (envoi vers le téléphone). */
    val incoming: Boolean,
    val size: Long,
    val at: Long,
    val address: String,
)

/** Adresse de la page web, ex. « http://192.168.1.23:8080/?k=7Q4M2X ». */
fun ServerUi.webUrl(): String? = if (ip != null && httpPort != null && httpKey != null) "http://$ip:$httpPort/?k=$httpKey" else null

data class ServerUi(
    val running: Boolean = false,
    val starting: Boolean = false,
    val ip: String? = null,
    val ftpPort: Int? = null,
    val sftpPort: Int? = null,
    /**
     * Page web : port et clé d'accès (dans l'adresse et le QR code). Le port est connu dès qu'elle répond, même si les
     * autres serveurs démarrent encore ([starting]). Port sans clé : page désactivée, seule la liaison entre Filezz répond.
     */
    val httpPort: Int? = null,
    val httpKey: String? = null,
    /** Réception Quick Share active (Filezz visible dans le partage des téléphones Android). */
    val quickShare: Boolean = false,
    val startedAt: Long = 0L,
    val error: String? = null,
    val clients: List<Client> = emptyList(),
    val events: List<TransferEvent> = emptyList(),
)

/** État partagé entre le service (qui fait tourner les serveurs) et l'interface. */
object ServerState {
    private val _ui = MutableStateFlow(ServerUi())
    val ui: StateFlow<ServerUi> = _ui.asStateFlow()

    fun update(f: (ServerUi) -> ServerUi) = _ui.update(f)

    fun clientConnected(c: Client) = _ui.update { s ->
        s.copy(clients = s.clients.filterNot { it.id == c.id } + c)
    }

    fun clientUpdated(id: String, software: String?) = _ui.update { s ->
        s.copy(clients = s.clients.map { if (it.id == id) it.copy(software = software ?: it.software) else it })
    }

    fun clientDisconnected(id: String) = _ui.update { s -> s.copy(clients = s.clients.filterNot { it.id == id }) }

    fun event(e: TransferEvent) = _ui.update { s -> s.copy(events = (listOf(e) + s.events).take(30)) }

    /** Serveur arrêté. Après un démarrage raté, la cause reste affichée jusqu'au prochain essai. */
    fun reset() = _ui.update { ServerUi(ip = it.ip, error = if (it.running || it.starting) null else it.error) }
}

object Net {
    /** Adresse IPv4 du téléphone sur le réseau local (Wi-Fi, point d'accès ou Ethernet). */
    fun localIp(): String? = runCatching {
        val candidates = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { ni ->
                ni.inetAddresses.toList()
                    .filterIsInstance<Inet4Address>()
                    .filter { !it.isLoopbackAddress && it.isSiteLocalAddress }
                    .map { ni.name to it.hostAddress }
            }
        fun rank(name: String) = when {
            name.startsWith("wlan") -> 0
            name.startsWith("ap") || name.startsWith("swlan") -> 1
            name.startsWith("eth") -> 2
            name.startsWith("rndis") || name.startsWith("usb") -> 3
            else -> 9
        }
        candidates.minByOrNull { rank(it.first) }?.second
    }.getOrNull()

    fun onWifi(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }
}
