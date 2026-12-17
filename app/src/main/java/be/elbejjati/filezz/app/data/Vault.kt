package be.elbejjati.filezz.app.data

import be.elbejjati.filezz.app.util.tr

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class WrongPasswordException : IOException(tr("Mot de passe incorrect"))
class VaultCorruptedException(what: String) : IOException(tr("Coffre abîmé : %1\$s", what))

/**
 * Un fichier du coffre. [path] : chemin dans le coffre (« Papiers/passeport.jpg »), jamais écrit en clair sur le disque.
 * [origin] : dossier d'où il vient (pour « Sortir du coffre »), vide s'il est inconnu.
 */
data class VaultEntry(
    val id: String,
    val path: String,
    val size: Long,
    val modified: Long,
    val added: Long,
    val origin: String = "",
) {
    val name: String get() = path.substringAfterLast('/')
    val folder: String get() = path.substringBeforeLast('/', "")

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("path", path).put("size", size).put("modified", modified).put("added", added).put("origin", origin)

    companion object {
        fun fromJson(o: JSONObject) = VaultEntry(
            o.getString("id"), o.getString("path"), o.optLong("size"), o.optLong("modified"), o.optLong("added"), o.optString("origin"),
        )
    }
}

/** Ce qu'on voit dans un dossier du coffre : des sous-dossiers (nom, nombre de fichiers dedans) et des fichiers. */
data class VaultListing(val folders: List<Pair<String, Int>>, val files: List<VaultEntry>)

/**
 * Coffre chiffré de Filezz, dans un dossier caché du stockage : il survit à une réinstallation, seul le mot de passe l'ouvre.
 *
 * - Une clé maître aléatoire (AES-256) chiffre tout. `vault.json` la garde chiffrée par une clé tirée du mot de passe
 *   (PBKDF2-HMAC-SHA256, sel aléatoire). Changer de mot de passe ne rechiffre que cette clé.
 * - Chaque fichier : `blobs/<id>.kv`, AES-256-GCM par morceaux de 64 Kio. Nonce = préfixe aléatoire du fichier + numéro
 *   du morceau ; les données associées portent l'identifiant du fichier et la marque du dernier morceau : un fichier
 *   tronqué, réordonné, modifié ou mis à la place d'un autre est refusé.
 * - Noms, dossiers, tailles et dates sont dans `index.kv`, chiffré lui aussi : rien n'apparaît en clair.
 */
class VaultStore private constructor(val dir: File, private val key: ByteArray) {

    private val blobs = File(dir, "blobs")
    private var entries: MutableList<VaultEntry> = readIndex().toMutableList()

    /** La clé maître (pour la copie protégée par l'empreinte). */
    fun masterKey(): ByteArray = key.copyOf()

    fun entries(): List<VaultEntry> = entries.toList()

    fun totalSize(): Long = entries.sumOf { it.size }

    fun blobOf(entry: VaultEntry) = File(blobs, "${entry.id}.kv")

    fun list(folder: String = ""): VaultListing {
        val prefix = folder.trim('/').let { if (it.isEmpty()) "" else "$it/" }
        val inside = entries.filter { it.path.startsWith(prefix) }
        val files = inside.filter { !it.path.removePrefix(prefix).contains('/') }.sortedBy { it.name.lowercase() }
        val folders = inside.filter { it.path.removePrefix(prefix).contains('/') }
            .groupBy { it.path.removePrefix(prefix).substringBefore('/') }
            .map { (name, list) -> name to list.size }
            .sortedBy { it.first.lowercase() }
        return VaultListing(folders, files)
    }

    // --- Ajouter ----------------------------------------------------------------------------------

    /** Chiffre [file] (ou tout un dossier, avec ses sous-dossiers) dans le coffre, sous [folder]. L'original reste en place. */
    suspend fun add(file: File, folder: String = "", onBytes: (Long, String) -> Unit = { _, _ -> }): List<VaultEntry> {
        val added = ArrayList<VaultEntry>()
        val base = folder.trim('/')
        try {
            if (file.isDirectory) {
                val root = uniquePath(join(base, file.name), dir = true)
                file.walkTopDown().filter { it.isFile }.sortedBy { it.path }.toList().forEach { f ->
                    val rel = f.relativeTo(file).invariantSeparatorsPath
                    added += f.inputStream().buffered(CHUNK).use {
                        put(join(root, rel), it, f.lastModified(), f.parentFile?.absolutePath.orEmpty(), f.name, onBytes)
                    }
                    if (added.size % 25 == 0) writeIndex()
                }
            } else {
                added += file.inputStream().buffered(CHUNK).use {
                    put(uniquePath(join(base, file.name), dir = false), it, file.lastModified(), file.parentFile?.absolutePath.orEmpty(), file.name, onBytes)
                }
            }
        } finally {
            if (added.isNotEmpty()) writeIndex()
        }
        return added
    }

    /** Chiffre un flux (fichier partagé par une autre app, import). */
    suspend fun addStream(
        name: String, input: InputStream, modified: Long, folder: String = "", origin: String = "",
        onBytes: (Long, String) -> Unit = { _, _ -> },
    ): VaultEntry {
        val e = put(uniquePath(join(folder.trim('/'), safe(name)), dir = false), input, modified, origin, name, onBytes)
        writeIndex()
        return e
    }

    private suspend fun put(path: String, input: InputStream, modified: Long, origin: String, label: String, onBytes: (Long, String) -> Unit): VaultEntry {
        val id = UUID.randomUUID().toString()
        blobs.mkdirs()
        val target = File(blobs, "$id.kv")
        val size = try {
            target.outputStream().buffered(CHUNK * 2).use { out -> encrypt(input, out, id) { n -> onBytes(n, label) } }
        } catch (e: Throwable) {
            target.delete()
            throw e
        }
        return VaultEntry(id, path, size, modified, System.currentTimeMillis(), origin).also { entries += it }
    }

    // --- Lire, sortir, ranger ----------------------------------------------------------------------

    /** Déchiffre [entry] dans [out] ; [VaultCorruptedException] si le fichier a été modifié ou tronqué. */
    suspend fun read(entry: VaultEntry, out: OutputStream, onBytes: (Long) -> Unit = {}) {
        val f = blobOf(entry)
        if (!f.isFile) throw VaultCorruptedException(tr("fichier manquant (%1\$s)", entry.name))
        f.inputStream().buffered(CHUNK * 2).use { decrypt(it, out, entry.id, onBytes) }
    }

    /** Déchiffre [entry] dans [destDir] (sans écraser : « nom (2).ext »), avec sa date d'origine. */
    suspend fun exportTo(entry: VaultEntry, destDir: File, onBytes: (Long) -> Unit = {}): File {
        destDir.mkdirs()
        val target = FileOps.uniqueTarget(destDir, entry.name)
        try {
            target.outputStream().buffered(CHUNK).use { read(entry, it, onBytes) }
        } catch (e: Throwable) {
            target.delete()
            throw e
        }
        if (entry.modified > 0) target.setLastModified(entry.modified)
        return target
    }

    /** Remplace le contenu de [entry] par [file] (copie déchiffrée modifiée dans l'éditeur, par exemple). */
    suspend fun replace(entry: VaultEntry, file: File, onBytes: (Long, String) -> Unit = { _, _ -> }): VaultEntry {
        val fresh = file.inputStream().buffered(CHUNK).use { put(entry.path, it, file.lastModified(), entry.origin, entry.name, onBytes) }
        val kept = fresh.copy(added = entry.added)
        entries = entries.filter { it.id != entry.id }.map { if (it.id == fresh.id) kept else it }.toMutableList()
        blobOf(entry).delete()
        writeIndex()
        return kept
    }

    fun delete(entry: VaultEntry) {
        blobOf(entry).delete()
        entries.removeAll { it.id == entry.id }
        writeIndex()
    }

    /** Supprime tout un dossier du coffre. Rend le nombre de fichiers supprimés. */
    fun deleteFolder(folder: String): Int {
        val prefix = folder.trim('/') + "/"
        val gone = entries.filter { it.path.startsWith(prefix) }
        gone.forEach { blobOf(it).delete() }
        entries.removeAll { it.path.startsWith(prefix) }
        writeIndex()
        return gone.size
    }

    fun rename(entry: VaultEntry, newName: String): VaultEntry {
        val clean = newName.trim()
        if (clean.isEmpty() || clean.contains('/') || clean == "." || clean == "..") throw IOException(tr("Nom invalide"))
        val path = join(entry.folder, clean)
        if (entries.any { it.path == path && it.id != entry.id }) throw IOException(tr("« %1\$s » existe déjà", clean))
        val e = entry.copy(path = path)
        entries = entries.map { if (it.id == entry.id) e else it }.toMutableList()
        writeIndex()
        return e
    }

    /** Nouveau mot de passe : seule la clé maître est rechiffrée, les fichiers ne bougent pas. */
    fun changePassword(newPassword: String, iterations: Int = DEFAULT_ITERATIONS) {
        writeHeader(dir, newPassword, key, iterations)
    }

    /** Efface la clé de la mémoire : le coffre est refermé, cette instance ne sert plus. */
    fun lock() {
        key.fill(0)
        entries.clear()
    }

    // --- Index ------------------------------------------------------------------------------------

    private fun readIndex(): List<VaultEntry> {
        val f = File(dir, INDEX)
        if (!f.isFile) return emptyList()
        val plain = try { openSmall(f.readBytes(), key, AAD_INDEX) } catch (e: AEADBadTagException) { throw VaultCorruptedException("index") }
        val a = JSONObject(String(plain, Charsets.UTF_8)).getJSONArray("entries")
        return (0 until a.length()).map { VaultEntry.fromJson(a.getJSONObject(it)) }
    }

    private fun writeIndex() {
        val json = JSONObject().put("v", 1).put("entries", JSONArray().apply { entries.forEach { put(it.toJson()) } }).toString()
        atomicWrite(File(dir, INDEX), sealSmall(json.toByteArray(Charsets.UTF_8), key, AAD_INDEX))
    }

    private fun join(a: String, b: String) = listOf(a.trim('/'), b.trim('/')).filter { it.isNotEmpty() }.joinToString("/")

    private fun safe(name: String): String {
        val n = name.replace('\\', '/').substringAfterLast('/').trim()
        return if (n.isEmpty() || n == "." || n == "..") "fichier" else n
    }

    /** « dossier/nom.ext » s'il est libre dans le coffre, sinon « nom (2).ext »… */
    private fun uniquePath(path: String, dir: Boolean): String {
        fun taken(p: String) = if (dir) entries.any { it.path.startsWith("$p/") } else entries.any { it.path == p }
        if (!taken(path)) return path
        val folder = path.substringBeforeLast('/', "")
        val name = path.substringAfterLast('/')
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0 && !dir) name.substring(0, dot) else name
        val ext = if (dot > 0 && !dir) name.substring(dot) else ""
        var i = 2
        while (taken(join(folder, "$base ($i)$ext"))) i++
        return join(folder, "$base ($i)$ext")
    }

    // --- Chiffrement par morceaux -----------------------------------------------------------------

    private suspend fun encrypt(input: InputStream, out: OutputStream, id: String, onBytes: (Long) -> Unit): Long {
        val ctx = currentCoroutineContext()
        val prefix = ByteArray(8).also { random.nextBytes(it) }
        out.write(MAGIC)
        out.write(prefix)
        var cur = ByteArray(CHUNK)
        var next = ByteArray(CHUNK)
        var curLen = readFull(input, cur)
        var counter = 0
        var total = 0L
        while (true) {
            ctx.ensureActive()
            // Le morceau suivant est lu d'abord, pour savoir si celui-ci est le dernier.
            val nextLen = if (curLen == CHUNK) readFull(input, next) else 0
            val last = nextLen <= 0
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce(prefix, counter)))
            c.updateAAD(chunkAad(id, last))
            out.write(c.doFinal(cur, 0, curLen))
            total += curLen
            if (curLen > 0) onBytes(curLen.toLong())
            if (last) break
            val t = cur; cur = next; next = t
            curLen = nextLen
            counter++
        }
        return total
    }

    private suspend fun decrypt(input: InputStream, out: OutputStream, id: String, onBytes: (Long) -> Unit) {
        val ctx = currentCoroutineContext()
        val head = ByteArray(MAGIC.size + 8)
        if (readFull(input, head) != head.size || !head.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) throw VaultCorruptedException(tr("en-tête"))
        val prefix = head.copyOfRange(MAGIC.size, head.size)
        val sealed = CHUNK + TAG
        var cur = ByteArray(sealed)
        var next = ByteArray(sealed)
        var curLen = readFull(input, cur)
        var counter = 0
        while (true) {
            ctx.ensureActive()
            if (curLen < TAG) throw VaultCorruptedException(tr("fichier tronqué"))
            val nextLen = if (curLen == sealed) readFull(input, next) else 0
            val last = nextLen <= 0
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce(prefix, counter)))
            c.updateAAD(chunkAad(id, last))
            val plain = try { c.doFinal(cur, 0, curLen) } catch (e: AEADBadTagException) { throw VaultCorruptedException(tr("contenu modifié ou tronqué")) }
            out.write(plain)
            if (plain.isNotEmpty()) onBytes(plain.size.toLong())
            if (last) break
            val t = cur; cur = next; next = t
            curLen = nextLen
            counter++
        }
    }

    companion object {
        /** Dossier du coffre à la racine du stockage interne. */
        const val DIR = ".FilezzVault"
        const val HEADER = "vault.json"
        const val INDEX = "index.kv"
        const val CHUNK = 64 * 1024
        const val MIN_PASSWORD = 6
        const val DEFAULT_ITERATIONS = 210_000
        private const val TAG = 16
        private val MAGIC = "KNV1".toByteArray()
        private val AAD_INDEX = "kanal-vault-index".toByteArray()
        private val AAD_KEY = "kanal-vault-key-v1".toByteArray()
        private val random = SecureRandom()

        fun exists(dir: File) = File(dir, HEADER).isFile

        /** Crée un coffre vide protégé par [password]. */
        fun create(dir: File, password: String, iterations: Int = DEFAULT_ITERATIONS): VaultStore {
            if (exists(dir)) throw IOException(tr("Un coffre existe déjà ici"))
            if (password.length < MIN_PASSWORD) throw IOException(tr("%1\$s caractères au moins", MIN_PASSWORD))
            dir.mkdirs()
            File(dir, ".nomedia").createNewFile()
            val key = ByteArray(32).also { random.nextBytes(it) }
            writeHeader(dir, password, key, iterations)
            return VaultStore(dir, key).also { it.writeIndex() }
        }

        /** Ouvre le coffre avec le mot de passe ; [WrongPasswordException] sinon. */
        fun unlock(dir: File, password: String): VaultStore {
            val f = File(dir, HEADER)
            if (!f.isFile) throw IOException(tr("Pas de coffre ici"))
            val h = JSONObject(f.readText())
            val salt = Base64.getDecoder().decode(h.getString("salt"))
            val pk = passwordKey(password, salt, h.getInt("iterations"))
            val wrapped = Base64.getDecoder().decode(h.getString("key"))
            val key = try { openSmall(wrapped, pk, AAD_KEY) } catch (e: AEADBadTagException) { throw WrongPasswordException() }
            return VaultStore(dir, key)
        }

        /** Ouvre le coffre avec la clé maître (rendue par l'empreinte). Une mauvaise clé est refusée à la lecture de l'index. */
        fun unlockWithKey(dir: File, key: ByteArray): VaultStore {
            if (!exists(dir)) throw IOException(tr("Pas de coffre ici"))
            return VaultStore(dir, key.copyOf())
        }

        private fun writeHeader(dir: File, password: String, key: ByteArray, iterations: Int) {
            if (password.length < MIN_PASSWORD) throw IOException(tr("%1\$s caractères au moins", MIN_PASSWORD))
            val salt = ByteArray(16).also { random.nextBytes(it) }
            val pk = passwordKey(password, salt, iterations)
            val h = JSONObject()
                .put("app", "kanal-vault").put("v", 1)
                .put("kdf", "PBKDF2WithHmacSHA256").put("iterations", iterations).put("salt", Base64.getEncoder().encodeToString(salt))
                .put("key", Base64.getEncoder().encodeToString(sealSmall(key, pk, AAD_KEY)))
            atomicWrite(File(dir, HEADER), h.toString(2).toByteArray())
        }

        private fun passwordKey(password: String, salt: ByteArray, iterations: Int): ByteArray =
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password.toCharArray(), salt, iterations, 256)).encoded

        /** AES-GCM d'un petit bloc : nonce (12 octets) + chiffré + étiquette. */
        fun sealSmall(data: ByteArray, key: ByteArray, aad: ByteArray): ByteArray {
            val iv = ByteArray(12).also { random.nextBytes(it) }
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            c.updateAAD(aad)
            return iv + c.doFinal(data)
        }

        fun openSmall(data: ByteArray, key: ByteArray, aad: ByteArray): ByteArray {
            if (data.size < 12 + TAG) throw VaultCorruptedException(tr("bloc trop court"))
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, data, 0, 12))
            c.updateAAD(aad)
            return c.doFinal(data, 12, data.size - 12)
        }

        /** Données associées d'un morceau : l'identifiant du fichier (un fichier mis à la place d'un autre est refusé) + « dernier ». */
        private fun chunkAad(id: String, last: Boolean): ByteArray = id.toByteArray(Charsets.UTF_8) + byteArrayOf(if (last) 1 else 0)

        private fun nonce(prefix: ByteArray, counter: Int): ByteArray = ByteBuffer.allocate(12).put(prefix).putInt(counter).array()

        private fun readFull(input: InputStream, buf: ByteArray): Int {
            var off = 0
            while (off < buf.size) {
                val n = input.read(buf, off, buf.size - off)
                if (n < 0) break
                off += n
            }
            return off
        }

        private fun atomicWrite(f: File, bytes: ByteArray) {
            val tmp = File(f.path + ".new")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(f)) {
                f.delete()
                if (!tmp.renameTo(f)) throw IOException(tr("Écriture impossible : %1\$s", f.name))
            }
        }
    }
}
