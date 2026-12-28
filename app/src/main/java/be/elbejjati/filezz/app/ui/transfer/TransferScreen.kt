package be.elbejjati.filezz.app.ui.transfer

import be.elbejjati.filezz.app.util.ltr
import be.elbejjati.filezz.app.util.tr

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.server.Net
import be.elbejjati.filezz.app.server.ServerState
import be.elbejjati.filezz.app.server.TransferService
import be.elbejjati.filezz.app.ui.components.KCard
import be.elbejjati.filezz.app.ui.components.KDivider
import be.elbejjati.filezz.app.ui.components.KIconButton
import be.elbejjati.filezz.app.ui.components.KSwitch
import be.elbejjati.filezz.app.ui.components.PrimaryButton
import be.elbejjati.filezz.app.ui.components.QrCode
import be.elbejjati.filezz.app.server.webUrl
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.util.Fmt
import be.elbejjati.filezz.app.util.Intents
import kotlinx.coroutines.delay

@Composable
fun TransferScreen(onOpenSettings: () -> Unit, onPair: () -> Unit = {}) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val state by ServerState.ui.collectAsStateWithLifecycle()
    val k = K.c

    var ip by remember { mutableStateOf(Net.localIp()) }
    var onWifi by remember { mutableStateOf(Net.onWifi(context)) }
    var ftpOn by remember { mutableStateOf(prefs.ftpEnabled) }
    var sftpOn by remember { mutableStateOf(prefs.sftpEnabled) }
    var webOn by remember { mutableStateOf(prefs.httpEnabled) }
    var qsOn by remember { mutableStateOf(prefs.quickShare) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        webOn = prefs.httpEnabled
        qsOn = prefs.quickShare
        ip = Net.localIp()
        onWifi = Net.onWifi(context)
        ftpOn = prefs.ftpEnabled
        sftpOn = prefs.sftpEnabled
    }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        TransferService.start(context)
    }
    fun start() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            TransferService.start(context)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(k.bg)
            // Tablette et TV : colonne centrée, pas étirée sur toute la largeur.
            .wrapContentWidth(Alignment.CenterHorizontally)
            .widthIn(max = 760.dp)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 24.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Transfert Wi-Fi"), style = KType.display, color = k.ink, modifier = Modifier.weight(1f))
            KIconButton(KIcons.Settings, tr("Réglages du serveur"), onOpenSettings)
        }

        if (state.running) {
            Running(state = state, prefs = prefs, onStop = { TransferService.stop(context) })
        } else {
            Stopped(
                ip = ip,
                onWifi = onWifi,
                starting = state.starting,
                error = state.error,
                ftpOn = ftpOn,
                sftpOn = sftpOn,
                ftpPort = prefs.ftpPort,
                sftpPort = prefs.sftpPort,
                webOn = webOn,
                webPort = prefs.httpPort,
                qsOn = qsOn,
                onQuickShare = { qsOn = it; prefs.quickShare = it },
                onFtp = { ftpOn = it; prefs.ftpEnabled = it },
                onSftp = { sftpOn = it; prefs.sftpEnabled = it },
                onWeb = { webOn = it; prefs.httpEnabled = it },
                onStart = ::start,
            )
        }
        LinkCard(onPair)
    }
}

/** Quick Share : Filezz apparaît dans le partage des téléphones Android du même Wi-Fi. */
@Composable
private fun QuickShareCard() {
    val k = K.c
    val name by be.elbejjati.filezz.app.quickshare.QuickShareHub.visibleName.collectAsStateWithLifecycle()
    KCard(Modifier.padding(top = 12.dp).fillMaxWidth(), radius = 24.dp, padding = 20.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(k.accentSoft), contentAlignment = Alignment.Center) {
                Icon(KIcons.Send, null, tint = k.accent, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f)) {
                Text("Quick Share", style = KType.section, color = k.ink)
                Text(
                    name?.let { tr("Visible sous le nom « %1\$s »", it) } ?: tr("Annonce sur le Wi-Fi…"),
                    style = KType.small, color = if (name != null) k.okInk else k.ink3,
                )
            }
        }
        Text(
            tr("Sur un téléphone Android du même Wi-Fi : Partager › Quick Share, puis choisis %1\$s. ", name?.let { "« $it »" } ?: tr("cet appareil")) +
                tr("Si rien n’apparaît : le téléphone doit être sur ce Wi-Fi (pas en données mobiles) et le routeur ne doit pas isoler les appareils. Les fichiers arrivent dans Download/Quick Share."),
            style = KType.small, color = k.ink2, modifier = Modifier.padding(top = 10.dp),
        )
    }
}

/** Filezz Link : appairer un autre Filezz (téléphone, tablette, TV) pour s'envoyer des fichiers et se piloter. */
@Composable
private fun LinkCard(onPair: () -> Unit) {
    val k = K.c
    val clients by be.elbejjati.filezz.app.server.LinkHub.registry.clients.collectAsStateWithLifecycle()
    KCard(Modifier.padding(top = 20.dp).fillMaxWidth(), radius = 24.dp, padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(k.accentSoft), contentAlignment = Alignment.Center) {
                Icon(KIcons.Link, null, tint = k.accent, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(tr("Appareils Filezz"), style = KType.section, color = k.ink)
                Text(
                    if (clients.isEmpty()) tr("Relie un téléphone, une tablette ou une TV du même Wi-Fi")
                    else tr("%1\$s appairé%2\$s : %3\$s", clients.size, if (clients.size > 1) "s" else "", clients.joinToString { it.name }),
                    style = KType.small, color = k.ink3, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            Modifier.padding(top = 12.dp).fillMaxWidth().height(48.dp).clip(RoundedCornerShape(16.dp))
                .border(1.dp, k.border, RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onPair),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(KIcons.Link, null, tint = k.accentInk, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(tr("Appairer un appareil"), style = KType.bodyStrong, color = k.accentInk)
        }
    }
}

@Composable
private fun Stopped(
    ip: String?,
    onWifi: Boolean,
    starting: Boolean,
    error: String?,
    ftpOn: Boolean,
    sftpOn: Boolean,
    ftpPort: Int,
    sftpPort: Int,
    webOn: Boolean,
    webPort: Int,
    qsOn: Boolean,
    onQuickShare: (Boolean) -> Unit,
    onFtp: (Boolean) -> Unit,
    onSftp: (Boolean) -> Unit,
    onWeb: (Boolean) -> Unit,
    onStart: () -> Unit,
) {
    val any = ftpOn || sftpOn || webOn || qsOn
    val k = K.c
    KCard(Modifier.padding(top = 16.dp).fillMaxWidth(), padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val good = ip != null
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(if (good) k.okSoft else k.dangerSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(KIcons.Wifi, null, tint = if (good) k.okInk else k.dangerInk, modifier = Modifier.size(22.dp))
            }
            Column {
                Text(
                    when {
                        ip == null -> tr("Aucun réseau local")
                        onWifi -> tr("Connecté au réseau local")
                        else -> tr("Point d’accès ou réseau partagé")
                    },
                    style = KType.bodyStrong, color = k.ink,
                )
                Text(
                    if (ip != null) tr("Adresse IP : %1\$s", ip) else tr("Connecte le téléphone au même Wi-Fi que ton PC"),
                    style = KType.small, color = k.ink3,
                )
            }
        }
    }

    Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(112.dp).clip(CircleShape).background(k.surface).border(1.dp, k.border, CircleShape)
                .clickable(enabled = !starting && any, role = Role.Button, onClickLabel = tr("Démarrer le serveur"), onClick = onStart)
                .semantics { contentDescription = tr("Démarrer le serveur") },
            contentAlignment = Alignment.Center,
        ) {
            if (starting) CircularProgressIndicator(color = k.accent, strokeWidth = 3.dp, modifier = Modifier.size(40.dp))
            else Icon(KIcons.Power, null, tint = k.ink2, modifier = Modifier.size(40.dp))
        }
        Text(
            if (starting) tr("Démarrage…") else tr("Serveur arrêté"),
            style = KType.title, color = k.ink, modifier = Modifier.padding(top = 20.dp),
        )
        Text(
            tr("Démarre le serveur pour ouvrir ton téléphone depuis FileZilla, WinSCP, l’explorateur de ton PC ou un simple navigateur."),
            style = KType.text, color = k.ink2, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp).widthIn(max = 300.dp),
        )
        if (error != null) {
            Text(
                error, style = KType.small, color = k.dangerInk, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 12.dp).clip(RoundedCornerShape(12.dp)).background(k.dangerSoft).padding(12.dp),
            )
        }
    }

    PrimaryButton(
        text = if (starting) tr("Démarrage…") else tr("Démarrer le serveur"),
        onClick = onStart,
        icon = KIcons.Power,
        enabled = !starting && any,
        modifier = Modifier.padding(top = 24.dp),
    )
    if (!any) {
        Text(
            tr("Active au moins un protocole."), style = KType.small, color = k.ink3,
            modifier = Modifier.padding(top = 8.dp).fillMaxWidth(), textAlign = TextAlign.Center,
        )
    }
    Row(Modifier.padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ProtocolCard(KIcons.Server, "FTP", tr("Port %1\$s", ftpPort), ftpOn, onFtp, Modifier.weight(1f))
        ProtocolCard(KIcons.Shield, "SFTP", tr("Port %1\$s · chiffré", sftpPort), sftpOn, onSftp, Modifier.weight(1f))
    }
    ProtocolCard(KIcons.Globe, tr("Page web"), tr("Port %1\$s · depuis un navigateur, avec QR code", webPort), webOn, onWeb, Modifier.padding(top = 10.dp).fillMaxWidth())
    ProtocolCard(KIcons.Send, "Quick Share", tr("Les téléphones Android envoient sans rien installer"), qsOn, onQuickShare, Modifier.padding(top = 10.dp).fillMaxWidth())
}

@Composable
private fun ProtocolCard(icon: ImageVector, name: String, desc: String, on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier) {
    val k = K.c
    KCard(modifier, padding = 16.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(k.accentSoft), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = k.accent, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.weight(1f))
            KSwitch(on, onChange, modifier = Modifier.semantics { contentDescription = name })
        }
        Text(name, style = KType.section, color = k.ink, modifier = Modifier.padding(top = 12.dp))
        Text(desc, style = KType.small, color = k.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Running(state: be.elbejjati.filezz.app.server.ServerUi, prefs: Prefs, onStop: () -> Unit) {
    val k = K.c
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var showPassword by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { delay(20_000); now = System.currentTimeMillis() }
    }
    fun copy(text: String, what: String) {
        clipboard.setText(AnnotatedString(text))
        if (Build.VERSION.SDK_INT < 33) Intents.toast(context, tr("%1\$s copié", what))
    }
    val ip = state.ip

    Row(Modifier.padding(top = 12.dp).fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.height(32.dp).clip(RoundedCornerShape(16.dp)).background(if (ip != null) k.okSoft else k.dangerSoft).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (ip != null) k.ok else k.danger))
            Text(
                if (ip != null) tr("En ligne · %1\$s", Fmt.since(state.startedAt, now)) else tr("En ligne · pas de réseau"),
                style = KType.smallStrong, color = if (ip != null) k.okInk else k.dangerInk,
            )
        }
        Spacer(Modifier.weight(1f))
        Row(
            Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(k.dangerSoft)
                .clickable(role = Role.Button, onClick = onStop).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(KIcons.Power, null, tint = k.dangerInk, modifier = Modifier.size(18.dp))
            Text(tr("Arrêter"), style = KType.labelStrong, color = k.dangerInk)
        }
    }

    val web = state.webUrl()
    if (web != null) {
        KCard(Modifier.padding(top = 12.dp).fillMaxWidth(), radius = 24.dp, padding = 20.dp) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.size(112.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, k.border, RoundedCornerShape(12.dp)).padding(2.dp)) {
                    QrCode(web, Modifier.fillMaxSize(), description = tr("QR code de la page web"))
                }
                Column(Modifier.weight(1f)) {
                    Text(tr("Page web"), style = KType.section, color = k.ink)
                    Text(
                        tr("Scanne le QR code ou ouvre l’adresse dans un navigateur du même Wi-Fi pour envoyer et recevoir des fichiers."),
                        style = KType.small, color = k.ink3, modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            AddressRow("WEB", web.removePrefix("http://")) { copy(web, tr("Adresse de la page web")) }
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallAction(tr("Partager le lien"), KIcons.Share) { Intents.shareText(context, web) }
            }
        }
    }

    if (state.quickShare) QuickShareCard()

    // FTP et SFTP tous deux en échec : leur carte n'apparaît pas, la cause si.
    if (state.error != null && state.ftpPort == null && state.sftpPort == null) {
        Text(
            state.error, style = KType.small, color = k.dangerInk,
            modifier = Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(k.dangerSoft).padding(12.dp),
        )
    }

    if (state.ftpPort != null || state.sftpPort != null) KCard(Modifier.padding(top = 12.dp).fillMaxWidth(), radius = 24.dp, padding = 20.dp) {
        Text(tr("Connecte-toi depuis ton PC"), style = KType.section, color = k.ink)
        Text(tr("Avec FileZilla, WinSCP ou ton explorateur"), style = KType.small, color = k.ink3)
        Spacer(Modifier.height(16.dp))
        val host = ip ?: "—"
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            state.ftpPort?.let { p -> AddressRow("FTP", "$host:$p") { copy("ftp://$host:$p", tr("Adresse FTP")) } }
            state.sftpPort?.let { p -> AddressRow("SFTP", "$host:$p") { copy("sftp://$host:$p", tr("Adresse SFTP")) } }
        }
        if (state.error != null) {
            Text(state.error, style = KType.small, color = k.dangerInk, modifier = Modifier.padding(top = 12.dp))
        }
    }

    if (state.ftpPort != null || state.sftpPort != null) KCard(Modifier.padding(top = 12.dp).fillMaxWidth(), radius = 24.dp) {
        CredentialRow(tr("Utilisateur"), prefs.user, onCopy = { copy(prefs.user, tr("Utilisateur")) })
        KDivider(Modifier.padding(start = 20.dp, end = 20.dp))
        CredentialRow(
            tr("Mot de passe"),
            if (showPassword) prefs.password else "•".repeat(prefs.password.length.coerceAtMost(12)),
            onCopy = { copy(prefs.password, tr("Mot de passe")) },
            reveal = showPassword,
            onReveal = { showPassword = !showPassword },
        )
    }
    if (prefs.anonymous && state.ftpPort != null) {
        Text(
            tr("Connexion anonyme FTP active (lecture seule)."), style = KType.small, color = k.ink3,
            modifier = Modifier.padding(top = 8.dp, start = 4.dp),
        )
    }

    Text(
        if (state.clients.isEmpty()) tr("Appareils connectés") else tr("Appareils connectés · %1\$s", state.clients.size),
        style = KType.section, color = k.ink, modifier = Modifier.padding(top = 20.dp),
    )
    Spacer(Modifier.height(10.dp))
    if (state.clients.isEmpty()) {
        Text(tr("Personne pour l’instant. Les appareils apparaissent ici dès qu’ils se connectent."), style = KType.small, color = k.ink3)
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            state.clients.forEach { c ->
                KCard(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.height(64.dp).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(k.accentSoft), contentAlignment = Alignment.Center) {
                            Icon(KIcons.Laptop, null, tint = k.accent, modifier = Modifier.size(22.dp))
                        }
                        Column {
                            Text(c.address, style = KType.bodyStrong, color = k.ink)
                            Text(
                                listOfNotNull(c.protocol, c.software, Fmt.since(c.since, now)).joinToString(" · "),
                                style = KType.small, color = k.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    if (state.events.isNotEmpty()) {
        Text(tr("Activité récente"), style = KType.section, color = k.ink, modifier = Modifier.padding(top = 20.dp))
        Spacer(Modifier.height(6.dp))
        state.events.take(12).forEach { e ->
            Row(
                Modifier.fillMaxWidth().height(52.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(if (e.incoming) k.okSoft else k.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (e.incoming) KIcons.Download else KIcons.Upload, null,
                        tint = if (e.incoming) k.okInk else k.accentInk, modifier = Modifier.size(18.dp),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(e.name, style = KType.labelStrong, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${if (e.incoming) tr("Reçu de %1\$s", e.address) else tr("Envoyé à %1\$s", e.address)} · ${Fmt.size(e.size)} · ${Fmt.ago(e.at, now)}",
                        style = KType.meta, color = k.ink3, maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun SmallAction(label: String, icon: ImageVector, onClick: () -> Unit) {
    val k = K.c
    Row(
        Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(k.accentSoft)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, tint = k.accentInk, modifier = Modifier.size(16.dp))
        Text(label, style = KType.labelStrong, color = k.accentInk)
    }
}

@Composable
private fun AddressRow(tag: String, address: String, onCopy: () -> Unit) {
    val k = K.c
    Row(
        Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(16.dp)).background(k.surface2).padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.width(48.dp).height(26.dp).clip(RoundedCornerShape(8.dp)).background(k.accentSoft), contentAlignment = Alignment.Center) {
            Text(tag, style = KType.meta.copy(fontWeight = KType.labelStrong.fontWeight), color = k.accentInk)
        }
        // Adresse entière, clé comprise : la taille baisse plutôt que de couper après « ? ».
        BasicText(
            ltr(address), Modifier.weight(1f), style = KType.mono.copy(color = k.ink), softWrap = false, maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = KType.mono.fontSize, stepSize = 0.5.sp),
        )
        KIconButton(KIcons.Copy, tr("Copier l’adresse %1\$s", tag), onCopy, iconSize = 20.dp)
    }
}

@Composable
private fun CredentialRow(label: String, value: String, onCopy: () -> Unit, reveal: Boolean? = null, onReveal: (() -> Unit)? = null) {
    val k = K.c
    Row(
        Modifier.fillMaxWidth().height(60.dp).padding(start = 20.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = KType.meta, color = k.ink3)
            Text(value, style = KType.mono, color = k.ink, maxLines = 1)
        }
        if (onReveal != null) {
            KIconButton(if (reveal == true) KIcons.EyeOff else KIcons.Eye, if (reveal == true) tr("Masquer") else tr("Afficher"), onReveal, iconSize = 20.dp)
        }
        KIconButton(KIcons.Copy, tr("Copier : %1\$s", label), onCopy, iconSize = 20.dp)
    }
}
