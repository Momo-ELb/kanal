package be.elbejjati.filezz.app.ui.link

import be.elbejjati.filezz.app.util.tr

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.elbejjati.filezz.app.server.LinkClient
import be.elbejjati.filezz.app.server.LinkHub
import be.elbejjati.filezz.app.server.LinkIdentity
import be.elbejjati.filezz.app.server.ServerState
import be.elbejjati.filezz.app.server.TransferService
import be.elbejjati.filezz.app.ui.components.KCard
import be.elbejjati.filezz.app.ui.components.KDivider
import be.elbejjati.filezz.app.ui.components.PrimaryButton
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.ui.tools.ToolHeader
import be.elbejjati.filezz.app.util.Fmt
import kotlinx.coroutines.delay

/**
 * « Appairer un appareil » : affiche le code à 6 chiffres que l'autre Filezz (téléphone, tablette) doit taper.
 * Démarre le serveur au besoin ; l'appairage se ferme en quittant l'écran.
 */
@Composable
fun PairScreen(onBack: () -> Unit) {
    val k = K.c
    val context = LocalContext.current
    val server by ServerState.ui.collectAsStateWithLifecycle()
    val session by LinkHub.pairing.session.collectAsStateWithLifecycle()
    val clients by LinkHub.registry.clients.collectAsStateWithLifecycle()
    var justPaired by remember { mutableStateOf<LinkClient?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val me = remember { LinkHub.identity() }
    BackHandler(onBack = onBack)

    DisposableEffect(Unit) {
        if (!ServerState.ui.value.running && !ServerState.ui.value.starting) TransferService.start(context)
        LinkHub.pairing.start()
        onDispose { LinkHub.pairing.stop() }
    }
    LaunchedEffect(Unit) {
        LinkHub.paired.collect { c ->
            justPaired = c
            be.elbejjati.filezz.app.util.Intents.toast(context, tr("« %1\$s » appairé", c.name))
        }
    }
    // Compte à rebours ; un code expiré est remplacé tout seul.
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            LinkHub.pairing.current()
            delay(1000)
        }
    }

    Column(Modifier.fillMaxSize().background(k.bg).statusBarsPadding().navigationBarsPadding()) {
        ToolHeader(tr("Appairer un appareil"), "${me.name} · ${LinkIdentity.label(me.kind)}", onBack)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth >= 720.dp
            val codePart: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    val s = session
                    val paired = justPaired
                    when {
                        !server.running -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (server.error == null) CircularProgressIndicator(color = k.accent, strokeWidth = 3.dp, modifier = Modifier.size(24.dp))
                            Text(server.error ?: tr("Démarrage du serveur…"), style = KType.body, color = if (server.error != null) k.dangerInk else k.ink2)
                        }
                        s == null && paired != null -> {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Box(Modifier.size(48.dp).clip(CircleShape).background(k.okSoft), contentAlignment = Alignment.Center) {
                                    Icon(KIcons.Check, null, tint = k.okInk, modifier = Modifier.size(26.dp))
                                }
                                Text(tr("« %1\$s » est appairé", paired.name), style = KType.title, color = k.ink)
                            }
                            Text(
                                tr("Sur %1\$s, l’appareil est dans Connexions : envoie des fichiers, parcours-le ou pilote Filezz à distance.", paired.name),
                                style = KType.text, color = k.ink2,
                            )
                            Row(
                                Modifier.height(48.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, k.border, RoundedCornerShape(16.dp))
                                    .clickable(role = Role.Button) { justPaired = null; LinkHub.pairing.start() }.padding(horizontal = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) { Text(tr("Appairer un autre appareil"), style = KType.labelStrong, color = k.accentInk) }
                        }
                        s != null -> {
                            Row(
                                Modifier.clearAndSetSemantics { contentDescription = tr("Code d’appairage %1\$s", s.code.toList().joinToString(" ")) },
                                horizontalArrangement = Arrangement.spacedBy(if (wide) 10.dp else 6.dp),
                            ) {
                                s.code.forEach { d ->
                                    Box(
                                        Modifier.size(width = if (wide) 60.dp else 46.dp, height = if (wide) 78.dp else 60.dp)
                                            .clip(RoundedCornerShape(16.dp)).background(k.surface).border(1.dp, k.border, RoundedCornerShape(16.dp)),
                                        contentAlignment = Alignment.Center,
                                    ) { Text(d.toString(), style = KType.mono.copy(fontSize = if (wide) 40.sp else 30.sp), color = k.ink) }
                                }
                            }
                            val left = ((s.expiresAt - now) / 1000).coerceAtLeast(0)
                            Step(1, tr("Ouvre Filezz sur l’autre appareil, connecté au même Wi-Fi"))
                            Step(2, tr("Connexions › Appareils Filezz à proximité › %1\$s › Appairer", me.name))
                            Step(3, tr("Tape ce code : il change dans %1\$s min %2\$s", left / 60, "%02d".format(left % 60)))
                            if (s.triesLeft < 5) Text(tr("Code faux tapé : encore %1\$s essai%2\$s.", s.triesLeft, if (s.triesLeft > 1) "s" else ""), style = KType.small, color = k.dangerInk)
                        }
                    }
                }
            }
            val pairedPart: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(tr("Appareils appairés"), style = KType.section, color = k.ink)
                    if (clients.isEmpty()) {
                        Text(tr("Aucun pour l’instant."), style = KType.small, color = k.ink3)
                    } else {
                        KCard(Modifier.fillMaxWidth()) {
                            clients.forEachIndexed { i, c ->
                                if (i > 0) KDivider(Modifier.padding(horizontal = 16.dp))
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(if (c.kind == LinkIdentity.TV) KIcons.Tv else KIcons.Phone, null, tint = k.accent, modifier = Modifier.size(22.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(c.name, style = KType.labelStrong, color = k.ink)
                                        Text(tr("Appairé %1\$s", Fmt.ago(c.pairedAt, now)), style = KType.meta, color = k.ink3)
                                    }
                                    Row(
                                        Modifier.height(36.dp).clip(RoundedCornerShape(12.dp)).background(k.dangerSoft)
                                            .clickable(role = Role.Button, onClickLabel = tr("Retirer %1\$s", c.name)) {
                                                LinkHub.registry.remove(c.id)
                                                Toast.makeText(context, tr("« %1\$s » n’a plus accès", c.name), Toast.LENGTH_SHORT).show()
                                            }.padding(horizontal = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) { Text(tr("Retirer"), style = KType.labelStrong, color = k.dangerInk) }
                                }
                            }
                        }
                    }
                    Text(
                        tr("Un appareil appairé peut envoyer des fichiers, parcourir le dossier partagé et piloter Filezz. Retire-le pour lui couper l’accès."),
                        style = KType.small, color = k.ink3,
                    )
                    PrimaryButton(tr("Terminé"), onBack, modifier = Modifier.padding(top = 8.dp))
                }
            }
            if (wide) {
                Row(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                    Column(Modifier.weight(1.2f).verticalScroll(rememberScrollState())) { codePart() }
                    Column(Modifier.width(320.dp).verticalScroll(rememberScrollState())) { pairedPart() }
                }
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
                    codePart()
                    Spacer(Modifier.height(28.dp))
                    pairedPart()
                }
            }
        }
    }
}

@Composable
private fun Step(n: Int, text: String) {
    val k = K.c
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(k.accentSoft), contentAlignment = Alignment.Center) {
            Text(n.toString(), style = KType.smallStrong, color = k.accentInk)
        }
        Text(text, style = KType.text, color = k.ink2, modifier = Modifier.padding(top = 3.dp))
    }
}
