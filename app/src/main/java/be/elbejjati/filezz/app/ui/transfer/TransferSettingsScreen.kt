package be.elbejjati.filezz.app.ui.transfer

import be.elbejjati.filezz.app.util.ltr
import be.elbejjati.filezz.app.util.tr

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.data.Storage
import be.elbejjati.filezz.app.server.ServerState
import be.elbejjati.filezz.app.ui.components.KCard
import be.elbejjati.filezz.app.ui.components.KDivider
import be.elbejjati.filezz.app.ui.components.KIconButton
import be.elbejjati.filezz.app.ui.components.KindTile
import be.elbejjati.filezz.app.ui.components.SettingRow
import be.elbejjati.filezz.app.ui.components.rememberKeyboardOnClick
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.data.Kind

@Composable
fun TransferSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val server by ServerState.ui.collectAsStateWithLifecycle()
    val k = K.c
    BackHandler(onBack = onBack)

    var ftp by remember { mutableStateOf(prefs.ftpEnabled) }
    var sftp by remember { mutableStateOf(prefs.sftpEnabled) }
    var ftpPort by remember { mutableStateOf(prefs.ftpPort.toString()) }
    var sftpPort by remember { mutableStateOf(prefs.sftpPort.toString()) }
    var web by remember { mutableStateOf(prefs.httpEnabled) }
    var qs by remember { mutableStateOf(prefs.quickShare) }
    var webPort by remember { mutableStateOf(prefs.httpPort.toString()) }
    var user by remember { mutableStateOf(prefs.user) }
    var password by remember { mutableStateOf(prefs.password) }
    var showPassword by remember { mutableStateOf(false) }
    var anonymous by remember { mutableStateOf(prefs.anonymous) }
    var root by remember { mutableStateOf(prefs.rootPath) }
    val volumes = remember { Storage.volumes(context) }

    fun portError(v: String, vararg others: String): String? {
        val p = v.toIntOrNull() ?: return tr("Nombre entre 1024 et 65535")
        if (p !in 1024..65535) return tr("Entre 1024 et 65535")
        if (others.any { it == v }) return tr("Déjà utilisé")
        if (p in 50000..50040) return tr("Réservé au mode passif FTP")
        return null
    }
    val ftpErr = portError(ftpPort, sftpPort, webPort)
    val sftpErr = portError(sftpPort, ftpPort, webPort)
    val webErr = portError(webPort, ftpPort, sftpPort)

    // Sauvegarde au fil de l'eau (valeurs valides uniquement).
    LaunchedEffect(ftpPort, sftpPort, webPort, user, password, anonymous, root, ftp, sftp, web, qs) {
        prefs.ftpEnabled = ftp
        prefs.sftpEnabled = sftp
        prefs.httpEnabled = web
        prefs.quickShare = qs
        if (webErr == null) prefs.httpPort = webPort.toInt()
        if (ftpErr == null) prefs.ftpPort = ftpPort.toInt()
        if (sftpErr == null) prefs.sftpPort = sftpPort.toInt()
        if (user.isNotBlank()) prefs.user = user.trim()
        if (password.length >= 4) prefs.password = password
        prefs.anonymous = anonymous
        prefs.rootPath = root
    }

    Column(Modifier.fillMaxSize().background(k.bg).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp, end = 8.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KIconButton(KIcons.Back, tr("Retour"), onBack, tint = k.ink)
            Text(tr("Réglages du serveur"), style = KType.title, color = k.ink)
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
        ) {
            if (server.running) {
                Text(
                    tr("Le serveur tourne : les changements s’appliqueront au prochain démarrage."),
                    style = KType.small, color = k.accentInk,
                    modifier = Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(k.accentSoft).padding(12.dp),
                )
            }

            GroupLabel(tr("Protocoles"))
            KCard(Modifier.fillMaxWidth()) {
                SettingRow("FTP", tr("Rapide, compatible partout, non chiffré"), ftp, { ftp = it })
                KDivider(Modifier.padding(horizontal = 16.dp))
                SettingRow("SFTP", tr("Chiffré via SSH, recommandé"), sftp, { sftp = it })
                KDivider(Modifier.padding(horizontal = 16.dp))
                SettingRow(tr("Page web"), tr("Envoyer et recevoir depuis un navigateur, protégée par une clé"), web, { web = it })
                KDivider(Modifier.padding(horizontal = 16.dp))
                SettingRow("Quick Share", tr("Recevoir depuis le partage des téléphones Android du même Wi-Fi"), qs, { qs = it })
            }
            KCard(Modifier.padding(top = 12.dp).fillMaxWidth(), padding = 16.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Field(tr("Port FTP"), ftpPort, { ftpPort = it.filter(Char::isDigit).take(5) }, ftpErr, number = true, modifier = Modifier.weight(1f))
                    Field(tr("Port SFTP"), sftpPort, { sftpPort = it.filter(Char::isDigit).take(5) }, sftpErr, number = true, modifier = Modifier.weight(1f))
                }
                Field(tr("Port de la page web"), webPort, { webPort = it.filter(Char::isDigit).take(5) }, webErr, number = true, modifier = Modifier.padding(top = 12.dp))
            }

            GroupLabel(tr("Accès"))
            KCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Field(tr("Nom d’utilisateur"), user, { user = it.replace(" ", "") }, if (user.isBlank()) tr("Obligatoire") else null)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Field(
                            tr("Mot de passe"), password, { password = it.replace(" ", "") },
                            if (password.length < 4) tr("4 caractères minimum") else null,
                            hidden = !showPassword, modifier = Modifier.weight(1f),
                        )
                        KIconButton(if (showPassword) KIcons.EyeOff else KIcons.Eye, if (showPassword) tr("Masquer") else tr("Afficher"), { showPassword = !showPassword })
                        KIconButton(KIcons.Refresh, tr("Générer un nouveau mot de passe"), { password = Prefs.generatePassword(); showPassword = true }, tint = k.accentInk)
                    }
                }
                KDivider(Modifier.padding(horizontal = 16.dp))
                SettingRow(tr("Connexion anonyme"), tr("FTP sans mot de passe, en lecture seule"), anonymous, { anonymous = it }, enabled = ftp)
            }

            GroupLabel(tr("Dossier partagé"))
            var menu by remember { mutableStateOf(false) }
            val current = volumes.firstOrNull { it.root.absolutePath == root }
            Box {
                KCard(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().height(64.dp).clickable(role = Role.Button) { menu = true }.padding(start = 16.dp, end = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        KindTile(Kind.DIR, size = 40.dp, radius = 12.dp, iconSize = 20.dp)
                        Column(Modifier.weight(1f)) {
                            Text(current?.label ?: tr("Dossier personnalisé"), style = KType.bodyStrong, color = k.ink)
                            Text(root, style = KType.meta, color = k.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(tr("Changer"), style = KType.labelStrong, color = k.accentInk)
                    }
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = k.surface) {
                    volumes.forEach { v ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(v.label, style = KType.labelStrong, color = k.ink)
                                    Text(ltr(v.root.absolutePath), style = KType.meta, color = k.ink3)
                                }
                            },
                            leadingIcon = { Icon(if (v.removable) KIcons.Sd else KIcons.Phone, null, modifier = Modifier.size(20.dp)) },
                            onClick = { root = v.root.absolutePath; menu = false },
                        )
                    }
                }
            }
            Text(
                tr("Les ordinateurs connectés ne voient que ce dossier et ses sous-dossiers."),
                style = KType.small, color = k.ink3, modifier = Modifier.padding(top = 8.dp, start = 4.dp),
            )

            GroupLabel(tr("Dans FileZilla"))
            KCard(Modifier.fillMaxWidth(), padding = 16.dp) {
                Text(
                    tr("Hôte : l’adresse affichée sur l’écran Transfert (ex. 192.168.1.42)\n") +
                        tr("Port : %1\$s pour FTP, %2\$s pour SFTP\n", ftpPort, sftpPort) +
                        tr("Identifiant : %1\$s — mot de passe : celui ci-dessus\n", user) +
                        tr("En FTP, garde le mode passif (réglage par défaut)."),
                    style = KType.small, color = k.ink2,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun GroupLabel(text: String) {
    Text(
        text.uppercase(),
        style = KType.overline,
        color = K.c.ink3,
        modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 8.dp),
    )
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    error: String?,
    modifier: Modifier = Modifier,
    number: Boolean = false,
    hidden: Boolean = false,
) {
    val k = K.c
    val kb = rememberKeyboardOnClick()
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, style = KType.small) },
        singleLine = true,
        isError = error != null,
        supportingText = if (error != null) ({ Text(error, style = KType.meta) }) else null,
        textStyle = KType.mono.copy(color = k.ink),
        visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else if (hidden) KeyboardType.Password else KeyboardType.Ascii),
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = k.accent,
            unfocusedBorderColor = k.border,
            focusedLabelColor = k.accentInk,
            cursorColor = k.accent,
            unfocusedContainerColor = k.surface2,
            focusedContainerColor = k.surface,
        ),
        readOnly = kb.readOnly, interactionSource = kb.interactionSource,
        modifier = modifier.then(kb.modifier).fillMaxWidth(),
    )
}
