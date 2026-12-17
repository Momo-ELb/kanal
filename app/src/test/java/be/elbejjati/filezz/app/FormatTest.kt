package be.elbejjati.filezz.app

import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.util.Fmt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatTest {

    @Test fun `tailles en francais`() {
        assertEquals("0 o", Fmt.size(0))
        assertEquals("1023 o", Fmt.size(1023))
        assertEquals("1 Ko", Fmt.size(1024))
        assertEquals("2,4 Mo", Fmt.size(2_516_582))
        assertEquals("182 Mo", Fmt.size(182L * 1024 * 1024))
        assertEquals("1,5 Go", Fmt.size(1_610_612_736))
    }

    @Test fun `nombre d'elements`() {
        assertEquals("0 élément", Fmt.count(0))
        assertEquals("1 élément", Fmt.count(1))
        assertEquals("86 éléments", Fmt.count(86))
    }

    @Test fun `durees relatives`() {
        val now = 1_800_000_000_000L
        assertEquals("à l’instant", Fmt.ago(now - 10_000, now))
        assertEquals("il y a 3 min", Fmt.ago(now - 180_000, now))
        assertEquals("il y a 2 h", Fmt.ago(now - 2 * 3_600_000, now))
        assertEquals("depuis 5 min", Fmt.since(now - 300_000, now))
        assertEquals("aujourd’hui", Fmt.date(System.currentTimeMillis()))
        assertEquals("", Fmt.date(0))
    }

    @Test fun `mot de passe genere lisible et aleatoire`() {
        val p = Prefs.generatePassword()
        assertTrue(p, Regex("^[a-zA-Z2-9]{4}-[a-zA-Z2-9]{4}-[a-zA-Z2-9]{2}$").matches(p))
        assertTrue("pas de caractères ambigus", p.none { it in "0O1lI" })
        assertNotEquals(p, Prefs.generatePassword())
    }
}
