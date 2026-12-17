package be.elbejjati.filezz.app.data

import be.elbejjati.filezz.app.util.tr

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class RenameMode { PATTERN, REPLACE }

/**
 * Règle de renommage en masse.
 * - [RenameMode.PATTERN] : [pattern] avec les jetons {nom}, {n}, {date}, {heure}, {dossier}. L'extension est gardée.
 * - [RenameMode.REPLACE] : remplace [find] par [replace] dans le nom (sans l'extension).
 */
data class RenameRule(
    val mode: RenameMode = RenameMode.PATTERN,
    val pattern: String = "{nom}",
    val find: String = "",
    val replace: String = "",
    val ignoreCase: Boolean = true,
    val start: Int = 1,
    val digits: Int = 2,
)

/** Ce que deviendra un fichier. [problem] explique pourquoi ce renommage est impossible (nom en double, interdit…). */
data class RenamePlan(val file: File, val newName: String, val problem: String? = null) {
    val changed: Boolean get() = newName != file.name
}

object BulkRename {
    val TOKENS = listOf("{nom}", "{n}", "{date}", "{heure}", "{dossier}")
    private const val MAX_NAME_BYTES = 255

    private fun split(f: File): Pair<String, String> {
        if (f.isDirectory) return f.name to ""
        val dot = f.name.lastIndexOf('.')
        return if (dot > 0) f.name.substring(0, dot) to f.name.substring(dot) else f.name to ""
    }

    /** Calcule les nouveaux noms, dans l'ordre de [files] (c'est l'ordre de la numérotation). */
    fun plan(files: List<File>, rule: RenameRule, dateOf: (File) -> Long = { it.lastModified() }): List<RenamePlan> {
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
        val timeFmt = SimpleDateFormat("HH-mm-ss", Locale.ROOT)
        val raw = files.mapIndexed { i, f ->
            val (base, ext) = split(f)
            val newBase = when (rule.mode) {
                RenameMode.PATTERN -> {
                    val needsDate = rule.pattern.contains("{date}") || rule.pattern.contains("{heure}")
                    val d = if (needsDate) Date(dateOf(f)) else null
                    rule.pattern
                        .replace("{nom}", base)
                        .replace("{n}", (rule.start + i).toString().padStart(rule.digits.coerceIn(1, 9), '0'))
                        .replace("{date}", d?.let { dateFmt.format(it) } ?: "")
                        .replace("{heure}", d?.let { timeFmt.format(it) } ?: "")
                        .replace("{dossier}", f.parentFile?.name ?: "")
                }
                RenameMode.REPLACE ->
                    if (rule.find.isEmpty()) base
                    else base.replace(rule.find, rule.replace, ignoreCase = rule.ignoreCase)
            }
            Triple(f, newBase.trim() + ext, newBase.isBlank())
        }

        // Le stockage partagé d'Android ne distingue pas majuscules et minuscules : on compare sans la casse.
        val batch = files.map { it.absolutePath.lowercase(Locale.ROOT) }.toSet()
        val counts = raw.groupingBy { (f, n, _) -> "${f.parent}/$n".lowercase(Locale.ROOT) }.eachCount()
        val existing = HashMap<String, Set<String>>()
        fun namesIn(dir: File?): Set<String> = existing.getOrPut(dir?.absolutePath ?: "") {
            dir?.list()?.map { it.lowercase(Locale.ROOT) }?.toSet() ?: emptySet()
        }
        return raw.map { (f, name, emptyBase) ->
            val lower = name.lowercase(Locale.ROOT)
            val problem = when {
                emptyBase || name.isBlank() || name == "." || name == ".." -> tr("Nom vide")
                name.contains('/') || name.contains('\u0000') -> tr("Caractère interdit « / »")
                name.toByteArray(Charsets.UTF_8).size > MAX_NAME_BYTES -> tr("Nom trop long")
                (counts["${f.parent}/$name".lowercase(Locale.ROOT)] ?: 0) > 1 -> tr("Même nom qu’un autre fichier")
                lower != f.name.lowercase(Locale.ROOT) && lower in namesIn(f.parentFile) &&
                    "${f.parent}/$lower".lowercase(Locale.ROOT) !in batch -> tr("Existe déjà dans le dossier")
                else -> null
            }
            RenamePlan(f, name, problem)
        }
    }

    /**
     * Applique les renommages valides. En deux temps (nom provisoire, puis nom final) pour que les échanges
     * (a → b, b → a) et les changements de casse fonctionnent. Renvoie le nombre de fichiers renommés.
     */
    fun apply(plans: List<RenamePlan>): Int {
        val todo = plans.filter { it.changed && it.problem == null }
        val tag = UUID.randomUUID().toString().take(8)
        val staged = todo.mapIndexedNotNull { i, p ->
            val tmp = File(p.file.parentFile, ".filezz-rename-$tag-$i")
            if (p.file.renameTo(tmp)) Triple(p, tmp, File(p.file.parentFile, p.newName)) else null
        }
        var n = 0
        for ((p, tmp, target) in staged) {
            if (!target.exists() && tmp.renameTo(target)) n++
            else tmp.renameTo(p.file) // on remet l'ancien nom
        }
        return n
    }
}
