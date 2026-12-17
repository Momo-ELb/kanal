package be.elbejjati.filezz.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Un élément de la corbeille Filezz. [trashDir] est le dossier `.FilezzTrash` du volume qui le contient. */
data class TrashEntry(
    val id: String,
    val name: String,
    val originalPath: String,
    val deletedAt: Long,
    val size: Long,
    val isDir: Boolean,
    val trashDir: File,
) {
    val stored: File get() = File(trashDir, id)
    val kind: Kind get() = Kinds.of(name, isDir)
    val originalParent: String get() = originalPath.substringBeforeLast('/', "")

    fun expiresAt(retentionMs: Long = TrashStore.RETENTION_MS) = deletedAt + retentionMs

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("path", originalPath)
        .put("deletedAt", deletedAt).put("size", size).put("isDir", isDir)

    companion object {
        fun fromJson(o: JSONObject, dir: File) = TrashEntry(
            id = o.getString("id"),
            name = o.getString("name"),
            originalPath = o.getString("path"),
            deletedAt = o.optLong("deletedAt"),
            size = o.optLong("size"),
            isDir = o.optBoolean("isDir"),
            trashDir = dir,
        )
    }
}

/**
 * Corbeille Filezz : les éléments supprimés sont déplacés (simple renommage, sans copie) dans un dossier
 * caché `.FilezzTrash` à la racine de leur volume, avec un index JSON. Ils sont effacés après [RETENTION_MS].
 * [roots] : racines des volumes (stockage interne, cartes SD). [now] : horloge (remplaçable dans les tests).
 */
class TrashStore(
    private val roots: () -> List<File>,
    private val now: () -> Long = System::currentTimeMillis,
) {
    companion object {
        const val DIR = ".FilezzTrash"
        private const val INDEX = "index.json"
        const val RETENTION_MS = 30L * 24 * 60 * 60 * 1000

        fun isInsideTrash(file: File): Boolean = file.absolutePath.split('/').contains(DIR)
    }

    private val lock = Any()

    private fun rootFor(file: File): File {
        val path = file.absolutePath
        val all = roots()
        return all.filter { val r = it.absolutePath.trimEnd('/'); path == r || path.startsWith("$r/") }
            .maxByOrNull { it.absolutePath.length }
            ?: all.firstOrNull()
            ?: file.parentFile
            ?: file
    }

    private fun trashDir(root: File): File = File(root, DIR)

    private fun readIndex(dir: File): MutableList<TrashEntry> {
        val f = File(dir, INDEX)
        if (!f.isFile) return mutableListOf()
        return runCatching {
            val a = JSONObject(f.readText()).optJSONArray("items") ?: JSONArray()
            (0 until a.length()).map { TrashEntry.fromJson(a.getJSONObject(it), dir) }.toMutableList()
        }.getOrDefault(mutableListOf())
    }

    private fun writeIndex(dir: File, entries: List<TrashEntry>) {
        dir.mkdirs()
        val tmp = File(dir, "$INDEX.tmp")
        tmp.writeText(JSONObject().put("items", JSONArray().apply { entries.forEach { put(it.toJson()) } }).toString())
        if (!tmp.renameTo(File(dir, INDEX))) {
            File(dir, INDEX).writeText(tmp.readText())
            tmp.delete()
        }
    }

    private fun prepare(dir: File) {
        dir.mkdirs()
        // Les fichiers de la corbeille n'apparaissent pas dans la galerie.
        File(dir, ".nomedia").let { if (!it.exists()) runCatching { it.createNewFile() } }
    }

    /**
     * Met [files] à la corbeille. Un élément déjà dans une corbeille est supprimé pour de bon.
     * Renvoie les entrées créées (les éléments qui n'ont pas pu être déplacés n'y sont pas).
     */
    fun moveToTrash(files: List<File>): List<TrashEntry> = synchronized(lock) {
        val created = ArrayList<TrashEntry>()
        files.groupBy { trashDir(rootFor(it)) }.forEach { (dir, group) ->
            val index = readIndex(dir)
            for (f in group) {
                if (!f.exists()) continue
                if (isInsideTrash(f)) { f.deleteRecursively(); continue }
                prepare(dir)
                val id = UUID.randomUUID().toString()
                val size = if (f.isDirectory) f.walkTopDown().filter { it.isFile }.sumOf { it.length() } else f.length()
                val entry = TrashEntry(id, f.name, f.absolutePath, now(), size, f.isDirectory, dir)
                val moved = f.renameTo(entry.stored) || runCatching {
                    // Autre système de fichiers : copie puis suppression.
                    f.copyRecursively(entry.stored, overwrite = false) && f.deleteRecursively()
                }.getOrDefault(false)
                if (moved) {
                    index += entry
                    created += entry
                } else {
                    entry.stored.deleteRecursively()
                }
            }
            writeIndex(dir, index)
        }
        created
    }

    /** Tous les éléments, du plus récent au plus ancien. Les entrées dont le fichier a disparu sont oubliées. */
    fun list(): List<TrashEntry> = synchronized(lock) {
        roots().map { trashDir(it) }.distinct().flatMap { dir ->
            val index = readIndex(dir)
            val alive = index.filter { it.stored.exists() }
            if (alive.size != index.size) writeIndex(dir, alive)
            alive
        }.sortedByDescending { it.deletedAt }
    }

    fun totalSize(): Long = list().sumOf { it.size }

    /**
     * Remet les éléments à leur place. Si un fichier du même nom y est revenu entre-temps, l'élément restauré
     * prend un nom numéroté (« devis (2).pdf »). Le dossier d'origine est recréé s'il a été supprimé.
     */
    fun restore(entries: List<TrashEntry>): List<File> = synchronized(lock) {
        val restored = ArrayList<File>()
        entries.groupBy { it.trashDir }.forEach { (dir, group) ->
            val index = readIndex(dir)
            for (e in group) {
                if (!e.stored.exists()) { index.removeAll { it.id == e.id }; continue }
                val original = File(e.originalPath)
                val parent = original.parentFile ?: continue
                parent.mkdirs()
                val target = if (original.exists()) FileOps.uniqueTarget(parent, e.name) else original
                val ok = e.stored.renameTo(target) || runCatching {
                    e.stored.copyRecursively(target, overwrite = false) && e.stored.deleteRecursively()
                }.getOrDefault(false)
                if (ok) {
                    index.removeAll { it.id == e.id }
                    restored += target
                }
            }
            writeIndex(dir, index)
        }
        restored
    }

    /** Efface définitivement ces éléments. Renvoie le nombre d'éléments effacés. */
    fun deleteForever(entries: List<TrashEntry>): Int = synchronized(lock) {
        var n = 0
        entries.groupBy { it.trashDir }.forEach { (dir, group) ->
            val index = readIndex(dir)
            for (e in group) {
                if (!e.stored.exists() || e.stored.deleteRecursively()) {
                    index.removeAll { it.id == e.id }
                    n++
                }
            }
            writeIndex(dir, index)
        }
        n
    }

    fun empty(): Int = deleteForever(list())

    /** Efface ce qui est à la corbeille depuis plus de [retentionMs]. */
    fun purgeExpired(retentionMs: Long = RETENTION_MS): Int {
        val t = now()
        return deleteForever(list().filter { t - it.deletedAt >= retentionMs })
    }
}
