package be.elbejjati.filezz.app

import be.elbejjati.filezz.app.util.I18n
import be.elbejjati.filezz.app.util.ltr
import be.elbejjati.filezz.app.util.tr
import be.elbejjati.filezz.app.util.trn
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date

/**
 * Langues de Filezz : chaque texte du code (clé = texte français dans `tr("…")`) est traduit dans les 8 autres langues,
 * avec les mêmes modèles `%N$s`, et les formats de date restent valides. Retours sur l'anglais puis le français.
 */
class I18nTest {

    private val langs = I18n.supported - "fr"

    @After fun back() = I18n.set("fr")

    /** Textes passés à tr() dans le code Kotlin (littéraux seulement, comme l'extraction des traductions). */
    private fun codeKeys(): Set<String> {
        val root = File("src/main/java").takeIf { it.isDirectory } ?: File("app/src/main/java")
        val re = Regex("""\btr\("((?:[^"\\]|\\.)*)"""")
        return root.walkTopDown().filter { it.extension == "kt" }.flatMap { f ->
            re.findAll(f.readText()).map { m ->
                m.groupValues[1].replace("\\$", "$").replace("\\\"", "\"").replace("\\n", "\n").replace("\\\\", "\\")
            }
        }.toSet()
    }

    @Test fun `tous les textes du code sont traduits dans les 8 langues`() {
        val keys = codeKeys()
        assertTrue("trop peu de textes trouvés : ${keys.size}", keys.size > 900)
        for (l in langs) {
            val missing = keys - I18n.table(l).keys
            assertTrue("$l : ${missing.size} textes non traduits, ex. ${missing.take(5)}", missing.isEmpty())
        }
    }

    @Test fun `memes cles dans toutes les langues, aucune vide`() {
        val en = I18n.table("en").keys
        for (l in langs) {
            assertEquals("$l n'a pas les mêmes textes que en", en, I18n.table(l).keys)
            assertTrue(I18n.table(l).values.none { it.isBlank() })
        }
    }

    @Test fun `memes modeles qu'en francais`() {
        val ph = Regex("%(\\d+)\\\$s")
        val suffix = Regex("(?<=[a-zà-ÿ])%(\\d+)\\\$s")
        for (l in langs) for ((src, t) in I18n.table(l)) {
            val sp = ph.findAll(src).map { it.groupValues[1] }.toSet()
            val tp = ph.findAll(t).map { it.groupValues[1] }.toSet()
            val optional = suffix.findAll(src).map { it.groupValues[1] }.toSet()
            assertTrue("$l « $t » : modèle inconnu", (tp - sp).isEmpty())
            assertTrue("$l « $t » : modèle perdu", (sp - optional - tp).isEmpty())
            assertEquals("$l « $t » : %%", Regex("%%").findAll(src).count(), Regex("%%").findAll(t).count())
        }
    }

    @Test fun `formats de date valides dans chaque langue`() {
        for (l in langs) {
            I18n.set(l)
            for (p in listOf("d MMM", "d MMM yyyy")) {
                val out = SimpleDateFormat(tr(p), I18n.locale).format(Date(1_765_000_000_000))
                assertTrue("$l $p → $out", out.isNotBlank() && out.any(Char::isDigit))
            }
        }
    }

    @Test fun `traduction, modeles dans un autre ordre, retours`() {
        I18n.set("en")
        assertEquals("Cancel", tr("Annuler"))
        assertEquals("2 of 5", tr("%1\$s sur %2\$s", 2, 5))
        assertEquals("Texte absent de toutes les tables", tr("Texte absent de toutes les tables"))
        I18n.set("tr")
        assertEquals("%45 kullanılıyor", tr("%1\$s %% utilisé", 45))
        assertEquals("“a.txt” kendi içine kopyalanamaz", tr("Impossible de copier « %1\$s » dans lui-même", "a.txt"))
        I18n.set("fr")
        assertEquals("45 % utilisé", tr("%1\$s %% utilisé", 45))
    }

    @Test fun `codes de langue et sens d'ecriture`() {
        assertEquals("pt", I18n.resolve("pt-BR"))
        assertEquals("es", I18n.resolve("es_ES"))
        assertEquals("en", I18n.resolve("de"))
        assertEquals("fr", I18n.resolve(""))
        I18n.set("ar"); assertTrue(I18n.rtl)
        I18n.set("pt"); assertFalse(I18n.rtl); assertEquals("BR", I18n.locale.country)
    }

    @Test fun `adresses et chemins gardes de gauche a droite en arabe`() {
        val address = "192.168.1.42:8080/?k=7Q4M2X"
        I18n.set("fr"); assertEquals(address, ltr(address))
        I18n.set("ar"); assertEquals("\u2066$address\u2069", ltr(address))
        // L'ordre affiché, calculé par l'algorithme bidirectionnel d'Unicode dans un texte arabe.
        fun shown(s: String): String {
            val bidi = java.text.Bidi(s, java.text.Bidi.DIRECTION_RIGHT_TO_LEFT)
            val runs = Array(bidi.runCount) { i -> s.substring(bidi.getRunStart(i), bidi.getRunLimit(i)) }
            java.text.Bidi.reorderVisually(ByteArray(runs.size) { bidi.getRunLevel(it).toByte() }, 0, runs, 0, runs.size)
            return runs.joinToString("").filter { it != '\u2066' && it != '\u2069' }
        }
        assertTrue("sans protection, l'adresse est dans le désordre", shown(address) != address)
        assertEquals(address, shown(ltr(address)))
        assertEquals("/storage/emulated/0", shown(ltr("/storage/emulated/0")))
    }

    @Test fun `pluriels selon la langue`() {
        I18n.set("fr")
        assertEquals("un", trn(0, "un", "plusieurs"))
        assertEquals("un", trn(1, "un", "plusieurs"))
        assertEquals("plusieurs", trn(2, "un", "plusieurs"))
        I18n.set("en")
        assertEquals("plusieurs", trn(0, "un", "plusieurs"))
        assertEquals("un", trn(1, "un", "plusieurs"))
        I18n.set("ru")
        assertEquals("un", trn(21, "un", "plusieurs"))
        assertEquals("plusieurs", trn(11, "un", "plusieurs"))
    }

    @Test fun `Google Play livre toutes les langues, pas seulement celle du telephone`() {
        // La langue se choisit dans Filezz : avec un bundle découpé par langue, les textes système (canaux de
        // notification, « Envoyer avec Filezz ») manqueraient dans une langue que le téléphone n'utilise pas.
        assertTrue(File("build.gradle.kts").readText().contains("language.enableSplit = false"))
    }
}
