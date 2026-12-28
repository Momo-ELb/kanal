package be.elbejjati.filezz.app.ui.network

import be.elbejjati.filezz.app.util.tr

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import be.elbejjati.filezz.app.data.ConnRef
import be.elbejjati.filezz.app.data.ConnType
import be.elbejjati.filezz.app.data.HostKeyChangedException
import be.elbejjati.filezz.app.data.LanScanner
import be.elbejjati.filezz.app.data.LinkApi
import be.elbejjati.filezz.app.data.LinkPeer
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.data.RemoteConn
import be.elbejjati.filezz.app.data.Remotes
import be.elbejjati.filezz.app.data.SftpFs
import be.elbejjati.filezz.app.data.SmbRepo
import be.elbejjati.filezz.app.data.SmbServer
import be.elbejjati.filezz.app.server.LinkDiscovery
import be.elbejjati.filezz.app.server.LinkHub
import be.elbejjati.filezz.app.server.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** État d'une connexion enregistrée : en cours de test, joignable (résumé : « 3 partages », « 12 éléments ») ou en erreur. */
sealed interface ServerStatus {
    data object Checking : ServerStatus
    data class Online(val summary: String) : ServerStatus
    data class Offline(val reason: String) : ServerStatus
}

/** Résultat du bouton « Tester » du formulaire. [hostKey] : empreinte SFTP vue ; [keyChanged] : différente de celle enregistrée. */
data class TestResult(val ok: Boolean, val text: String, val hostKey: String? = null, val keyChanged: Boolean = false)

/** Formulaire d'une connexion, tous types confondus (les champs inutiles pour un type sont ignorés). */
data class ConnDraft(
    val id: String = UUID.randomUUID().toString(),
    val type: ConnType = ConnType.SMB,
    val label: String = "",
    val host: String = "",
    val port: String = "",
    val user: String = "",
    val password: String = "",
    val path: String = "",
    val secure: Boolean = false,
    val domain: String = "",
    val guest: Boolean = false,
    val hostKey: String = "",
) {
    val portNumber: Int get() = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: defaultPort
    val defaultPort: Int get() = if (type == ConnType.WEBDAV && !secure) 80 else type.defaultPort
    val valid: Boolean
        get() = host.isNotBlank() && (port.isBlank() || port.toIntOrNull() in 1..65535) &&
            when (type) {
                ConnType.SMB -> guest || user.isNotBlank()
                ConnType.SFTP -> user.isNotBlank()
                else -> true
            }

    fun toSmb() = SmbServer(
        id = id, label = label.trim().ifEmpty { host.trim() }, host = host.trim().removePrefix("smb://").trimEnd('/'),
        user = user.trim(), password = password, domain = domain.trim(), guest = guest,
    )

    fun toRemote(): RemoteConn {
        var h = host.trim()
        var secureNow = secure
        // Une adresse complète (https://cloud.example.be/remote.php/dav/files/moi) fixe le chiffrement pour WebDAV.
        if (type == ConnType.WEBDAV && (h.startsWith("https://") || h.startsWith("http://"))) secureNow = h.startsWith("https://")
        if (type == ConnType.FTP) h = h.removePrefix("ftp://").removePrefix("ftps://").trimEnd('/')
        if (type == ConnType.SFTP) h = h.removePrefix("sftp://").trimEnd('/')
        return RemoteConn(
            id = id, type = type, label = label.trim().ifEmpty { h.substringAfter("://").substringBefore('/') }, host = h,
            port = portNumber, user = user.trim(), password = password, path = path.trim().trim('/').let { if (type == ConnType.SFTP && path.trim().startsWith("/")) "/$it" else it },
            secure = secureNow, hostKey = hostKey,
        )
    }

    companion object {
        fun of(s: SmbServer) = ConnDraft(s.id, ConnType.SMB, s.label, s.host, "", s.user, s.password, "", false, s.domain, s.guest)
        fun of(c: RemoteConn) = ConnDraft(
            c.id, c.type, c.label, c.host, if (c.port == c.type.defaultPort) "" else c.port.toString(),
            c.user, c.password, c.path, c.secure, hostKey = c.hostKey,
        )
    }
}

data class NetworkUi(
    val ip: String? = null,
    val onWifi: Boolean = false,
    val conns: List<ConnRef> = emptyList(),
    val status: Map<String, ServerStatus> = emptyMap(),
    val scanning: Boolean = false,
    val found: List<LanScanner.Host> = emptyList(),
    /** Connexion en cours d'ajout ou de modification (null : pas de formulaire). */
    val editing: ConnDraft? = null,
    val isNew: Boolean = true,
    val testing: Boolean = false,
    val test: TestResult? = null,
    val message: String? = null,
    /** Autres Filezz vus sur le Wi-Fi (pas encore appairés). */
    val nearby: List<LinkPeer> = emptyList(),
    /** Appareil Filezz en cours d'appairage (écran du code). */
    val pairWith: LinkPeer? = null,
    val pairing: Boolean = false,
    /** L'autre appareil affiche son code (il l'a confirmé). */
    val codeShown: Boolean = false,
    val pairError: String? = null,
    /** « Ajouter un appareil Filezz par son adresse » : en cours de recherche / erreur. */
    val lookingUp: Boolean = false,
    val lookupError: String? = null,
    /** Appareil à ouvrir après un appairage réussi (consommé par l'écran). */
    val openDevice: String? = null,
)

class NetworkViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)
    private val _ui = MutableStateFlow(NetworkUi())
    val ui: StateFlow<NetworkUi> = _ui.asStateFlow()
    private var scanJob: Job? = null
    private val discovery = LinkDiscovery(app)

    init {
        viewModelScope.launch {
            discovery.found.collect { found -> _ui.update { it.copy(nearby = found) } }
        }
    }

    override fun onCleared() {
        discovery.stop()
    }

    /** Appareils vus sur le Wi-Fi qui ne sont pas encore appairés. */
    fun newPeers(ui: NetworkUi): List<LinkPeer> {
        val paired = prefs.linkedDevices().map { it.user }.toSet()
        return ui.nearby.filter { it.id !in paired }
    }

    fun lookup(address: String) {
        val (host, port) = LinkApi.parseAddress(address)
        if (host.isBlank()) return
        _ui.update { it.copy(lookingUp = true, lookupError = null) }
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { LinkApi.info(host, port) } }
            r.onSuccess { peer -> _ui.update { it.copy(lookingUp = false) }; startPair(peer) }
                .onFailure { e -> _ui.update { it.copy(lookingUp = false, lookupError = Remotes.describe(e)) } }
        }
    }

    fun clearLookup() = _ui.update { it.copy(lookupError = null, lookingUp = false) }

    /** Écran du code, et demande à l'autre appareil d'afficher le sien. */
    fun startPair(peer: LinkPeer) {
        _ui.update { it.copy(pairWith = peer, pairError = null, pairing = false, codeShown = false) }
        viewModelScope.launch {
            val shown = withContext(Dispatchers.IO) { runCatching { LinkApi.ask(peer, LinkHub.identity()) }.getOrDefault(false) }
            _ui.update { if (it.pairWith?.id == peer.id) it.copy(codeShown = shown) else it }
        }
    }

    fun closePair() = _ui.update { it.copy(pairWith = null, pairError = null, pairing = false, codeShown = false) }

    fun pair(code: String) {
        val peer = _ui.value.pairWith ?: return
        _ui.update { it.copy(pairing = true, pairError = null) }
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val fresh = LinkApi.pair(peer, code.filter(Char::isDigit), LinkHub.identity())
                    // Déjà appairé autrefois : on garde la même connexion (onglets, raccourcis) avec le nouveau jeton.
                    val old = prefs.linkedDevices().firstOrNull { it.user == fresh.user }
                    val conn = if (old != null) fresh.copy(id = old.id) else fresh
                    prefs.saveRemote(conn)
                    Remotes.forget(conn.id)
                    conn
                }
            }
            r.onSuccess { conn ->
                _ui.update { it.copy(pairing = false, pairWith = null, message = tr("« %1\$s » appairé", conn.label), openDevice = conn.id) }
                refresh()
            }.onFailure { e ->
                _ui.update { it.copy(pairing = false, pairError = if (e is be.elbejjati.filezz.app.data.PairRefusedException) e.message else Remotes.describe(e)) }
            }
        }
    }

    fun consumeOpenDevice() = _ui.update { it.copy(openDevice = null) }

    fun refresh() {
        val conns = prefs.connections()
        _ui.update {
            it.copy(
                ip = Net.localIp(), onWifi = Net.onWifi(getApplication()), conns = conns,
                status = conns.associate { c -> c.id to (it.status[c.id] ?: ServerStatus.Checking) },
            )
        }
        conns.forEach { check(it.id) }
        scan()
        discovery.start()
    }

    private fun check(id: String) {
        _ui.update { it.copy(status = it.status + (id to ServerStatus.Checking)) }
        viewModelScope.launch {
            val st: ServerStatus = withContext(Dispatchers.IO) {
                runCatching { (prefs.remoteFs(id) ?: error(tr("Connexion introuvable"))).test() }
                    .fold({ ServerStatus.Online(it) }, { ServerStatus.Offline(Remotes.describe(it)) })
            }
            _ui.update { it.copy(status = it.status + (id to st)) }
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

    /** Hôtes trouvés (partages SMB) qui ne sont pas déjà enregistrés. */
    fun newHosts(ui: NetworkUi): List<LanScanner.Host> {
        val smb = prefs.smbServers
        return ui.found.filter { h -> smb.none { it.host.substringBefore(':') == h.ip || it.host.equals(h.name, ignoreCase = true) } }
    }

    fun startAdd(host: LanScanner.Host? = null) = _ui.update {
        it.copy(editing = ConnDraft(label = host?.name ?: "", host = host?.ip ?: ""), isNew = true, test = null, testing = false)
    }

    fun startEdit(ref: ConnRef) {
        val draft = prefs.smbServers.firstOrNull { it.id == ref.id }?.let { ConnDraft.of(it) }
            ?: prefs.remotes.firstOrNull { it.id == ref.id }?.let { ConnDraft.of(it) }
            ?: return
        _ui.update { it.copy(editing = draft, isNew = false, test = null, testing = false) }
    }

    fun closeForm() = _ui.update { it.copy(editing = null, test = null, testing = false) }

    fun clearTest() = _ui.update { it.copy(test = null) }

    fun test(d: ConnDraft) {
        _ui.update { it.copy(testing = true, test = null) }
        viewModelScope.launch {
            val t = withContext(Dispatchers.IO) { runTest(d) }
            _ui.update { it.copy(testing = false, test = t) }
        }
    }

    private fun runTest(d: ConnDraft): TestResult {
        if (d.type == ConnType.SMB) {
            val s = d.toSmb()
            SmbRepo.forget(s.id)
            return SmbRepo.test(s).fold(
                { n -> TestResult(true, tr("Connexion réussie · %1\$s partage%2\$s", n, if (n > 1) "s" else "")) },
                { e -> TestResult(false, SmbRepo.describe(e)) },
            )
        }
        val fs = Remotes.create(d.toRemote())
        return try {
            val summary = fs.test()
            val key = (fs as? SftpFs)?.seenHostKey
            TestResult(true, tr("Connexion réussie · %1\$s", summary), hostKey = key)
        } catch (e: Exception) {
            val changed = generateSequence<Throwable>(e) { it.cause }.firstOrNull { it is HostKeyChangedException } as? HostKeyChangedException
            TestResult(false, Remotes.describe(e), hostKey = changed?.seen ?: (fs as? SftpFs)?.seenHostKey, keyChanged = changed != null)
        } finally {
            runCatching { fs.close() }
        }
    }

    fun save(d: ConnDraft) {
        viewModelScope.launch {
            val label = withContext(Dispatchers.IO) {
                if (d.type == ConnType.SMB) {
                    val s = d.toSmb()
                    prefs.saveSmbServer(s)
                    Remotes.forget(s.id)
                    s.label
                } else {
                    var c = d.toRemote()
                    // SFTP : on retient la clé du serveur dès l'enregistrement (vue au test ou à une connexion rapide).
                    if (c.type == ConnType.SFTP && c.hostKey.isBlank()) {
                        val seen = _ui.value.test?.hostKey?.takeIf { !(_ui.value.test?.keyChanged ?: false) }
                            ?: Remotes.create(c).let { fs -> runCatching { fs.test() }; (fs as SftpFs).seenHostKey.also { runCatching { fs.close() } } }
                        if (seen != null) c = c.copy(hostKey = seen)
                    }
                    prefs.saveRemote(c)
                    Remotes.forget(c.id)
                    c.label
                }
            }
            _ui.update { it.copy(editing = null, test = null, message = tr("« %1\$s » enregistré", label)) }
            refresh()
        }
    }

    fun delete(d: ConnDraft) {
        if (d.type == ConnType.SMB) prefs.deleteSmbServer(d.id) else prefs.deleteRemote(d.id)
        Remotes.forget(d.id)
        val label = d.label.ifBlank { d.host }
        _ui.update { it.copy(editing = null, message = tr("« %1\$s » retiré", label)) }
        refresh()
    }

    fun consumeMessage() = _ui.update { it.copy(message = null) }
}
