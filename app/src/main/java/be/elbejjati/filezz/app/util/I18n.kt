package be.elbejjati.filezz.app.util

import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Traductions de Filezz, à la manière de gettext : le texte français du code est la clé.
 * `resources/i18n/<langue>.json` associe chaque texte français à sa traduction ; ce qui manque retombe sur l'anglais,
 * puis sur le français. Modèles : `%1$s`, `%2$s`… (ordre libre dans la traduction) et `%%` pour un « % ».
 * JVM pur : les tests d'intégration tournent en français (langue par défaut).
 */
object I18n {
    /** Langues de l'app : codes Android et Google Play (pt = portugais du Brésil, es = espagnol d'Espagne). */
    val supported = listOf("fr", "en", "nl", "tr", "ru", "ar", "pt", "es", "it")

    /** Nom de chaque langue dans sa propre langue (choix de la langue). */
    val names = linkedMapOf(
        "fr" to "Français", "en" to "English", "nl" to "Nederlands", "tr" to "Türkçe", "ru" to "Русский",
        "ar" to "العربية", "pt" to "Português (Brasil)", "es" to "Español", "it" to "Italiano",
    )

    @Volatile
    var lang: String = "fr"
        private set

    val locale: Locale
        get() = when (lang) {
            "pt" -> Locale("pt", "BR")
            "es" -> Locale("es", "ES")
            else -> Locale(lang)
        }

    /** Langue écrite de droite à gauche (arabe). */
    val rtl: Boolean get() = lang == "ar"

    private val tables = ConcurrentHashMap<String, Map<String, String>>()

    /** « fr-BE », « pt_BR », « de » → une langue de l'app (l'anglais si elle n'est pas traduite). */
    fun resolve(code: String?): String {
        val c = code.orEmpty().lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')
        return when {
            c in supported -> c
            c.isEmpty() -> "fr"
            else -> "en"
        }
    }

    fun set(code: String?) {
        lang = resolve(code)
    }

    fun table(l: String): Map<String, String> = tables.getOrPut(l) { load(l) }

    private fun load(l: String): Map<String, String> = runCatching {
        val text = I18n::class.java.getResourceAsStream("/i18n/$l.json")?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: return@runCatching emptyMap<String, String>()
        val o = JSONObject(text)
        o.keys().asSequence().associateWith { o.getString(it) }.filterValues { it.isNotEmpty() }
    }.getOrDefault(emptyMap())

    fun tr(src: String, args: Array<out Any?>): String {
        val pattern = if (lang == "fr") src else table(lang)[src] ?: table("en")[src] ?: src
        return format(pattern, args)
    }

    /** Remplace `%N$s` par le N-ième argument et `%%` par `%`. Le reste est gardé tel quel. */
    fun format(p: String, args: Array<out Any?>): String {
        if (p.indexOf('%') < 0) return p
        val sb = StringBuilder(p.length + 16)
        var i = 0
        while (i < p.length) {
            val c = p[i]
            if (c == '%' && i + 1 < p.length) {
                if (p[i + 1] == '%') { sb.append('%'); i += 2; continue }
                var j = i + 1
                while (j < p.length && p[j].isDigit()) j++
                if (j > i + 1 && j + 1 < p.length && p[j] == '$' && p[j + 1] == 's') {
                    val n = p.substring(i + 1, j).toInt()
                    sb.append(args.getOrNull(n - 1)?.toString() ?: "")
                    i = j + 2
                    continue
                }
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    /** Singulier ou pluriel selon la règle de la langue (le français met 0 et 1 au singulier). */
    fun isOne(n: Long): Boolean = when (lang) {
        "fr", "pt" -> n == 0L || n == 1L
        "ru" -> n % 10 == 1L && n % 100 != 11L
        else -> n == 1L
    }
}

/** Le texte [src] (français) dans la langue de l'app, modèles `%1$s`… remplacés par [args]. */
fun tr(src: String, vararg args: Any?): String = I18n.tr(src, args)

/** [one] ou [other] (déjà traduits) selon [n] et la règle de pluriel de la langue. */
fun trn(n: Number, one: String, other: String): String = if (I18n.isOne(n.toLong())) one else other

/**
 * Une adresse ou un chemin à afficher tel quel. Dans un texte arabe, « 192.168.1.42:8080/?k=7Q4M2X » ou « /storage/emulated/0 »
 * seraient remis dans le désordre : les marques Unicode LRI et PDI les gardent de gauche à droite. À l'affichage seulement,
 * jamais dans ce qui est copié ou ouvert.
 */
fun ltr(s: String): String = if (I18n.rtl) "\u2066$s\u2069" else s

/**
 * Côté Android : la langue choisie dans Filezz (vide = celle du téléphone) est lue dans les préférences, appliquée à
 * [I18n] et au contexte (ressources, sens de lecture de droite à gauche pour l'arabe).
 */
object AppLanguage {
    const val PREFS = "filezz"
    const val KEY = "language"

    fun chosen(context: android.content.Context): String =
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).getString(KEY, "").orEmpty()

    /** À appeler dans `attachBaseContext` : met [I18n] à jour et rend le contexte dans cette langue. */
    fun wrap(base: android.content.Context): android.content.Context {
        val code = chosen(base)
        val system = base.resources.configuration.locales.get(0)?.language
        I18n.set(code.ifEmpty { system })
        if (code.isEmpty()) return base
        val cfg = android.content.res.Configuration(base.resources.configuration)
        cfg.setLocale(I18n.locale)
        cfg.setLayoutDirection(I18n.locale)
        return base.createConfigurationContext(cfg)
    }

    /** Enregistre la langue puis relance Filezz pour que tous les textes la prennent. */
    fun change(context: android.content.Context, code: String) {
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit().putString(KEY, code).commit()
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(launch)
        Runtime.getRuntime().exit(0)
    }
}
