package be.elbejjati.filezz.app.ui.support

import be.elbejjati.filezz.app.util.tr

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.elbejjati.filezz.app.data.Kind
import be.elbejjati.filezz.app.data.SupportBilling
import be.elbejjati.filezz.app.data.SupportTips
import be.elbejjati.filezz.app.ui.components.KCard
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.ui.tools.ToolHeader

/** Réglages › Soutenir Filezz : dons facultatifs par Google Play. Ils ne débloquent rien. */
@Composable
fun SupportScreen(onBack: () -> Unit) {
    val k = K.c
    val context = LocalContext.current
    val billing = remember { SupportBilling(context) }
    DisposableEffect(billing) {
        billing.connect()
        onDispose { billing.close() }
    }
    val state by billing.state.collectAsStateWithLifecycle()
    BackHandler(onBack = onBack)

    Box(Modifier.fillMaxSize().background(k.bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            ToolHeader(tr("Soutenir Filezz"), null, onBack)
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val (heroBg, heroInk) = k.cats.getValue(Kind.VIDEO)
                KCard(Modifier.fillMaxWidth(), radius = 24.dp, padding = 20.dp) {
                    Box(Modifier.size(52.dp).clip(CircleShape).background(heroBg), contentAlignment = Alignment.Center) {
                        Icon(KIcons.Heart, null, tint = heroInk, modifier = Modifier.size(26.dp))
                    }
                    Text(
                        tr("Filezz est gratuit, sans publicité ni traceur, et le restera. S’il t’est utile, tu peux soutenir son développement par un don. Il ne débloque rien : tout est déjà inclus."),
                        style = KType.text, color = k.ink, modifier = Modifier.padding(top = 14.dp),
                    )
                }

                when (state.status) {
                    SupportTips.Status.LOADING -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = k.accent, strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
                    }
                    SupportTips.Status.UNAVAILABLE -> Text(
                        tr("Les dons passent par Google Play : ils sont disponibles dans la version installée depuis le Play Store."),
                        style = KType.small, color = k.ink2, modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    SupportTips.Status.READY -> KCard(Modifier.fillMaxWidth(), radius = 20.dp) {
                        state.tips.forEachIndexed { i, tip ->
                            val (icon, label, tint) = when (tip.id) {
                                "tip_small" -> Triple(KIcons.Coffee, tr("Un café"), k.cats.getValue(Kind.ARCHIVE))
                                "tip_medium" -> Triple(KIcons.Bowl, tr("Un déjeuner"), k.okSoft to k.okInk)
                                else -> Triple(KIcons.Heart, tr("Un grand merci"), k.cats.getValue(Kind.VIDEO))
                            }
                            if (i > 0) Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(1.dp).background(k.border))
                            TipRow(icon, label, tip.price, tint) { context.activity()?.let { billing.buy(it, tip) } }
                        }
                    }
                }

                when {
                    state.thanked -> Message(tr("Merci beaucoup pour ton soutien !"), k.okSoft, k.okInk)
                    state.pending -> Message(tr("Paiement en attente : Google Play le confirmera."), k.surface2, k.ink2)
                    state.failed -> Message(tr("Le paiement n’a pas abouti. Réessaie plus tard."), k.dangerSoft, k.dangerInk)
                }

                Text(
                    tr("Le paiement est géré par Google Play. Filezz ne reçoit aucune donnée de paiement. Tu peux faire un don autant de fois que tu le souhaites."),
                    style = KType.meta, color = k.ink3, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun TipRow(icon: ImageVector, label: String, price: String, tint: Pair<Color, Color>, onClick: () -> Unit) {
    val k = K.c
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp)
            .clickable(role = Role.Button, onClickLabel = tr("Donner %1\$s", price), onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(tint.first), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint.second, modifier = Modifier.size(22.dp))
        }
        Text(label, style = KType.bodyStrong, color = k.ink, modifier = Modifier.weight(1f))
        Box(
            Modifier.widthIn(min = 84.dp).height(40.dp).clip(RoundedCornerShape(20.dp)).background(k.accent).padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(price, style = KType.labelStrong, color = k.onAccent, maxLines = 1)
        }
    }
}

@Composable
private fun Message(text: String, bg: Color, ink: Color) {
    Text(
        text, style = KType.bodyStrong, color = ink,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(bg).padding(horizontal = 16.dp, vertical = 14.dp),
    )
}

/** L'activité derrière le contexte (enveloppé par la langue choisie) : Google Play en a besoin. */
private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}
