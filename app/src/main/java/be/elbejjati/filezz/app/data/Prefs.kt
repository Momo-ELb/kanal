package be.elbejjati.filezz.app.data

import be.elbejjati.filezz.app.util.tr

import android.content.Context
import android.content.SharedPreferences
import java.security.SecureRandom

data class ServerConfig(
    val ftpEnabled: Boolean,
    val sftpEnabled: Boolean,
    val ftpPort: Int,
    val sftpPort: Int,
    val user: String,
    val password: String,
    val anonymous: Boolean,
    val root: String,
    /** Page web d'envoi (serveur HTTP). */
    val httpEnabled: Boolean = true,
    val httpPort: Int = 8080,
    /** Réception Quick Share (les téléphones Android envoient sans installer Filezz). */
    val quickShare: Boolean = false,
)

/** Une connexion enregistrée, quel que soit le protocole (pour les listes et l'explorateur). */
data class ConnRef(val id: String, val label: String, val type: ConnType, val subtitle: String, val kind: String = "")

/**
 * Sauvegarde automatique : [connId] (connexion enregistrée, SMB ou autre), [remoteDir] (dossier choisi + nom de l'appareil),
 * [sources] (chemins absolus des dossiers sauvegardés).
 */
data class BackupConfig(
    val enabled: Boolean = false,
    val connId: String = "",
    val remoteDir: String = "",
    val sources: List<String> = emptyList(),
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
) {
    val configured: Boolean get() = connId.isNotEmpty() && sources.isNotEmpty()

    fun toJson(): org.json.JSONObject = org.json.JSONObject()
        .put("enabled", enabled).put("conn", connId).put("dir", remoteDir)
        .put("sources", org.json.JSONArray(sources)).put("wifiOnly", wifiOnly).put("chargingOnly", chargingOnly)

    companion object {
        fun fromJson(json: String?): BackupConfig = runCatching {
            val o = org.json.JSONObject(json ?: "{}")
            val a = o.optJSONArray("sources") ?: org.json.JSONArray()
            BackupConfig(
                enabled = o.optBoolean("enabled"), connId = o.optString("conn"), remoteDir = o.optString("dir"),
                sources = (0 until a.length()).map { a.getString(it) },
                wifiOnly = o.optBoolean("wifiOnly", true), chargingOnly = o.optBoolean("chargingOnly", false),
            )
        }.getOrDefault(BackupConfig())
    }
}

/** Double volet : automatique (écran large, TV), toujours, jamais. */
enum class DualPaneMode(private val labelSrc: () -> String) { AUTO({ tr("Automatique") }), ALWAYS({ tr("Toujours") }), NEVER({ tr("Jamais") });
    val label: String get() = labelSrc()
}

class Prefs(context: Context) {
    private val app = context.applicationContext
    private val sp: SharedPreferences = app.getSharedPreferences("filezz", Context.MODE_PRIVATE)

    /** Langue de l'app (« fr », « en »…), vide = celle du téléphone. Voir `AppLanguage`. */
    var language: String
        get() = sp.getString(be.elbejjati.filezz.app.util.AppLanguage.KEY, "").orEmpty()
        set(v) = sp.edit().putString(be.elbejjati.filezz.app.util.AppLanguage.KEY, v).commit().let { }

    // Explorateur
    var sortBy: SortBy
        get() = runCatching { SortBy.valueOf(sp.getString("sort_by", SortBy.NAME.name)!!) }.getOrDefault(SortBy.NAME)
        set(v) = sp.edit().putString("sort_by", v.name).apply()
    var sortAsc: Boolean
        get() = sp.getBoolean("sort_asc", true)
        set(v) = sp.edit().putBoolean("sort_asc", v).apply()
    var grid: Boolean
        get() = sp.getBoolean("grid", false)
        set(v) = sp.edit().putBoolean("grid", v).apply()
    var showHidden: Boolean
        get() = sp.getBoolean("show_hidden", false)
        set(v) = sp.edit().putBoolean("show_hidden", v).apply()
    var foldersFirst: Boolean
        get() = sp.getBoolean("folders_first", true)
        set(v) = sp.edit().putBoolean("folders_first", v).apply()

    // Serveur
    var ftpEnabled: Boolean
        get() = sp.getBoolean("ftp_enabled", true)
        set(v) = sp.edit().putBoolean("ftp_enabled", v).apply()
    var sftpEnabled: Boolean
        get() = sp.getBoolean("sftp_enabled", true)
        set(v) = sp.edit().putBoolean("sftp_enabled", v).apply()
    var ftpPort: Int
        get() = sp.getInt("ftp_port", 2121)
        set(v) = sp.edit().putInt("ftp_port", v).apply()
    var sftpPort: Int
        get() = sp.getInt("sftp_port", 2222)
        set(v) = sp.edit().putInt("sftp_port", v).apply()
    var user: String
        get() = sp.getString("user", "filezz") ?: "filezz"
        set(v) = sp.edit().putString("user", v).apply()
    var password: String
        get() = sp.getString("password", null) ?: generatePassword().also { password = it }
        set(v) = sp.edit().putString("password", v).apply()
    var anonymous: Boolean
        get() = sp.getBoolean("anonymous", false)
        set(v) = sp.edit().putBoolean("anonymous", v).apply()
    var rootPath: String
        get() = sp.getString("root_path", null) ?: Storage.internalRoot.absolutePath
        set(v) = sp.edit().putString("root_path", v).apply()
    /** Quick Share : activé d'office sur TV (un téléphone a déjà le sien). */
    var quickShare: Boolean
        get() = sp.getBoolean("quick_share", be.elbejjati.filezz.app.util.Device.isTv(app))
        set(v) = sp.edit().putBoolean("quick_share", v).apply()

    var httpEnabled: Boolean
        get() = sp.getBoolean("http_enabled", true)
        set(v) = sp.edit().putBoolean("http_enabled", v).apply()
    var httpPort: Int
        get() = sp.getInt("http_port", 8080)
        set(v) = sp.edit().putInt("http_port", v).apply()

    // Affichage : double volet
    /** Identifiant de cet appareil pour Filezz Link (créé une fois, gardé ensuite). */
    val deviceId: String
        get() = sp.getString("device_id", null) ?: java.util.UUID.randomUUID().toString().also { sp.edit().putString("device_id", it).apply() }

    /** Appareils Filezz appairés (connexions de type FILEZZ). */
    fun linkedDevices(): List<RemoteConn> = remotes.filter { it.type == ConnType.FILEZZ }

    var dualPane: DualPaneMode
        get() = runCatching { DualPaneMode.valueOf(sp.getString("dual_pane", DualPaneMode.AUTO.name)!!) }.getOrDefault(DualPaneMode.AUTO)
        set(v) = sp.edit().putString("dual_pane", v.name).apply()

    // Connexions FTP / SFTP / WebDAV (JSON, stockage privé de l'app)
    var remotes: List<RemoteConn>
        get() = RemoteConn.listFromJson(sp.getString("remotes", "[]"))
        set(v) = sp.edit().putString("remotes", RemoteConn.listToJson(v)).apply()

    fun saveRemote(c: RemoteConn) {
        val list = remotes
        remotes = if (list.any { it.id == c.id }) list.map { if (it.id == c.id) c else it } else list + c
    }

    fun deleteRemote(id: String) {
        remotes = remotes.filterNot { it.id == id }
    }

    /** SMB, FTP, SFTP et WebDAV, dans l'ordre d'ajout de chaque type. */
    fun connections(): List<ConnRef> =
        smbServers.map { ConnRef(it.id, it.label, ConnType.SMB, it.host) } +
            remotes.map { c ->
                val port = if (c.port != c.type.defaultPort) ":${c.port}" else ""
                val where = c.host + port + (c.path.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
                ConnRef(c.id, c.label, c.type, if (c.type == ConnType.FILEZZ) "${be.elbejjati.filezz.app.server.LinkIdentity.label(c.kind)} · $where" else where, c.kind)
            }

    /** Le système de fichiers distant d'une connexion enregistrée (SMB ou autre), ou null. */
    fun remoteFs(id: String): RemoteFs? =
        smbServers.firstOrNull { it.id == id }?.let { Remotes.of(it) } ?: remotes.firstOrNull { it.id == id }?.let { Remotes.of(it) }

    // Réseau : serveurs SMB enregistrés (JSON). Le mot de passe reste dans le stockage privé de l'app.
    var smbServers: List<SmbServer>
        get() = SmbServer.listFromJson(sp.getString("smb_servers", "[]"))
        set(v) = sp.edit().putString("smb_servers", SmbServer.listToJson(v)).apply()

    // Favoris : dossiers épinglés sur l'accueil (chemins absolus, dans l'ordre d'ajout)
    var favorites: List<String>
        get() = runCatching {
            val a = org.json.JSONArray(sp.getString("favorites", "[]"))
            (0 until a.length()).map { a.getString(it) }
        }.getOrDefault(emptyList())
        set(v) = sp.edit().putString("favorites", org.json.JSONArray(v).toString()).apply()

    fun isFavorite(path: String) = path in favorites
    fun addFavorite(path: String) { if (path !in favorites) favorites = favorites + path }
    fun removeFavorite(path: String) { favorites = favorites - path }

    // Sauvegarde automatique (JSON)
    var backup: BackupConfig
        get() = BackupConfig.fromJson(sp.getString("backup", null))
        set(v) = sp.edit().putString("backup", v.toJson().toString()).apply()

    fun saveSmbServer(s: SmbServer) {
        smbServers = smbServers.filterNot { it.id == s.id } + s
    }

    fun deleteSmbServer(id: String) {
        smbServers = smbServers.filterNot { it.id == id }
    }

    fun serverConfig() = ServerConfig(
        ftpEnabled = ftpEnabled,
        sftpEnabled = sftpEnabled,
        ftpPort = ftpPort,
        sftpPort = sftpPort,
        user = user,
        password = password,
        anonymous = anonymous,
        root = rootPath,
        httpEnabled = httpEnabled,
        httpPort = httpPort,
        quickShare = quickShare,
    )

    companion object {
        private const val ALPHABET = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"

        /** Mot de passe lisible, ex. « k7Hq-29xP-m4 ». */
        fun generatePassword(): String {
            val rnd = SecureRandom()
            val raw = (1..10).map { ALPHABET[rnd.nextInt(ALPHABET.length)] }.joinToString("")
            return "${raw.substring(0, 4)}-${raw.substring(4, 8)}-${raw.substring(8)}"
        }

        /** Clé d'accès de la page web (dans l'adresse et le QR code), ex. « 7Q4M2X ». */
        fun generateKey(length: Int = 6): String {
            val rnd = SecureRandom()
            val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
            return (1..length).map { alphabet[rnd.nextInt(alphabet.length)] }.joinToString("")
        }
    }
}
