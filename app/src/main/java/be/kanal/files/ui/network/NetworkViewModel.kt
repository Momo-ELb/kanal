package be.kanal.files.ui.network

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import be.kanal.files.data.LanScanner
import be.kanal.files.data.Prefs
import be.kanal.files.data.SmbRepo
import be.kanal.files.data.SmbServer
import be.kanal.files.server.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** État d'un serveur enregistré : en cours de test, joignable (nombre de partages) ou en erreur. */
sealed interface ServerStatus {
    data object Checking : ServerStatus
    data class Online(val shares: Int) : ServerStatus
    data class Offline(val reason: String) : ServerStatus
}

/** Résultat du bouton « Tester » du formulaire. */
data class TestResult(val ok: Boolean, val text: String)

data class NetworkUi(
    val ip: String? = null,
    val onWifi: Boolean = false,
    val servers: List<SmbServer> = emptyList(),
    val status: Map<String, ServerStatus> = emptyMap(),
    val scanning: Boolean = false,
    val found: List<LanScanner.Host> = emptyList(),
    /** Serveur en cours d'ajout ou de modification (null : pas de formulaire). */
    val editing: SmbServer? = null,
    val isNew: Boolean = true,
    val testing: Boolean = false,
    val test: TestResult? = null,
    val message: String? = null,
)

class NetworkViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)
    private val _ui = MutableStateFlow(NetworkUi())
    val ui: StateFlow<NetworkUi> = _ui.asStateFlow()
    private var scanJob: Job? = null

    fun refresh() {
        val servers = prefs.smbServers
        _ui.update {
            it.copy(
                ip = Net.localIp(), onWifi = Net.onWifi(getApplication()), servers = servers,
                status = servers.associate { s -> s.id to (it.status[s.id] ?: ServerStatus.Checking) },
            )
        }
        servers.forEach { check(it) }
        scan()
    }

    private fun check(s: SmbServer) {
        _ui.update { it.copy(status = it.status + (s.id to ServerStatus.Checking)) }
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { SmbRepo.test(s) }
            val st: ServerStatus = r.fold({ ServerStatus.Online(it) }, { ServerStatus.Offline(smbError(it)) })
            _ui.update { it.copy(status = it.status + (s.id to st)) }
        }
    }

    fun scan() {
        val ip = _ui.value.ip ?: return
        scanJob?.cancel()
        _ui.update { it.copy(scanning = true, found = emptyList()) }
        scanJob = viewModelScope.launch {
            LanScanner.scan(ip) { host ->
                _ui.update { s -> if (s.found.any { it.ip == host.ip }) s else s.copy(found = s.found + host) }
            }
            _ui.update { it.copy(scanning = false) }
        }
    }

    /** Hôtes trouvés qui ne sont pas déjà enregistrés. */
    fun newHosts(ui: NetworkUi): List<LanScanner.Host> =
        ui.found.filter { h -> ui.servers.none { it.host.substringBefore(':') == h.ip || it.host.equals(h.name, ignoreCase = true) } }

    fun startAdd(host: LanScanner.Host? = null) = _ui.update {
        it.copy(editing = SmbServer(label = host?.name ?: "", host = host?.ip ?: ""), isNew = true, test = null, testing = false)
    }

    fun startEdit(s: SmbServer) = _ui.update { it.copy(editing = s, isNew = false, test = null, testing = false) }

    fun closeForm() = _ui.update { it.copy(editing = null, test = null, testing = false) }

    fun test(s: SmbServer) {
        _ui.update { it.copy(testing = true, test = null) }
        viewModelScope.launch {
            SmbRepo.forget(s.id)
            val r = withContext(Dispatchers.IO) { SmbRepo.test(s) }
            val t = r.fold(
                { n -> TestResult(true, "Connexion réussie · $n partage${if (n > 1) "s" else ""}") },
                { e -> TestResult(false, smbError(e)) },
            )
            _ui.update { it.copy(testing = false, test = t) }
        }
    }

    fun save(s: SmbServer) {
        val clean = s.copy(host = s.host.trim().removePrefix("smb://").trimEnd('/'), label = s.label.trim().ifEmpty { s.host.trim() })
        prefs.saveSmbServer(clean)
        SmbRepo.forget(clean.id)
        _ui.update { it.copy(editing = null, test = null, message = "« ${clean.label} » enregistré") }
        refresh()
    }

    fun delete(s: SmbServer) {
        prefs.deleteSmbServer(s.id)
        SmbRepo.forget(s.id)
        _ui.update { it.copy(editing = null, message = "« ${s.label} » retiré") }
        refresh()
    }

    fun consumeMessage() = _ui.update { it.copy(message = null) }

    companion object {
        /** Message lisible pour une erreur jcifs. */
        fun smbError(t: Throwable): String {
            val chain = generateSequence(t) { it.cause }.take(8).toList()
            val names = chain.map { it::class.java.simpleName }
            val text = chain.mapNotNull { it.message }.joinToString(" ").lowercase()
            return when {
                "SmbAuthException" in names || "logon failure" in text || "access is denied" in text -> "Utilisateur ou mot de passe refusé"
                "UnknownHostException" in names || "unknown host" in text -> "Adresse introuvable"
                "SocketTimeoutException" in names || "ConnectException" in names || "NoRouteToHostException" in names ||
                    "failed to connect" in text || "timed out" in text -> "Serveur injoignable"
                else -> chain.lastOrNull()?.message?.take(120) ?: "Connexion impossible"
            }
        }
    }
}
