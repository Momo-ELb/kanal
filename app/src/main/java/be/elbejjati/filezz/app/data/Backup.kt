package be.elbejjati.filezz.app.data

import be.elbejjati.filezz.app.util.tr
import be.elbejjati.filezz.app.util.trn

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

// =============================================================================================
// Sauvegarde automatique : les nouveaux fichiers de quelques dossiers partent vers une connexion enregistrée
// (NAS en SMB, PC en SFTP, WebDAV, autre appareil Filezz). Jamais d'écrasement, jamais de suppression.
// Cette partie ne dépend pas d'Android : la planification (WorkManager) est dans `backup/`.
// =============================================================================================

/** Un dossier sauvegardé et le sous-dossier qui le reçoit sous la destination (« DCIM/Camera »). */
data class BackupSource(val dir: File, val remoteSub: String)

enum class BackupOutcome { OK, UNREACHABLE, ERROR, CANCELLED }

/** Une passe de sauvegarde, gardée dans l'historique. */
data class BackupRun(
    val at: Long,
    val outcome: BackupOutcome,
    val sent: Int = 0,
    val bytes: Long = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    val left: Int = 0,
    val message: String = "",
) {
    fun toJson(): JSONObject = JSONObject().put("at", at).put("outcome", outcome.name).put("sent", sent).put("bytes", bytes)
        .put("skipped", skipped).put("failed", failed).put("left", left).put("message", message)

    companion object {
        fun fromJson(o: JSONObject) = BackupRun(
            o.optLong("at"), runCatching { BackupOutcome.valueOf(o.optString("outcome")) }.getOrDefault(BackupOutcome.ERROR),
            o.optInt("sent"), o.optLong("bytes"), o.optInt("skipped"), o.optInt("failed"), o.optInt("left"), o.optString("message"),
        )
    }
}

/** Avancement : fichier [index] sur [total], [bytes] envoyés sur [totalBytes]. */
data class BackupProgress(val index: Int, val total: Int, val name: String, val bytes: Long, val totalBytes: Long)

/**
 * Ce qui est déjà sauvegardé, par destination : un journal où l'on n'ajoute qu'une ligne par fichier envoyé
 * (chemin, taille, date : un fichier modifié repart), l'envoi en cours (nettoyé s'il a été coupé) et l'historique.
 */
class BackupIndex(private val dir: File) {
    data class Pending(val destKey: String, val remotePath: String, val size: Long)

    private val doneFile get() = File(dir, "backup-done.log")
    private val pendingFile get() = File(dir, "backup-pending.json")
    private val historyFile get() = File(dir, "backup-history.json")
    private val done: MutableSet<String> by lazy {
        HashSet<String>().apply { runCatching { doneFile.forEachLine { if (it.isNotBlank()) add(it) } } }
    }

    private fun key(destKey: String, f: File) = "$destKey$SEP${f.absolutePath}$SEP${f.length()}$SEP${f.lastModified()}"

    @Synchronized fun isDone(destKey: String, f: File) = key(destKey, f) in done

    @Synchronized fun markDone(destKey: String, f: File) {
        if (f.absolutePath.contains('\n')) return
        val k = key(destKey, f)
        if (done.add(k)) {
            dir.mkdirs()
            doneFile.appendText(k + "\n")
        }
    }

    @Synchronized fun countDone(destKey: String): Int = done.count { it.startsWith(destKey + SEP) }

    @Synchronized fun pending(): Pending? = runCatching {
        val o = JSONObject(pendingFile.readText())
        Pending(o.getString("dest"), o.getString("path"), o.getLong("size"))
    }.getOrNull()

    @Synchronized fun setPending(p: Pending?) {
        if (p == null) { pendingFile.delete(); return }
        dir.mkdirs()
        pendingFile.writeText(JSONObject().put("dest", p.destKey).put("path", p.remotePath).put("size", p.size).toString())
    }

    @Synchronized fun history(): List<BackupRun> = runCatching {
        val a = JSONArray(historyFile.readText())
        (0 until a.length()).map { BackupRun.fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    @Synchronized fun addRun(run: BackupRun) {
        val list = (listOf(run) + history()).take(MAX_HISTORY)
        dir.mkdirs()
        historyFile.writeText(JSONArray().apply { list.forEach { put(it.toJson()) } }.toString())
    }

    companion object {
        private const val SEP = "\u0001"
        const val MAX_HISTORY = 30
    }
}

object Reach {
    /** Vrai si [host]:[port] accepte une connexion TCP dans le délai. */
    fun tcp(host: String, port: Int, timeoutMs: Int = 3000): Boolean =
        host.isNotBlank() && runCatching { Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }; true }.getOrDefault(false)
}

/**
 * Une passe de sauvegarde vers [fs] : chaque fichier pas encore envoyé de [sources] va dans
 * `remoteRoot/remoteSub/chemin relatif`. Déjà là avec la même taille : noté comme fait. Même nom, autre taille :
 * envoyé sous « nom (2).ext ». Destination injoignable : on s'arrête sans rien noter, la passe suivante reprend.
 */
class BackupRunner(
    private val fs: RemoteFs,
    private val destKey: String,
    private val remoteRoot: String,
    private val sources: List<BackupSource>,
    private val index: BackupIndex,
    private val reachable: () -> Boolean = { true },
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Fichiers à envoyer (les plus récents d'abord) et leur dossier distant. */
    fun candidates(): List<Pair<File, String>> {
        val out = ArrayList<Pair<File, String>>()
        val seen = HashSet<String>()
        for (src in sources) {
            if (!src.dir.isDirectory) continue
            src.dir.walkTopDown()
                .onEnter { it == src.dir || !it.name.startsWith(".") }
                .onFail { _, _ -> }
                .filter { it.isFile && !it.name.startsWith(".") && seen.add(it.absolutePath) && !index.isDone(destKey, it) }
                .forEach { f ->
                    val rel = f.parentFile!!.relativeTo(src.dir).invariantSeparatorsPath
                    out += f to RemotePaths.join(RemotePaths.join(remoteRoot, src.remoteSub), rel)
                }
        }
        return out.sortedByDescending { it.first.lastModified() }
    }

    suspend fun run(onProgress: (BackupProgress) -> Unit = {}): BackupRun {
        val ctx = currentCoroutineContext()
        if (!reachable()) return record(BackupRun(now(), BackupOutcome.UNREACHABLE, left = candidates().size, message = tr("Destination injoignable")))
        val todo = candidates()
        var sent = 0
        var bytes = 0L
        var skipped = 0
        var failed = 0
        var consecutive = 0
        var lastError: Throwable? = null
        fun result(outcome: BackupOutcome, message: String = "") =
            BackupRun(now(), outcome, sent, bytes, skipped, failed, (todo.size - sent - skipped).coerceAtLeast(0), message)
        try {
            cleanPending()
            if (todo.isEmpty()) return record(result(BackupOutcome.OK))
            val totalBytes = todo.sumOf { it.first.length() }
            val listings = HashMap<String, MutableMap<String, Long>>()
            val dirsOk = HashSet<String>()
            for ((i, item) in todo.withIndex()) {
                ctx.ensureActive()
                val (f, remoteDir) = item
                if (!f.isFile) { skipped++; continue }
                try {
                    ensureDir(remoteDir, dirsOk)
                    val listing = listings.getOrPut(remoteDir) {
                        fs.list(remoteDir).filter { !it.isDir }.associate { it.name to it.size }.toMutableMap()
                    }
                    val size = f.length()
                    if (alreadyThere(listing, f.name, size)) {
                        index.markDone(destKey, f)
                        skipped++
                        continue
                    }
                    val target = uniqueName(listing.keys, f.name)
                    index.setPending(BackupIndex.Pending(destKey, RemotePaths.join(remoteDir, target), size))
                    var inFile = 0L
                    onProgress(BackupProgress(i + 1, todo.size, f.name, bytes, totalBytes))
                    fs.upload(f, remoteDir) { n, _ ->
                        inFile += n
                        onProgress(BackupProgress(i + 1, todo.size, f.name, bytes + inFile, totalBytes))
                    }
                    listing[target] = size
                    index.markDone(destKey, f)
                    index.setPending(null)
                    sent++
                    bytes += size
                    consecutive = 0
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (!reachable()) return record(result(BackupOutcome.UNREACHABLE, tr("Destination injoignable")))
                    failed++
                    consecutive++
                    lastError = e
                    if (consecutive >= 3) return record(result(BackupOutcome.ERROR, Remotes.describe(e)))
                }
            }
            return record(
                if (failed > 0) result(BackupOutcome.ERROR, tr("%1\$s non envoyé%2\$s : %3\$s", trn(failed, tr("1 fichier"), tr("%1\$s fichiers", failed)), if (failed > 1) "s" else "", lastError?.let { Remotes.describe(it) }))
                else result(BackupOutcome.OK),
            )
        } catch (e: CancellationException) {
            record(result(BackupOutcome.CANCELLED, tr("Interrompue")))
            throw e
        } catch (e: Exception) {
            return record(result(if (reachable()) BackupOutcome.ERROR else BackupOutcome.UNREACHABLE, Remotes.describe(e)))
        }
    }

    /** Un envoi coupé la dernière fois a pu laisser un fichier incomplet : on l'efface (taille différente seulement). */
    private fun cleanPending() {
        val p = index.pending() ?: return
        if (p.destKey == destKey) {
            val st = runCatching { fs.stat(p.remotePath) }.getOrNull()
            if (st != null && !st.isDir && st.size != p.size) runCatching { fs.delete(p.remotePath, false) }
        }
        index.setPending(null)
    }

    private fun ensureDir(path: String, ok: MutableSet<String>) {
        val parts = path.trim('/').split('/').filter { it.isNotEmpty() }
        var cur = ""
        for (p in parts) {
            cur = RemotePaths.join(cur, p)
            if (cur in ok) continue
            val st = fs.stat(cur)
            if (st == null) fs.mkdir(cur) else if (!st.isDir) throw IOException(tr("« %1\$s » n’est pas un dossier", cur))
            ok += cur
        }
    }

    private fun record(run: BackupRun): BackupRun = run.also { index.addRun(it) }

    companion object {
        /** Déjà sur la destination : même nom (ou « nom (2).ext »…) et même taille. */
        fun alreadyThere(listing: Map<String, Long>, name: String, size: Long): Boolean {
            if (listing[name] == size) return true
            val dot = name.lastIndexOf('.')
            val base = if (dot > 0) name.substring(0, dot) else name
            val ext = if (dot > 0) name.substring(dot) else ""
            val variant = Regex(Regex.escape(base) + " \\(\\d+\\)" + Regex.escape(ext))
            return listing.any { (n, s) -> s == size && variant.matches(n) }
        }

        /** « nom.ext » s'il est libre dans [taken], sinon « nom (2).ext »… (même règle que les envois). */
        fun uniqueName(taken: Set<String>, name: String): String {
            if (name !in taken) return name
            val dot = name.lastIndexOf('.')
            val base = if (dot > 0) name.substring(0, dot) else name
            val ext = if (dot > 0) name.substring(dot) else ""
            var i = 2
            while ("$base ($i)$ext" in taken) i++
            return "$base ($i)$ext"
        }
    }
}
