package be.elbejjati.filezz.app.ui.quickshare

import be.elbejjati.filezz.app.util.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.elbejjati.filezz.app.quickshare.QsProtocol
import be.elbejjati.filezz.app.quickshare.QuickShareHub
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.util.Fmt

/**
 * Quick Share : « « Pixel de Sara » veut t'envoyer 3 photos » avec le code à comparer, Accepter / Refuser,
 * puis la progression de la réception. « Accepter » a le focus (OK de la télécommande).
 */
@Composable
fun QuickShareDialog() {
    val request by QuickShareHub.request.collectAsStateWithLifecycle()
    val progress by QuickShareHub.progress.collectAsStateWithLifecycle()
    var hidden by remember { mutableStateOf<String?>(null) }
    val k = K.c

    val r = request
    if (r != null) {
        Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(r.id) { runCatching { focus.requestFocus() } }
            Column(
                Modifier.widthIn(max = 460.dp).clip(RoundedCornerShape(28.dp)).background(k.surface).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(k.accentSoft), contentAlignment = Alignment.Center) {
                        Icon(if (r.senderType == QsProtocol.TYPE_LAPTOP) KIcons.Laptop else KIcons.Phone, null, tint = k.accent, modifier = Modifier.size(24.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Quick Share", style = KType.smallStrong, color = k.accentInk)
                        Text(QuickShareHub.title(r), style = KType.title, color = k.ink)
                    }
                }
                if (r.files.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        r.files.take(4).forEach { f ->
                            Row {
                                Text(f.name, style = KType.label, color = k.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(Fmt.size(f.size), style = KType.small, color = k.ink3)
                            }
                        }
                        if (r.files.size > 4) Text(tr("et %1\$s autre%2\$s", r.files.size - 4, if (r.files.size > 5) "s" else ""), style = KType.small, color = k.ink3)
                        Text(tr("%1\$s au total · dans Download/Quick Share", Fmt.size(r.totalSize)), style = KType.small, color = k.ink3)
                    }
                } else if (r.text != null) {
                    Text(r.text, style = KType.text, color = k.ink2, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(k.surface2).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(tr("Code"), style = KType.small, color = k.ink2)
                    Text(r.pin, style = KType.mono.copy(fontSize = 22.sp, letterSpacing = 4.sp), color = k.ink)
                    Text(tr("le même que sur %1\$s", r.sender), style = KType.small, color = k.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, k.border, RoundedCornerShape(16.dp))
                            .clickable(role = Role.Button) { QuickShareHub.answer(r.id, false) },
                        contentAlignment = Alignment.Center,
                    ) { Text(tr("Refuser"), style = KType.bodyStrong, color = k.ink) }
                    Box(
                        Modifier.weight(1.3f).height(52.dp).clip(RoundedCornerShape(16.dp)).background(k.accent)
                            .focusRequester(focus).clickable(role = Role.Button) { QuickShareHub.answer(r.id, true) },
                        contentAlignment = Alignment.Center,
                    ) { Text(tr("Accepter"), style = KType.bodyStrong, color = k.onAccent) }
                }
            }
        }
        return
    }

    val p = progress
    if (p != null && hidden != p.id) {
        Dialog(onDismissRequest = { hidden = p.id }) {
            Column(
                Modifier.widthIn(max = 460.dp).clip(RoundedCornerShape(28.dp)).background(k.surface).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(tr("Réception de %1\$s", p.sender), style = KType.title, color = k.ink)
                Text(p.current, style = KType.label, color = k.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                LinearProgressIndicator(
                    progress = { if (p.total > 0) (p.done.toFloat() / p.total).coerceIn(0f, 1f) else 0f },
                    color = k.accent, trackColor = k.surface2,
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                )
                Text(tr("%1\$s sur %2\$s", Fmt.size(p.done), Fmt.size(p.total)), style = KType.small, color = k.ink3)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, k.border, RoundedCornerShape(16.dp))
                            .clickable(role = Role.Button) { QuickShareHub.cancel(p.id) },
                        contentAlignment = Alignment.Center,
                    ) { Text(tr("Annuler"), style = KType.bodyStrong, color = k.dangerInk) }
                    Box(
                        Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(16.dp)).background(k.accentSoft)
                            .clickable(role = Role.Button) { hidden = p.id },
                        contentAlignment = Alignment.Center,
                    ) { Text(tr("Masquer"), style = KType.bodyStrong, color = k.accentInk) }
                }
            }
        }
    }
}
