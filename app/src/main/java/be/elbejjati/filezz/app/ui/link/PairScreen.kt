package be.elbejjati.filezz.app.ui.link

import be.elbejjati.filezz.app.util.ltr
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
 * Démarre le serveur au besoin ; l'appairage se ferme en quittant l'écran. Le code s'affiche dès que la liaison
 * répond ([ServerUi.httpPort]), sans attendre le FTP ni le SFTP ; si elle ne démarre pas, la cause et « Réessayer ».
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

    var askedAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    fun open() {
        askedAt = System.currentTimeMillis()
        // Le code d'abord : le service voit qu'un appairage est ouvert et garde la liaison même sans page web.
        LinkHub.pairing.start()
        if (ServerState.ui.value.httpPort == null && !ServerState.ui.value.starting) TransferService.start(context)
    }
    DisposableEffect(Unit) {
        LinkHub.asks.reset()
        open()
        onDispose { LinkHub.pairing.stop() }
    }
    LaunchedEffect(Unit) {
        LinkHub.paired.collect { c ->
            justPaired = c
            LinkHub.pairing.stop()
            be.elbejjati.filezz.app.util.Intents.toast(context, tr("« %1\$s » appairé", c.name))
        }
    }
    // Compte à rebours ; un code expiré, ou fermé par l'arrêt du serveur, est remplacé tout seul.
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            if (LinkHub.pairing.current() == null && justPaired == null) LinkHub.pairing.start()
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
                        paired != null -> {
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
                                    .clickable(role = Role.Button) { justPaired = null; open() }.padding(horizontal = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) { Text(tr("Appairer un autre appareil"), style = KType.labelStrong, color = k.accentInk) }
                        }
                        // Le service met un instant à prendre la demande : pas d'erreur avant deux secondes.
                        server.httpPort == null && (server.starting || now - askedAt < 2_000) ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                CircularProgressIndicator(color = k.accent, strokeWidth = 3.dp, modifier = Modifier.size(24.dp))
                                Text(tr("Démarrage du serveur…"), style = KType.body, color = k.ink2)
                            }
                        server.httpPort == null -> {
                            Text(server.error ?: tr("Le serveur s’est arrêté."), style = KType.body, color = k.dangerInk)
                            PrimaryButton(tr("Réessayer"), ::open)
                        }
                        s != null -> {
                            CodeDigits(s.code, Modifier.width(if (wide) 410.dp else 306.dp), height = if (wide) 78.dp else 60.dp, fontSize = if (wide) 40.sp else 30.sp)
                            val left = ((s.expiresAt - now) / 1000).coerceAtLeast(0)
                            Step(1, tr("Ouvre Filezz sur l’autre appareil, connecté au même Wi-Fi"))
                            Step(2, tr("Connexions › Appareils Filezz à proximité › %1\$s › Appairer", me.name))
                            Step(3, tr("Tape ce code : il change dans %1\$s min %2\$s", left / 60, "%02d".format(left % 60)))
                            if (s.triesLeft < 5) Text(tr("Code faux tapé : encore %1\$s essai%2\$s.", s.triesLeft, if (s.triesLeft > 1) "s" else ""), style = KType.small, color = k.dangerInk)
                            server.ip?.let { ip ->
                                Text(
                                    tr("Il n’apparaît pas ? Ajoute cet appareil par son adresse : %1\$s", ltr("$ip:${server.httpPort}")),
                                    style = KType.small, color = k.ink3,
                                )
                            }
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

/** Les 6 chiffres du code, lus d'un bloc par le lecteur d'écran. */
@Composable
private fun CodeDigits(code: String, modifier: Modifier, height: Dp, fontSize: TextUnit) {
    val k = K.c
    // Un code se lit de gauche à droite, en arabe aussi.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier.clearAndSetSemantics { contentDescription = tr("Code d’appairage %1\$s", code.toList().joinToString(" ")) },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            code.forEach { d ->
                Box(
                    Modifier.weight(1f).height(height).clip(RoundedCornerShape(16.dp)).background(k.surface).border(1.dp, k.border, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center,
                ) { Text(d.toString(), style = KType.mono.copy(fontSize = fontSize), color = k.ink) }
            }
        }
    }
}

/**
 * « Appairer » touché sur un autre Filezz du Wi-Fi : le code à y taper, par-dessus l'écran en cours. Se ferme une fois
 * l'appareil appairé, avec Refuser ou Retour, ou au bout de deux minutes.
 */
@Composable
fun PairAskDialog() {
    val ask by LinkHub.asks.current.collectAsStateWithLifecycle()
    val session by LinkHub.pairing.session.collectAsStateWithLifecycle()
    val a = ask ?: return
    val s = session ?: return
    val k = K.c
    LaunchedEffect(a) {
        delay(ASK_VISIBLE_MS)
        LinkHub.asks.close(paired = false)
    }
    // Pas de focus d'office : un OK de la télécommande parti trop tôt fermerait le code.
    Dialog(onDismissRequest = { LinkHub.asks.close(paired = false) }, properties = DialogProperties(dismissOnClickOutside = false)) {
        Column(
            Modifier.widthIn(max = 460.dp).clip(RoundedCornerShape(28.dp)).background(k.bg).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(k.accentSoft), contentAlignment = Alignment.Center) {
                    Icon(if (a.kind == LinkIdentity.TV) KIcons.Tv else KIcons.Phone, null, tint = k.accent, modifier = Modifier.size(24.dp))
                }
                Text(tr("« %1\$s » veut s’appairer", a.name), style = KType.title, color = k.ink, modifier = Modifier.weight(1f))
            }
            CodeDigits(s.code, Modifier.fillMaxWidth(), height = 60.dp, fontSize = 28.sp)
            Text(tr("Tape ce code sur %1\$s.", a.name), style = KType.text, color = k.ink2)
            Box(
                Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, k.border, RoundedCornerShape(16.dp))
                    .clickable(role = Role.Button) { LinkHub.asks.close(paired = false) },
                contentAlignment = Alignment.Center,
            ) { Text(tr("Refuser"), style = KType.bodyStrong, color = k.ink) }
        }
    }
}

private const val ASK_VISIBLE_MS = 120_000L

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
