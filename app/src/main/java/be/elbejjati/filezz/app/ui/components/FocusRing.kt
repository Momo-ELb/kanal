package be.elbejjati.filezz.app.ui.components

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.material3.ripple
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Indication de Filezz : l'ondulation habituelle, plus un anneau d'accent quand l'élément a le focus
 * (télécommande de TV, clavier, D-pad). Au doigt, rien ne change : le focus ne s'affiche pas en mode tactile.
 */
class FocusRingIndication(private val color: Color) : IndicationNodeFactory {
    private val ripple = ripple()

    override fun create(interactionSource: InteractionSource): DelegatableNode =
        FocusRingNode(interactionSource, color, ripple.create(interactionSource))

    override fun equals(other: Any?): Boolean = other is FocusRingIndication && other.color == color
    override fun hashCode(): Int = color.hashCode()
}

private class FocusRingNode(
    private val source: InteractionSource,
    private val color: Color,
    rippleNode: DelegatableNode,
) : DelegatingNode(), DrawModifierNode {
    private var focused = false

    init {
        delegate(rippleNode)
    }

    override fun onAttach() {
        coroutineScope.launch {
            val focuses = mutableListOf<FocusInteraction.Focus>()
            source.interactions.collect { i ->
                when (i) {
                    is FocusInteraction.Focus -> focuses += i
                    is FocusInteraction.Unfocus -> focuses -= i.focus
                }
                val now = focuses.isNotEmpty()
                if (now != focused) {
                    focused = now
                    invalidateDraw()
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (focused) {
            val w = 3.dp.toPx()
            drawRect(color.copy(alpha = 0.10f))
            drawRoundRect(
                color = color,
                topLeft = Offset(w / 2, w / 2),
                size = Size(size.width - w, size.height - w),
                cornerRadius = CornerRadius(14.dp.toPx()),
                style = Stroke(w),
            )
        }
    }
}
