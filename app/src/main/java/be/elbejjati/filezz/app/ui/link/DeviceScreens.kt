@file:OptIn(ExperimentalMaterial3Api::class)

package be.elbejjati.filezz.app.ui.link

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.res.stringResource
import be.elbejjati.filezz.app.util.tr
import be.elbejjati.filezz.app.util.trn

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import be.elbejjati.filezz.app.data.FilezzLinkFs
import be.elbejjati.filezz.app.data.LinkApi
import be.elbejjati.filezz.app.data.LinkSender
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.data.RemoteConn
import be.elbejjati.filezz.app.data.Remotes
import be.elbejjati.filezz.app.server.LinkIdentity
import be.elbejjati.filezz.app.ui.components.KCard
import be.elbejjati.filezz.app.ui.components.KIconButton
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.ui.tools.ToolHeader
import be.elbejjati.filezz.app.util.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

internal fun kindIcon(kind: String): ImageVector = if (kind == LinkIdentity.TV) KIcons.Tv else KIcons.Phone

/** Joignable ? Vérifié toutes les 10 s pendant que l'écran est ouvert. null : en cours. */
@Composable
internal fun rememberOnline(conn: RemoteConn?): Boolean? {
    val online by produceState<Boolean?>(null, conn?.id) {
        val c = conn ?: return@produceState
        while (true) {
            value = withContext(Dispatchers.IO) { runCatching { LinkApi.info(c.host, c.port) }.isSuccess }
            delay(10_000)
        }
    }
    return online
}

/** Envoi en cours, partagé par l'écran de l'appareil, la feuille « Envoyer vers… » et le partage depuis une autre app. */
class SendState {
    var progress by mutableStateOf<LinkSender.Progress?>(null)
    var result by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)
    var job: Job? = null
    val busy get() = progress != null && job?.isActive == true
}

@Composable
internal fun SendProgress(s: SendState, onCancel: () -> Unit) {
    val k = K.c
    val p = s.progress ?: return
    if (!s.busy) return
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(
                tr("Envoi de %1\$s · %2\$s sur %3\$s", p.name, p.index, p.count), style = KType.small, color = k.ink2,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text("${Fmt.size(p.done)} / ${Fmt.size(p.total)}", style = KType.small, color = k.ink3)
        }
        LinearProgressIndicator(
            progress = { (p.done.toFloat() / p.total).coerceIn(0f, 1f) },
            color = k.accent, trackColor = k.surface2, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
        )
        Text(tr("Annuler"), style = KType.labelStrong, color = k.dangerInk, modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onCancel).padding(8.dp))
    }
}

// ---------------------------------------------------------------------------------------------
// Appareil appairé : envoyer, parcourir, télécommande
// ---------------------------------------------------------------------------------------------

@Composable
fun LinkDeviceScreen(connId: String, onBack: () -> Unit, onBrowse: (String) -> Unit, onRemote: (String) -> Unit) {
    val k = K.c
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val conn = remember(connId) { prefs.remotes.firstOrNull { it.id == connId } }
    val scope = rememberCoroutineScope()
    val send = remember { SendState() }
    var menu by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)
    if (conn == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val online = rememberOnline(conn)

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        send.error = null
        send.result = null
        send.job = scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching { LinkSender.sendUris(context, conn, uris) { p -> send.progress = p } }
            }
            send.progress = null
            r.onSuccess { n -> send.result = tr("%1\$s à « %2\$s »", trn(n, tr("1 fichier envoyé"), tr("%1\$s fichiers envoyés", n)), conn.label) }
                .onFailure { e -> if (e !is kotlinx.coroutines.CancellationException) send.error = Remotes.describe(e) }
        }
    }

    Column(Modifier.fillMaxSize().background(k.bg).statusBarsPadding().navigationBarsPadding()) {
        ToolHeader(conn.label, tr("Appareil Filezz · %1\$s", LinkIdentity.label(conn.kind)), onBack) {
            Box {
                KIconButton(KIcons.More, tr("Options de l’appareil"), { menu = true })
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = k.surface) {
                    DropdownMenuItem(
                        text = { Text(tr("Retirer cet appareil"), style = KType.label, color = k.dangerInk) },
                        leadingIcon = { Icon(KIcons.Trash, null, tint = k.dangerInk, modifier = Modifier.size(20.dp)) },
                        onClick = {
                            menu = false
                            prefs.deleteRemote(conn.id)
                            Remotes.forget(conn.id)
                            Toast.makeText(context, tr("« %1\$s » retiré", conn.label), Toast.LENGTH_SHORT).show()
                            onBack()
                        },
                    )
                }
            }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
                .widthIn(max = 720.dp),
        ) {
            KCard(Modifier.padding(top = 8.dp).fillMaxWidth(), padding = 16.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(k.accentSoft), contentAlignment = Alignment.Center) {
                        Icon(kindIcon(conn.kind), null, tint = k.accent, modifier = Modifier.size(28.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(conn.label, style = KType.title, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(if (online == true) k.ok else if (online == false) k.danger else k.ink3))
                            Text(
                                when (online) {
                                    true -> tr("En ligne · appairé · %1\$s", conn.host)
                                    false -> tr("Hors ligne · démarre le serveur sur l’appareil")
                                    null -> tr("Connexion…")
                                },
                                style = KType.small, color = if (online == true) k.okInk else if (online == false) k.dangerInk else k.ink3,
                            )
                        }
                    }
                }
            }
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BigAction(KIcons.Send, tr("Envoyer des fichiers"), tr("Photos, vidéos, APK… dans Download/Filezz"), k.accentSoft, k.accent) {
                    if (!send.busy) picker.launch(arrayOf("*/*"))
                }
                val (folderBg, folderFg) = k.cats.getValue(be.elbejjati.filezz.app.data.Kind.VIDEO)
                BigAction(KIcons.Folder, tr("Parcourir %1\$s", if (conn.kind == LinkIdentity.TV) tr("la TV") else tr("l’appareil")), tr("Son dossier partagé, comme une connexion"), folderBg, folderFg) {
                    onBrowse(conn.id)
                }
                val (remBg, remFg) = k.cats.getValue(be.elbejjati.filezz.app.data.Kind.AUDIO)
                BigAction(KIcons.Remote, tr("Télécommande"), tr("Piloter Filezz sur %1\$s", if (conn.kind == LinkIdentity.TV) tr("la TV") else tr("l’appareil")), remBg, remFg) {
                    onRemote(conn.id)
                }
            }
            SendProgress(send) { send.job?.cancel(); send.progress = null }
            send.result?.let { Text(it, style = KType.labelStrong, color = k.okInk, modifier = Modifier.padding(top = 12.dp)) }
            send.error?.let { Text(tr("Envoi impossible : %1\$s", it), style = KType.label, color = k.dangerInk, modifier = Modifier.padding(top = 12.dp)) }
            Text(
                tr("Pour envoyer depuis une autre app (galerie, WhatsApp…), utilise « Partager » puis « %1\$s ».", stringResource(be.elbejjati.filezz.app.R.string.share_to_filezz)),
                style = KType.small, color = k.ink3, modifier = Modifier.padding(top = 16.dp, bottom = 24.dp),
            )
        }
    }
}

@Composable
private fun BigAction(icon: ImageVector, title: String, sub: String, bg: androidx.compose.ui.graphics.Color, fg: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    val k = K.c
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clip(RoundedCornerShape(20.dp)).background(k.surface)
            .border(1.dp, k.border, RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(bg), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = KType.bodyStrong, color = k.ink)
            Text(sub, style = KType.small, color = k.ink3)
        }
        Icon(KIcons.Chevron, null, tint = k.ink3, modifier = Modifier.size(18.dp))
    }
}

// ---------------------------------------------------------------------------------------------
// Télécommande
// ---------------------------------------------------------------------------------------------

@Composable
fun RemoteScreen(connId: String, onBack: () -> Unit) {
    val k = K.c
    val context = LocalContext.current
    val conn = remember(connId) { Prefs(context).remotes.firstOrNull { it.id == connId } }
    BackHandler(onBack = onBack)
    if (conn == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    var error by remember { mutableStateOf<String?>(null) }
    var sent by remember { mutableIntStateOf(0) }
    // Les touches partent dans l'ordre, une à la fois.
    val keys = remember { Channel<String>(64) }
    LaunchedEffect(conn.id) {
        val fs = FilezzLinkFs(conn)
        for (key in keys) {
            val r = withContext(Dispatchers.IO) { runCatching { fs.key(key) } }
            error = r.exceptionOrNull()?.let { Remotes.describe(it) }
            if (r.isSuccess) sent++
        }
    }
    fun press(key: String) { keys.trySend(key) }

    Column(Modifier.fillMaxSize().background(k.bg).statusBarsPadding().navigationBarsPadding()) {
        ToolHeader(tr("Télécommande"), "${conn.label} · ${if (error == null) tr("Filezz sur l’appareil") else tr("hors ligne")}", onBack)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val density = LocalDensity.current
            val step = with(density) { 56.dp.toPx() }
            Box(
                Modifier.size(272.dp).clip(CircleShape).background(k.surface).border(1.dp, k.border, CircleShape)
                    .pointerInput(Unit) {
                        // Glisser sur le cercle : une touche tous les 56 dp, dans la direction du geste.
                        var dx = 0f
                        var dy = 0f
                        detectDragGestures(onDragStart = { dx = 0f; dy = 0f }) { change, amount ->
                            change.consume()
                            dx += amount.x; dy += amount.y
                            if (abs(dx) >= step || abs(dy) >= step) {
                                press(if (abs(dx) > abs(dy)) (if (dx > 0) "right" else "left") else (if (dy > 0) "down" else "up"))
                                dx = 0f; dy = 0f
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                PadKey(KIcons.ArrowUp, tr("Haut"), Modifier.align(Alignment.TopCenter).offset(y = 10.dp)) { press("up") }
                PadKey(KIcons.ArrowDown, tr("Bas"), Modifier.align(Alignment.BottomCenter).offset(y = (-10).dp)) { press("down") }
                PadKey(KIcons.ArrowLeft, tr("Gauche"), Modifier.align(Alignment.CenterStart).offset(x = 10.dp)) { press("left") }
                PadKey(KIcons.ArrowRight, tr("Droite"), Modifier.align(Alignment.CenterEnd).offset(x = (-10).dp)) { press("right") }
                Box(
                    Modifier.size(112.dp).clip(CircleShape).background(k.accent).clickable(role = Role.Button, onClickLabel = "OK") { press("ok") },
                    contentAlignment = Alignment.Center,
                ) { Text("OK", style = KType.display.copy(fontSize = 26.sp), color = k.onAccent) }
            }
            Row(Modifier.padding(top = 28.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                RoundKey(KIcons.Back, tr("Retour")) { press("back") }
                RoundKey(KIcons.Home, tr("Accueil de Filezz")) { press("home") }
            }
            Row(Modifier.padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(KIcons.Folder, tr("Fichiers")) { press("files") }
                Chip(KIcons.Wifi, tr("Transfert")) { press("transfer") }
            }
            error?.let { Text(it, style = KType.small, color = k.dangerInk, modifier = Modifier.padding(top = 16.dp)) }
            Text(
                tr("Glisse sur le cercle pour aller plus vite. La télécommande pilote Filezz sur l’appareil, pas ses autres apps."),
                style = KType.small, color = k.ink3, modifier = Modifier.padding(top = 20.dp).widthIn(max = 320.dp),
            )
        }
    }
}

@Composable
private fun PadKey(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val k = K.c
    Box(modifier.size(64.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = k.ink2, modifier = Modifier.size(30.dp))
    }
}

@Composable
private fun RoundKey(icon: ImageVector, label: String, onClick: () -> Unit) {
    val k = K.c
    Box(
        Modifier.size(72.dp).clip(RoundedCornerShape(24.dp)).background(k.surface).border(1.dp, k.border, RoundedCornerShape(24.dp))
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = k.ink, modifier = Modifier.size(26.dp)) }
}

@Composable
private fun Chip(icon: ImageVector, label: String, onClick: () -> Unit) {
    val k = K.c
    Row(
        Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(k.surface2).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, tint = k.ink2, modifier = Modifier.size(18.dp))
        Text(label, style = KType.labelStrong, color = k.ink)
    }
}

// ---------------------------------------------------------------------------------------------
// « Envoyer vers… » : choisir un appareil appairé
// ---------------------------------------------------------------------------------------------

/** Feuille « Envoyer [what] vers… » ; [onPick] reçoit l'appareil choisi. */
@Composable
fun SendToDeviceSheet(what: String, onDismiss: () -> Unit, onPick: (RemoteConn) -> Unit) {
    val k = K.c
    val context = LocalContext.current
    val devices = remember { Prefs(context).linkedDevices() }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = k.surface) {
        DeviceChooser(what, devices, onPick)
    }
}

@Composable
internal fun DeviceChooser(what: String, devices: List<RemoteConn>, onPick: (RemoteConn) -> Unit) {
    val k = K.c
    Column(Modifier.navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
        Text(tr("Envoyer %1\$s vers…", what), style = KType.title, color = k.ink)
        Spacer(Modifier.height(14.dp))
        if (devices.isEmpty()) {
            Text(
                tr("Aucun appareil appairé. Sur l’autre appareil : Transfert › Appairer un appareil ; ici : Connexions › Appareils Filezz."),
                style = KType.text, color = k.ink2,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            devices.forEach { c ->
                val online = rememberOnline(c)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, k.border, RoundedCornerShape(18.dp))
                        .clickable(role = Role.Button, onClickLabel = tr("Envoyer à %1\$s", c.label)) { onPick(c) }.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(k.accentSoft), contentAlignment = Alignment.Center) {
                        Icon(kindIcon(c.kind), null, tint = k.accent, modifier = Modifier.size(20.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(c.label, style = KType.bodyStrong, color = k.ink)
                        Text(
                            when (online) { true -> tr("En ligne · Download/Filezz"); false -> tr("Hors ligne"); null -> tr("Connexion…") },
                            style = KType.small, color = if (online == false) k.dangerInk else k.ink3,
                        )
                    }
                }
            }
        }
    }
}
