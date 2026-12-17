package be.elbejjati.filezz.app

import be.elbejjati.filezz.app.data.SupportTips
import be.elbejjati.filezz.app.data.SupportTips.Status
import be.elbejjati.filezz.app.data.SupportTips.Tip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** « Soutenir Filezz » : ordre des dons et état de l'écran selon les réponses de Google Play. */
class SupportTest {

    private val small = Tip("tip_small", "0,99 €")
    private val medium = Tip("tip_medium", "2,99 €")
    private val large = Tip("tip_large", "4,99 €")

    @Test fun `les identifiants sont ceux de la Play Console`() {
        assertEquals(listOf("tip_small", "tip_medium", "tip_large"), SupportTips.IDS)
    }

    @Test fun `dons remis dans l'ordre, inconnus et doublons ecartes`() {
        val got = SupportTips.ordered(listOf(large, Tip("pro_unlock", "9,99 €"), small, medium, Tip("tip_small", "1 €"))) { it.id }
        assertEquals(listOf(small, medium, large), got)
    }

    @Test fun `ecran pret quand Google Play renvoie des dons`() {
        val s = SupportTips.loaded(SupportTips.State(), ok = true, tips = listOf(medium, small))
        assertEquals(Status.READY, s.status)
        assertEquals(listOf("tip_small", "tip_medium"), s.tips.map { it.id })
        assertEquals("0,99 €", s.tips.first().price)
    }

    @Test fun `indisponible hors Google Play, sans produit ou en erreur`() {
        assertEquals(Status.LOADING, SupportTips.State().status)
        assertEquals(Status.UNAVAILABLE, SupportTips.setupFailed(SupportTips.State()).status)
        assertEquals(Status.UNAVAILABLE, SupportTips.loaded(SupportTips.State(), ok = true, tips = emptyList()).status)
        val err = SupportTips.loaded(SupportTips.State(), ok = false, tips = listOf(small))
        assertEquals(Status.UNAVAILABLE, err.status)
        assertTrue(err.tips.isEmpty())
    }

    @Test fun `achat annule sans message, erreur signalee puis effacee au nouvel essai`() {
        val ready = SupportTips.loaded(SupportTips.State(), ok = true, tips = listOf(small))
        assertFalse(SupportTips.purchaseResult(ready, ok = false, cancelled = true).failed)
        val failed = SupportTips.purchaseResult(ready, ok = false, cancelled = false)
        assertTrue(failed.failed)
        assertFalse(SupportTips.purchaseStarted(failed, launched = true).failed)
        assertTrue(SupportTips.purchaseStarted(ready, launched = false).failed)
    }

    @Test fun `paiement en attente puis confirme puis merci`() {
        val ready = SupportTips.loaded(SupportTips.State(), ok = true, tips = listOf(small, large))
        val pending = SupportTips.purchasePending(ready)
        assertTrue(pending.pending)
        assertFalse(pending.thanked)
        val done = SupportTips.consumed(pending)
        assertTrue(done.thanked)
        assertFalse(done.pending)
        assertEquals(Status.READY, done.status)
        assertEquals(2, done.tips.size)
    }
}
