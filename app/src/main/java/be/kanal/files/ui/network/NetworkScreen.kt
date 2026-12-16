package be.kanal.files.ui.network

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import be.kanal.files.data.LanScanner
import be.kanal.files.data.SmbServer
import be.kanal.files.ui.components.KCard
import be.kanal.files.ui.components.KDivider
import be.kanal.files.ui.components.KIconButton
import be.kanal.files.ui.components.KSwitch
import be.kanal.files.ui.components.PrimaryButton
import be.kanal.files.ui.theme.K
import be.kanal.files.ui.theme.KIcons
import be.kanal.files.ui.theme.KType
import be.kanal.files.ui.tools.ToolHeader

/** Réseau local : serveurs SMB enregistrés, appareils trouvés sur le Wi-Fi, ajout d'un serveur. */
@Composable
fun NetworkScreen(onBack: () -> Unit, onOpenServer: (SmbServer) -> Unit, vm: NetworkViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val k = K.c
    val context = LocalContext.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    LaunchedEffect(ui.message) {
        ui.message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show(); vm.consumeMessage() }
    }

    val editing = ui.editing
    if (editing != null) {
        ServerForm(editing, ui.isNew, ui.testing, ui.test, onBack = vm::closeForm, onTest = vm::test, onSave = vm::save, onDelete = vm::delete)
        return
    }
    BackHandler(onBack = onBack)

    Column(Modifier.fillMaxSize().background(k.bg).statusBarsPadding()) {
        ToolHeader("Réseau local", "Partages SMB · Windows, macOS, NAS", onBack) {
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

            if (ui.servers.isNotEmpty()) {
                Text("Serveurs enregistrés", style = KType.section, color = k.ink, modifier = Modifier.padding(top = 20.dp, bottom = 12.dp))
                KCard(Modifier.fillMaxWidth()) {
                    ui.servers.forEachIndexed { i, s ->
                        if (i > 0) KDivider(Modifier.padding(horizontal = 16.dp))
                        ServerRow(s, ui.status[s.id], onOpen = { onOpenServer(s) }, onEdit = { vm.startEdit(s) })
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
                        ui.scanning -> "Kanal cherche les appareils qui partagent des dossiers…"
                        else -> "Aucun autre appareil ne partage de dossiers sur ce réseau."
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
                Text("Ajouter un serveur à la main", style = KType.bodyStrong, color = k.accentInk)
            }
        }
    }
}

@Composable
private fun ServerRow(s: SmbServer, status: ServerStatus?, onOpen: () -> Unit, onEdit: () -> Unit) {
    val k = K.c
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).clickable(role = Role.Button, onClickLabel = "Ouvrir ${s.label}", onClick = onOpen)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(k.accentSoft), contentAlignment = Alignment.Center) {
            Icon(KIcons.Server, null, tint = k.accentInk, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(s.label, style = KType.labelStrong, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${s.host} · ", style = KType.meta, color = k.ink3, maxLines = 1)
                when (status) {
                    is ServerStatus.Online -> Text(
                        "${status.shares} partage${if (status.shares > 1) "s" else ""}", style = KType.meta, color = k.okInk,
                    )
                    is ServerStatus.Offline -> Text(status.reason, style = KType.meta, color = k.dangerInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    else -> Text("Connexion…", style = KType.meta, color = k.ink3)
                }
            }
        }
        KIconButton(KIcons.Edit, "Modifier ${s.label}", onEdit, tint = k.ink3, iconSize = 20.dp)
    }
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
private fun ServerForm(
    initial: SmbServer,
    isNew: Boolean,
    testing: Boolean,
    test: TestResult?,
    onBack: () -> Unit,
    onTest: (SmbServer) -> Unit,
    onSave: (SmbServer) -> Unit,
    onDelete: (SmbServer) -> Unit,
) {
    val k = K.c
    BackHandler(onBack = onBack)
    var host by remember(initial.id) { mutableStateOf(initial.host) }
    var label by remember(initial.id) { mutableStateOf(initial.label) }
    var user by remember(initial.id) { mutableStateOf(initial.user) }
    var password by remember(initial.id) { mutableStateOf(initial.password) }
    var domain by remember(initial.id) { mutableStateOf(initial.domain) }
    var guest by remember(initial.id) { mutableStateOf(initial.guest) }
    var showPassword by remember { mutableStateOf(false) }
    fun current() = initial.copy(
        host = host.trim(), label = label.trim().ifEmpty { host.trim() }, user = user.trim(), password = password,
        domain = domain.trim(), guest = guest,
    )
    val valid = host.isNotBlank() && (guest || user.isNotBlank())

    Column(Modifier.fillMaxSize().background(k.bg).statusBarsPadding().imePadding()) {
        ToolHeader(if (isNew) "Ajouter un serveur" else "Modifier le serveur", "Partage SMB", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            FormField("Adresse", host, { host = it }, hint = "Adresse IP ou nom, ex. NAS-MAISON", keyboard = KeyboardType.Uri)
            FormField("Nom affiché", label, { label = it }, hint = "Facultatif", keyboard = KeyboardType.Text)
            FormField("Utilisateur", user, { user = it }, enabled = !guest, keyboard = KeyboardType.Ascii)
            FormField(
                "Mot de passe", password, { password = it }, enabled = !guest, hidden = !showPassword, keyboard = KeyboardType.Password,
                trailing = {
                    KIconButton(
                        if (showPassword) KIcons.EyeOff else KIcons.Eye,
                        if (showPassword) "Masquer le mot de passe" else "Afficher le mot de passe",
                        { showPassword = !showPassword }, tint = k.ink3, iconSize = 20.dp,
                    )
                },
            )
            FormField("Domaine (facultatif)", domain, { domain = it }, enabled = !guest, keyboard = KeyboardType.Ascii)
            KCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Switch) { guest = !guest }.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Connexion invité", style = KType.labelStrong, color = k.ink)
                        Text("Sans identifiant, si le partage l’autorise", style = KType.meta, color = k.ink3)
                    }
                    KSwitch(guest, { guest = it })
                }
            }
            Text(
                "SMB 2 et 3 : compatible Windows 10 et 11, macOS et la plupart des NAS (Synology, QNAP).",
                style = KType.small, color = k.ink3,
            )
            if (testing || test != null) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(if (test == null) k.surface2 else if (test.ok) k.okSoft else k.dangerSoft).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (test == null) {
                        CircularProgressIndicator(color = k.accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        Text("Connexion en cours…", style = KType.label, color = k.ink2)
                    } else {
                        Icon(if (test.ok) KIcons.Check else KIcons.Close, null, tint = if (test.ok) k.okInk else k.dangerInk, modifier = Modifier.size(18.dp))
                        Text(test.text, style = KType.label, color = if (test.ok) k.okInk else k.dangerInk)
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
                    Text("Retirer ce serveur", style = KType.labelStrong, color = k.dangerInk)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Row(
            Modifier.fillMaxWidth().background(k.surface).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, k.border, RoundedCornerShape(18.dp))
                    .clickable(enabled = valid && !testing, role = Role.Button) { onTest(current()) },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Tester", style = KType.bodyStrong, color = if (valid) k.ink else k.ink3)
            }
            PrimaryButton("Enregistrer", { onSave(current()) }, modifier = Modifier.weight(1.4f), enabled = valid)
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
