package be.elbejjati.filezz.app.ui.network

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import be.elbejjati.filezz.app.data.LanScanner
import be.elbejjati.filezz.app.data.ConnRef
import be.elbejjati.filezz.app.data.ConnType
import be.elbejjati.filezz.app.ui.components.KCard
import be.elbejjati.filezz.app.ui.components.KDivider
import be.elbejjati.filezz.app.ui.components.KIconButton
import be.elbejjati.filezz.app.ui.components.KSwitch
import be.elbejjati.filezz.app.ui.components.PrimaryButton
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.ui.tools.ToolHeader

/** Connexions : partages SMB, serveurs FTP / SFTP et WebDAV enregistrés, appareils trouvés sur le Wi-Fi, ajout. */
@Composable
fun NetworkScreen(
    onBack: () -> Unit,
    onOpenServer: (ConnRef) -> Unit,
    onOpenDevice: (String) -> Unit = {},
    vm: NetworkViewModel = viewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val k = K.c
    val context = LocalContext.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    LaunchedEffect(ui.message) {
        ui.message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show(); vm.consumeMessage() }
    }

    LaunchedEffect(ui.openDevice) {
        ui.openDevice?.let { vm.consumeOpenDevice(); onOpenDevice(it) }
    }
    val pairWith = ui.pairWith
    if (pairWith != null) {
        PairCodeForm(pairWith, ui.pairing, ui.pairError, onBack = vm::closePair, onPair = vm::pair)
        return
    }
    var addressDialog by remember { mutableStateOf(false) }
    if (addressDialog) {
        AddressDialog(ui.lookingUp, ui.lookupError, onDismiss = { addressDialog = false; vm.clearLookup() }, onLookup = vm::lookup)
        LaunchedEffect(ui.pairWith) { if (ui.pairWith != null) addressDialog = false }
    }

    val editing = ui.editing
    if (editing != null) {
        ConnForm(
            editing, ui.isNew, ui.testing, ui.test,
            onBack = vm::closeForm, onTest = vm::test, onSave = vm::save, onDelete = vm::delete, onEdited = vm::clearTest,
        )
        return
    }
    BackHandler(onBack = onBack)

    Column(Modifier.fillMaxSize().background(k.bg).statusBarsPadding()) {
        ToolHeader("Connexions", "SMB, FTP, SFTP et WebDAV (Nextcloud)", onBack) {
            KIconButton(KIcons.Refresh, "Actualiser", vm::refresh)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            KCard(Modifier.padding(top = 8.dp).fillMaxWidth(), padding = 16.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    val online = ui.ip != null
                    Box(
                        Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(if (online) k.okSoft else k.surface2),
                        contentAlignment = Alignment.Center,
                    ) { Icon(KIcons.Wifi, null, tint = if (online) k.okInk else k.ink3, modifier = Modifier.size(20.dp)) }
                    Column {
                        Text(
                            if (online) "Connecté au réseau local" else "Pas de réseau local",
                            style = KType.labelStrong, color = k.ink,
                        )
                        Text(
                            ui.ip?.let { "Adresse IP : $it" } ?: "Connecte-toi au Wi-Fi pour voir tes partages",
                            style = KType.meta, color = k.ink3,
                        )
                    }
                }
            }

            // Filezz Link : les autres Filezz du Wi-Fi (TV, téléphone, tablette).
            Row(Modifier.padding(top = 20.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Appareils Filezz à proximité", style = KType.section, color = k.ink, modifier = Modifier.weight(1f))
                Text("même Wi-Fi", style = KType.small, color = k.ink3)
            }
            val peers = vm.newPeers(ui)
            if (peers.isEmpty()) {
                Text(
                    "Démarre le serveur dans Filezz sur l’autre appareil (onglet Transfert) : il apparaît ici.",
                    style = KType.small, color = k.ink3,
                )
            } else {
                KCard(Modifier.fillMaxWidth()) {
                    peers.forEachIndexed { i, p ->
                        if (i > 0) KDivider(Modifier.padding(horizontal = 16.dp))
                        PeerRow(p) { vm.startPair(p) }
                    }
                }
            }
            Text(
                "Ajouter un appareil Filezz par son adresse",
                style = KType.labelStrong, color = k.accentInk,
                modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { addressDialog = true }
                    .padding(vertical = 10.dp, horizontal = 2.dp),
            )

            if (ui.conns.isNotEmpty()) {
                Text("Mes connexions", style = KType.section, color = k.ink, modifier = Modifier.padding(top = 16.dp, bottom = 12.dp))
                KCard(Modifier.fillMaxWidth()) {
                    ui.conns.forEachIndexed { i, c ->
                        if (i > 0) KDivider(Modifier.padding(horizontal = 16.dp))
                        val isDevice = c.type == ConnType.FILEZZ
                        ConnRow(
                            c, ui.status[c.id],
                            onOpen = { if (isDevice) onOpenDevice(c.id) else onOpenServer(c) },
                            onEdit = { if (isDevice) onOpenDevice(c.id) else vm.startEdit(c) },
                        )
                    }
                }
            }

            Row(Modifier.padding(top = 20.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Trouvés sur le Wi-Fi", style = KType.section, color = k.ink, modifier = Modifier.weight(1f))
                if (ui.scanning) {
                    CircularProgressIndicator(color = k.accent, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Recherche…", style = KType.small, color = k.ink3)
                }
            }
            val hosts = vm.newHosts(ui)
            if (hosts.isEmpty()) {
                Text(
                    when {
                        ui.ip == null -> "La recherche démarre dès que tu es sur un Wi-Fi."
                        ui.scanning -> "Filezz cherche les appareils qui partagent des dossiers…"
                        else -> "Aucun autre appareil ne partage de dossiers (SMB) sur ce réseau."
                    },
                    style = KType.small, color = k.ink3,
                )
            } else {
                KCard(Modifier.fillMaxWidth()) {
                    hosts.forEachIndexed { i, h ->
                        if (i > 0) KDivider(Modifier.padding(horizontal = 16.dp))
                        FoundRow(h) { vm.startAdd(h) }
                    }
                }
            }

            Row(
                Modifier.padding(top = 16.dp).fillMaxWidth().height(56.dp).clip(RoundedCornerShape(18.dp))
                    .border(1.dp, k.border, RoundedCornerShape(18.dp)).background(k.surface)
                    .clickable(role = Role.Button) { vm.startAdd() },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(KIcons.Plus, null, tint = k.accentInk, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Ajouter une connexion", style = KType.bodyStrong, color = k.accentInk)
            }
            Text(
                "FTP et SFTP : NAS, VPS, Raspberry Pi. WebDAV : Nextcloud, ownCloud, Synology.",
                style = KType.small, color = k.ink3, modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}

internal fun connIcon(type: ConnType, kind: String = ""): ImageVector = when (type) {
    ConnType.SMB -> KIcons.Network
    ConnType.FTP -> KIcons.Server
    ConnType.SFTP -> KIcons.Shield
    ConnType.WEBDAV -> KIcons.Cloud
    ConnType.FILEZZ -> if (kind == be.elbejjati.filezz.app.server.LinkIdentity.TV) KIcons.Tv else KIcons.Phone
}

@Composable
private fun ConnRow(c: ConnRef, status: ServerStatus?, onOpen: () -> Unit, onEdit: () -> Unit) {
    val k = K.c
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).clickable(role = Role.Button, onClickLabel = "Ouvrir ${c.label}", onClick = onOpen)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(k.accentSoft), contentAlignment = Alignment.Center) {
            Icon(connIcon(c.type, c.kind), null, tint = k.accentInk, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(c.label, style = KType.labelStrong, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text(
                    if (c.type == ConnType.FILEZZ) be.elbejjati.filezz.app.server.LinkIdentity.label(c.kind) else c.type.label, style = KType.meta, color = k.ink2,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(k.surface2).padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${c.subtitle} · ", style = KType.meta, color = k.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                when (status) {
                    is ServerStatus.Online -> Text(status.summary, style = KType.meta, color = k.okInk, maxLines = 1)
                    is ServerStatus.Offline -> Text(status.reason, style = KType.meta, color = k.dangerInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    else -> Text("Connexion…", style = KType.meta, color = k.ink3)
                }
            }
        }
        KIconButton(KIcons.Edit, "Modifier ${c.label}", onEdit, tint = k.ink3, iconSize = 20.dp)
    }
}

@Composable
private fun PeerRow(p: be.elbejjati.filezz.app.data.LinkPeer, onPair: () -> Unit) {
    val k = K.c
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(start = 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(k.accentSoft), contentAlignment = Alignment.Center) {
            Icon(connIcon(ConnType.FILEZZ, p.kind), null, tint = k.accent, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(p.name, style = KType.labelStrong, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${be.elbejjati.filezz.app.server.LinkIdentity.label(p.kind)} · ${p.host}", style = KType.meta, color = k.ink3)
        }
        Row(
            Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(k.accentSoft)
                .clickable(role = Role.Button, onClickLabel = "Appairer ${p.name}", onClick = onPair).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(KIcons.Link, null, tint = k.accentInk, modifier = Modifier.size(16.dp))
            Text("Appairer", style = KType.smallStrong, color = k.accentInk)
        }
    }
}

/** Saisie du code à 6 chiffres affiché par l'autre appareil. */
@Composable
private fun PairCodeForm(peer: be.elbejjati.filezz.app.data.LinkPeer, pairing: Boolean, error: String?, onBack: () -> Unit, onPair: (String) -> Unit) {
    val k = K.c
    BackHandler(onBack = onBack)
    var code by remember(peer.id) { mutableStateOf("") }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(Modifier.fillMaxSize().background(k.bg).statusBarsPadding().imePadding()) {
        ToolHeader("Appairer « ${peer.name} »", "${be.elbejjati.filezz.app.server.LinkIdentity.label(peer.kind)} · ${peer.host}", onBack)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.size(88.dp).clip(RoundedCornerShape(28.dp)).background(k.accentSoft), contentAlignment = Alignment.Center) {
                Icon(connIcon(ConnType.FILEZZ, peer.kind), null, tint = k.accent, modifier = Modifier.size(44.dp))
            }
            Text("Tape le code affiché sur ${if (peer.kind == be.elbejjati.filezz.app.server.LinkIdentity.TV) "la TV" else "l’appareil"}", style = KType.title, color = k.ink)
            Text(
                "Sur ${peer.name} : Transfert › Appairer un appareil. Le code change toutes les 5 minutes.",
                style = KType.text, color = k.ink2, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            OutlinedTextField(
                value = code,
                onValueChange = { v -> code = v.filter(Char::isDigit).take(6); if (code.length == 6 && !pairing) onPair(code) },
                label = { Text("Code à 6 chiffres", style = KType.small) },
                singleLine = true,
                textStyle = KType.mono.copy(color = k.ink, fontSize = 28.sp, letterSpacing = 8.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (code.length == 6) onPair(code) }),
                isError = error != null,
                supportingText = if (error != null) ({ Text(error, style = KType.meta) }) else null,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = k.accent, unfocusedBorderColor = k.border, cursorColor = k.accent, focusedLabelColor = k.accentInk),
                modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().focusRequester(focus),
            )
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(k.surface2).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(KIcons.Lock, null, tint = k.ink2, modifier = Modifier.size(18.dp))
                Text("Une seule fois : ensuite, les deux appareils se reconnaissent tout seuls.", style = KType.small, color = k.ink2)
            }
        }
        Row(Modifier.fillMaxWidth().background(k.surface).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
            PrimaryButton(if (pairing) "Appairage…" else "Appairer", { onPair(code) }, modifier = Modifier.fillMaxWidth(), enabled = code.length == 6 && !pairing)
        }
    }
}

@Composable
private fun AddressDialog(lookingUp: Boolean, error: String?, onDismiss: () -> Unit, onLookup: (String) -> Unit) {
    val k = K.c
    var address by remember { mutableStateOf("") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = k.surface,
        title = { Text("Appareil Filezz par son adresse", style = KType.title, color = k.ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("L’adresse est affichée sur l’autre appareil, onglet Transfert (ligne WEB).", style = KType.small, color = k.ink2)
                FormField("Adresse de l’appareil", address, { address = it.trim() }, hint = "Ex. 192.168.1.50 ou 192.168.1.50:8080", keyboard = KeyboardType.Uri)
                if (error != null) Text(error, style = KType.small, color = k.dangerInk)
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = { onLookup(address) }, enabled = address.isNotBlank() && !lookingUp) {
                Text(if (lookingUp) "Recherche…" else "Continuer", style = KType.labelStrong, color = k.accentInk)
            }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Annuler", style = KType.label, color = k.ink2) } },
    )
}

@Composable
private fun FoundRow(h: LanScanner.Host, onAdd: () -> Unit) {
    val k = K.c
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(k.surface2), contentAlignment = Alignment.Center) {
            Icon(KIcons.Laptop, null, tint = k.ink2, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(h.name ?: h.ip, style = KType.labelStrong, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (h.name != null) Text(h.ip, style = KType.meta, color = k.ink3)
        }
        Row(
            Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(k.accentSoft)
                .clickable(role = Role.Button, onClickLabel = "Ajouter ${h.name ?: h.ip}", onClick = onAdd).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(KIcons.Plus, null, tint = k.accentInk, modifier = Modifier.size(16.dp))
            Text("Ajouter", style = KType.smallStrong, color = k.accentInk)
        }
    }
}

// ---------------------------------------------------------------------------------------------

@Composable
private fun ConnForm(
    initial: ConnDraft,
    isNew: Boolean,
    testing: Boolean,
    test: TestResult?,
    onBack: () -> Unit,
    onTest: (ConnDraft) -> Unit,
    onSave: (ConnDraft) -> Unit,
    onDelete: (ConnDraft) -> Unit,
    onEdited: () -> Unit,
) {
    val k = K.c
    BackHandler(onBack = onBack)
    var d by remember(initial.id) { mutableStateOf(initial) }
    var showPassword by remember { mutableStateOf(false) }
    fun edit(change: ConnDraft) { d = change; if (test != null && !testing) onEdited() }
    val t = d.type

    Column(Modifier.fillMaxSize().background(k.bg).statusBarsPadding().imePadding()) {
        ToolHeader(if (isNew) "Ajouter une connexion" else "Modifier la connexion", t.label + when (t) {
            ConnType.SMB -> " · partage Windows, macOS, NAS"
            ConnType.FTP -> " · NAS, hébergeur, autre téléphone"
            ConnType.SFTP -> " · via SSH, chiffré"
            ConnType.WEBDAV -> " · Nextcloud, ownCloud, Synology"
            ConnType.FILEZZ -> " · appareil Filezz"
        }, onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            if (isNew) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(k.surface2).padding(4.dp)) {
                    ConnType.manual.forEach { type ->
                        val on = type == t
                        Box(
                            Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(11.dp))
                                .background(if (on) k.surface else k.surface2)
                                .semantics { selected = on }
                                .clickable(role = Role.RadioButton, onClickLabel = "Type ${type.label}") {
                                    edit(d.copy(type = type, secure = type == ConnType.WEBDAV, port = ""))
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(type.label, style = if (on) KType.labelStrong else KType.label, color = if (on) k.ink else k.ink2)
                        }
                    }
                }
            }
            if (t == ConnType.WEBDAV) {
                FormField(
                    "Adresse", d.host, { edit(d.copy(host = it)) },
                    hint = "Ex. cloud.exemple.be ou l’adresse WebDAV complète de Nextcloud", keyboard = KeyboardType.Uri,
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f)) {
                        FormField(
                            "Adresse", d.host, { edit(d.copy(host = it)) },
                            hint = if (t == ConnType.SMB) "Adresse IP ou nom, ex. NAS-MAISON" else "Adresse IP ou nom",
                            keyboard = KeyboardType.Uri,
                        )
                    }
                    if (t != ConnType.SMB) {
                        Box(Modifier.width(104.dp)) {
                            FormField("Port", d.port, { v -> edit(d.copy(port = v.filter(Char::isDigit).take(5))) }, hint = d.defaultPort.toString(), keyboard = KeyboardType.Number)
                        }
                    }
                }
            }
            FormField("Nom affiché", d.label, { edit(d.copy(label = it)) }, hint = "Facultatif", keyboard = KeyboardType.Text)
            FormField(
                "Utilisateur", d.user, { edit(d.copy(user = it)) }, enabled = !(t == ConnType.SMB && d.guest), keyboard = KeyboardType.Ascii,
                hint = if (t == ConnType.FTP) "Vide : connexion anonyme" else null,
            )
            FormField(
                "Mot de passe", d.password, { edit(d.copy(password = it)) }, enabled = !(t == ConnType.SMB && d.guest),
                hidden = !showPassword, keyboard = KeyboardType.Password,
                hint = if (t == ConnType.WEBDAV) "Nextcloud : de préférence un mot de passe d’application" else null,
                trailing = {
                    KIconButton(
                        if (showPassword) KIcons.EyeOff else KIcons.Eye,
                        if (showPassword) "Masquer le mot de passe" else "Afficher le mot de passe",
                        { showPassword = !showPassword }, tint = k.ink3, iconSize = 20.dp,
                    )
                },
            )
            if (t == ConnType.SMB) {
                FormField("Domaine (facultatif)", d.domain, { edit(d.copy(domain = it)) }, enabled = !d.guest, keyboard = KeyboardType.Ascii)
                SwitchCard("Connexion invité", "Sans identifiant, si le partage l’autorise", d.guest) { edit(d.copy(guest = it)) }
                Text(
                    "SMB 2 et 3 : compatible Windows 10 et 11, macOS et la plupart des NAS (Synology, QNAP).",
                    style = KType.small, color = k.ink3,
                )
            } else {
                FormField(
                    "Dossier de départ", d.path, { edit(d.copy(path = it)) },
                    hint = when (t) {
                        ConnType.SFTP -> "Vide : dossier personnel. Ex. /srv/partage"
                        ConnType.WEBDAV -> "Vide : la racine de l’adresse"
                        else -> "Vide : dossier d’accueil du serveur"
                    },
                    keyboard = KeyboardType.Uri,
                )
                when (t) {
                    ConnType.FTP -> SwitchCard("Connexion chiffrée (FTPS)", "TLS explicite, si le serveur le propose", d.secure) { edit(d.copy(secure = it, port = d.port)) }
                    ConnType.WEBDAV -> SwitchCard("Connexion chiffrée (HTTPS)", "Recommandé : indispensable hors de ton réseau", d.secure) { edit(d.copy(secure = it)) }
                    ConnType.SFTP -> if (d.hostKey.isNotBlank()) {
                        KCard(Modifier.fillMaxWidth(), padding = 16.dp) {
                            Text("Clé du serveur enregistrée", style = KType.labelStrong, color = k.ink)
                            Text(d.hostKey, style = KType.mono, color = k.ink2, modifier = Modifier.padding(top = 4.dp))
                            Text("Filezz refuse la connexion si cette clé change.", style = KType.meta, color = k.ink3, modifier = Modifier.padding(top = 4.dp))
                        }
                    } else {
                        Text(
                            "La clé du serveur est enregistrée à la première connexion, puis vérifiée à chaque fois.",
                            style = KType.small, color = k.ink3,
                        )
                    }
                    else -> Unit
                }
            }
            if (testing || test != null) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(if (test == null) k.surface2 else if (test.ok) k.okSoft else k.dangerSoft).padding(14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (test == null) {
                            CircularProgressIndicator(color = k.accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            Text("Connexion en cours…", style = KType.label, color = k.ink2)
                        } else {
                            Icon(if (test.ok) KIcons.Check else KIcons.Close, null, tint = if (test.ok) k.okInk else k.dangerInk, modifier = Modifier.size(18.dp))
                            Text(test.text, style = KType.label, color = if (test.ok) k.okInk else k.dangerInk)
                        }
                    }
                    val key = test?.hostKey
                    if (t == ConnType.SFTP && key != null && (d.hostKey.isBlank() || test.keyChanged)) {
                        Text(
                            (if (test.keyChanged) "Nouvelle clé : " else "Clé du serveur : ") + key,
                            style = KType.mono, color = k.ink2, modifier = Modifier.padding(top = 8.dp),
                        )
                        if (test.keyChanged) {
                            Text(
                                "Si tu as réinstallé le serveur, tu peux faire confiance à la nouvelle clé. Sinon, quelqu’un s’intercale peut-être.",
                                style = KType.meta, color = k.dangerInk, modifier = Modifier.padding(top = 4.dp),
                            )
                            Row(
                                Modifier.padding(top = 8.dp).height(36.dp).clip(RoundedCornerShape(18.dp)).background(k.surface)
                                    .clickable(role = Role.Button) { d = d.copy(hostKey = key); onTest(d.copy(hostKey = key)) }.padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) { Text("Faire confiance à la nouvelle clé", style = KType.labelStrong, color = k.dangerInk) }
                        }
                    }
                }
            }
            if (!isNew) {
                Row(
                    Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { onDelete(initial) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(KIcons.Trash, null, tint = k.dangerInk, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Retirer cette connexion", style = KType.labelStrong, color = k.dangerInk)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        val valid = d.valid
        Row(
            Modifier.fillMaxWidth().background(k.surface).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, k.border, RoundedCornerShape(18.dp))
                    .clickable(enabled = valid && !testing, role = Role.Button) { onTest(d) },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Tester", style = KType.bodyStrong, color = if (valid) k.ink else k.ink3)
            }
            PrimaryButton("Enregistrer", { onSave(d) }, modifier = Modifier.weight(1.4f), enabled = valid && !testing)
        }
    }
}

@Composable
private fun SwitchCard(title: String, subtitle: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val k = K.c
    KCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Switch) { onChange(!on) }.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = KType.labelStrong, color = k.ink)
                Text(subtitle, style = KType.meta, color = k.ink3)
            }
            KSwitch(on, onChange)
        }
    }
}

@Composable
private fun FormField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    hint: String? = null,
    enabled: Boolean = true,
    hidden: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text,
    trailing: (@Composable () -> Unit)? = null,
) {
    val k = K.c
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, style = KType.small) },
        supportingText = if (hint != null) ({ Text(hint, style = KType.meta) }) else null,
        singleLine = true,
        enabled = enabled,
        textStyle = KType.mono.copy(color = k.ink),
        visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        trailingIcon = trailing,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = k.accent,
            unfocusedBorderColor = k.border,
            disabledBorderColor = k.border,
            focusedLabelColor = k.accentInk,
            cursorColor = k.accent,
            unfocusedContainerColor = k.surface,
            focusedContainerColor = k.surface,
            disabledContainerColor = k.surface2,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}
