package be.kanal.files.data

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
)

class Prefs(context: Context) {
    private val sp: SharedPreferences = context.applicationContext.getSharedPreferences("kanal", Context.MODE_PRIVATE)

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
        get() = sp.getString("user", "kanal") ?: "kanal"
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
    )

    companion object {
        private const val ALPHABET = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"

        /** Mot de passe lisible, ex. « k7Hq-29xP-m4 ». */
        fun generatePassword(): String {
            val rnd = SecureRandom()
            val raw = (1..10).map { ALPHABET[rnd.nextInt(ALPHABET.length)] }.joinToString("")
            return "${raw.substring(0, 4)}-${raw.substring(4, 8)}-${raw.substring(8)}"
        }
    }
}
