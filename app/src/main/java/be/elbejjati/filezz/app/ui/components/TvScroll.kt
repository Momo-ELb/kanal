package be.elbejjati.filezz.app.ui.components

import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import be.elbejjati.filezz.app.util.Device
import kotlin.math.round

/**
 * Sur TV, Compose fait défiler pour garder l'élément qui a le focus à 30 % de la hauteur : une position qui tombe souvent
 * entre deux pixels. Avec un champ de texte (deux demandes à la fois : le champ et le curseur), le défilement la
 * poursuivait sans fin et l'écran se redessinait en continu. On arrondit donc la distance au pixel.
 */
@Composable
fun TvScroll(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val tv = remember(context) { Device.isTv(context) }
    if (!tv) {
        content()
        return
    }
    val platform = LocalBringIntoViewSpec.current
    CompositionLocalProvider(LocalBringIntoViewSpec provides remember(platform) { WholePixels(platform) }, content = content)
}

internal class WholePixels(private val platform: BringIntoViewSpec) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        round(platform.calculateScrollDistance(offset, size, containerSize))
}
