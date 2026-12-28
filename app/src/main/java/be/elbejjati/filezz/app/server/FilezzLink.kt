package be.elbejjati.filezz.app.server

import be.elbejjati.filezz.app.util.tr

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

// =============================================================================================
// Filezz Link : relier deux appareils Filezz du même Wi-Fi (téléphone ↔ TV) par un code à 6 chiffres.
// Côté « hôte » (la TV) : un registre des appareils appairés et une session d'appairage.
// Le transport est la page web de Filezz (FilezzHttp) : routes /link/* et jeton « Bearer ».
// =============================================================================================

/** Qui est cet appareil (annoncé sur le Wi-Fi et renvoyé par /link/info). */
data class LinkIdentity(val id: String, val name: String, val kind: String) {
    fun toJson(): JSONObject = JSONObject().put("app", "filezz").put("id", id).put("name", name).put("kind", kind)

    companion object {
        const val TV = "tv"
        const val PHONE = "phone"
        const val TABLET = "tablet"

        fun label(kind: String) = when (kind) {
            TV -> "TV"
            TABLET -> tr("Tablette")
            else -> tr("Téléphone")
        }
    }
}

/** Un appareil appairé, vu par l'hôte. Seule l'empreinte SHA-256 du jeton est gardée. */
data class LinkClient(val id: String, val name: String, val kind: String, val tokenHash: String, val pairedAt: Long) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("kind", kind).put("tokenHash", tokenHash).put("pairedAt", pairedAt)

    companion object {
        fun fromJson(o: JSONObject): LinkClient? {
            val id = o.optString("id").ifEmpty { return null }
            val hash = o.optString("tokenHash").ifEmpty { return null }
            return LinkClient(id, o.optString("name"), o.optString("kind", LinkIdentity.PHONE), hash, o.optLong("pairedAt"))
        }
    }
}

/** Registre des appareils appairés : un fichier JSON dans le stockage privé de l'app. */
class LinkRegistry(private val file: File) {
    private val _clients = MutableStateFlow(load())
    val clients: StateFlow<List<LinkClient>> = _clients.asStateFlow()

    private fun load(): List<LinkClient> = runCatching {
        val a = JSONArray(file.readText())
        (0 until a.length()).mapNotNull { LinkClient.fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun save(list: List<LinkClient>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(JSONArray().apply { list.forEach { put(it.toJson()) } }.toString())
        if (!tmp.renameTo(file)) { file.writeText(tmp.readText()); tmp.delete() }
        _clients.value = list
    }

    fun all(): List<LinkClient> = _clients.value

    /** Ajoute (ou remplace, s'il était déjà appairé) un appareil. */
    @Synchronized fun add(c: LinkClient) = save(all().filterNot { it.id == c.id } + c)

    @Synchronized fun remove(id: String) = save(all().filterNot { it.id == id })

    /** L'appareil qui présente ce jeton, ou null (comparaison en temps constant). */
    fun find(token: String): LinkClient? {
        if (token.isBlank()) return null
        val h = hash(token).toByteArray()
        return all().firstOrNull { MessageDigest.isEqual(it.tokenHash.toByteArray(), h) }
    }

    companion object {
        fun hash(token: String): String =
            MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

/**
 * Session d'appairage de l'hôte : un code à 6 chiffres affiché à l'écran, valable [validMs] (renouvelé tant
 * que l'écran d'appairage est ouvert), 5 essais au plus avant un nouveau code, puis une pause de [LOCKOUT_MS].
 */
class LinkPairing(
    private val registry: LinkRegistry,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
    private val validMs: Long = 5 * 60_000L,
    private val maxTries: Int = 5,
) {
    data class Session(val code: String, val expiresAt: Long, val triesLeft: Int)

    sealed interface Result {
        data class Ok(val token: String, val client: LinkClient) : Result
        data class WrongCode(val triesLeft: Int) : Result
        data object NotPairing : Result
        data object TooManyTries : Result
    }

    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session.asStateFlow()

    private fun newCode(): String = (0 until 6).joinToString("") { random.nextInt(10).toString() }

    private fun fresh() = Session(newCode(), clock() + validMs, maxTries)

    /** Codes épuisés depuis l'ouverture de l'écran, et fin de la pause imposée à partir du deuxième. */
    private var spentCodes = 0
    private var lockedUntil = 0L

    /** Ouvre l'appairage (écran « Appairer un appareil »). */
    @Synchronized fun start(): Session {
        spentCodes = 0
        lockedUntil = 0L
        return fresh().also { _session.value = it }
    }

    @Synchronized fun stop() { _session.value = null }

    /** La session ouverte, avec un nouveau code si l'ancien a expiré. */
    @Synchronized fun current(): Session? {
        val s = _session.value ?: return null
        if (clock() >= s.expiresAt) return fresh().also { _session.value = it }
        return s
    }

    @Synchronized fun pair(code: String, id: String, name: String, kind: String): Result {
        val s = current() ?: return Result.NotPairing
        if (id.isBlank()) return Result.NotPairing
        // Sans cette pause, un appareil du Wi-Fi essaierait des milliers de codes par seconde.
        if (clock() < lockedUntil) return Result.TooManyTries
        val ok = MessageDigest.isEqual(code.trim().toByteArray(), s.code.toByteArray())
        if (!ok) {
            val left = s.triesLeft - 1
            if (left <= 0) {
                _session.value = fresh()
                if (++spentCodes >= 2) lockedUntil = clock() + LOCKOUT_MS
                return Result.TooManyTries
            }
            _session.value = s.copy(triesLeft = left)
            return Result.WrongCode(left)
        }
        val bytes = ByteArray(32).also { random.nextBytes(it) }
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val client = LinkClient(id.take(64), name.take(60).ifBlank { tr("Appareil") }, kind.take(16), LinkRegistry.hash(token), clock())
        registry.add(client)
        // Un appairage réussi ferme la session : le code ne sert qu'une fois.
        _session.value = null
        return Result.Ok(token, client)
    }

    companion object {
        /** Pause après chaque code épuisé (à partir du deuxième) : 5 essais par demi-minute au plus. */
        const val LOCKOUT_MS = 30_000L
    }
}

/** Un autre Filezz du Wi-Fi veut s'appairer : qui, pour l'afficher à côté du code. */
data class PairAsk(val id: String, val name: String, val kind: String)

/**
 * Demandes d'appairage reçues du Wi-Fi : elles font apparaître le code à l'écran, sans passer par Transfert › Appairer
 * un appareil. N'importe qui sur le réseau peut demander : une seule demande à la fois, une pause après chaque refus,
 * et plus rien après [MAX_IGNORED] demandes restées sans suite, jusqu'à ce que l'écran d'appairage soit ouvert à la main.
 */
class PairAsks(private val pairing: LinkPairing, private val clock: () -> Long = System::currentTimeMillis) {
    private val _current = MutableStateFlow<PairAsk?>(null)
    val current: StateFlow<PairAsk?> = _current.asStateFlow()
    private var pausedUntil = 0L
    private var ignored = 0

    /** Vrai si le code est à l'écran (il y était déjà, ou la demande l'affiche). [visible] : Filezz est au premier plan. */
    @Synchronized fun ask(id: String, name: String, kind: String, visible: Boolean): Boolean {
        if (id.isBlank() || !visible) return false
        if (pairing.current() != null) return true
        if (ignored >= MAX_IGNORED || clock() < pausedUntil) return false
        pairing.start()
        _current.value = PairAsk(id.take(64), name.take(60).ifBlank { tr("Appareil") }, kind.take(16))
        return true
    }

    /** Demande terminée : appairée, refusée ou restée sans suite. */
    @Synchronized fun close(paired: Boolean) {
        if (_current.value == null) return
        _current.value = null
        pairing.stop()
        if (paired) return reset()
        pausedUntil = clock() + PAUSE_MS
        ignored++
    }

    /** L'écran d'appairage est ouvert à la main : les demandes suivantes sont de nouveau acceptées. */
    @Synchronized fun reset() {
        ignored = 0
        pausedUntil = 0L
    }

    companion object {
        const val PAUSE_MS = 10_000L
        const val MAX_IGNORED = 3
    }
}

/** Ce que l'hôte fait des demandes d'un autre Filezz (appairage, télécommande, envoi terminé). */
interface LinkEvents {
    /** Il demande que le code s'affiche ; vrai s'il est à l'écran. */
    fun onAsk(id: String, name: String, kind: String): Boolean = false
    fun onKey(key: String, from: LinkClient) {}
    fun onReceived(count: Int, folder: String, from: LinkClient) {}
    fun onPaired(client: LinkClient) {}
}

/** Tout ce dont FilezzHttp a besoin pour servir les routes « /link/… ». */
class LinkHost(
    val identity: () -> LinkIdentity,
    val registry: LinkRegistry,
    val pairing: LinkPairing,
    val events: LinkEvents = object : LinkEvents {},
) {
    companion object {
        /** Touches de la télécommande acceptées. */
        val KEYS = setOf("up", "down", "left", "right", "ok", "back", "home", "files", "transfer")
    }
}
