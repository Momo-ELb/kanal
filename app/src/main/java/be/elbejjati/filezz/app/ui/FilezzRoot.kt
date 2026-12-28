package be.elbejjati.filezz.app.ui

import androidx.compose.runtime.mutableIntStateOf
import be.elbejjati.filezz.app.util.tr
import be.elbejjati.filezz.app.util.trn

import android.app.Activity
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import be.elbejjati.filezz.app.MainActivity
import be.elbejjati.filezz.app.ui.components.FilezzGlyph
import be.elbejjati.filezz.app.ui.components.PrimaryButton
import be.elbejjati.filezz.app.data.DualPaneMode
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.ui.explorer.ExplorerWorkspace
import be.elbejjati.filezz.app.ui.explorer.Source
import be.elbejjati.filezz.app.ui.explorer.WorkspaceViewModel
import be.elbejjati.filezz.app.util.Device
import be.elbejjati.filezz.app.server.LinkHub
import be.elbejjati.filezz.app.ui.link.LinkDeviceScreen
import be.elbejjati.filezz.app.ui.link.PairScreen
import be.elbejjati.filezz.app.ui.link.RemoteScreen
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.foundation.layout.widthIn
import kotlinx.coroutines.delay
import be.elbejjati.filezz.app.ui.home.HomeScreen
import be.elbejjati.filezz.app.ui.home.HomeViewModel
import be.elbejjati.filezz.app.ui.home.Tool
import be.elbejjati.filezz.app.ui.network.NetworkScreen
import be.elbejjati.filezz.app.ui.apps.AppsScreen
import be.elbejjati.filezz.app.ui.rename.BulkRenameScreen
import be.elbejjati.filezz.app.ui.trash.TrashScreen
import be.elbejjati.filezz.app.ui.viewer.ViewerScreen
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.ui.tools.AnalysisScreen
import be.elbejjati.filezz.app.ui.tools.CleanerScreen
import be.elbejjati.filezz.app.ui.tools.DuplicatesScreen
import be.elbejjati.filezz.app.ui.transfer.TransferScreen
import be.elbejjati.filezz.app.ui.transfer.TransferSettingsScreen
import be.elbejjati.filezz.app.util.Perms

enum class Tab(private val labelSrc: () -> String) { HOME({ tr("Accueil") }), FILES({ tr("Fichiers") }), TRANSFER({ tr("Transfert") });
    val label: String get() = labelSrc()
}

/** Écrans plein écran ouverts par-dessus les onglets. */
enum class Overlay { NONE, SERVER_SETTINGS, ANALYSIS, DUPLICATES, CLEANER, NETWORK, TRASH, APPS, VIEWER, BULK_RENAME, PAIR, LINK_DEVICE, LINK_REMOTE, VAULT, BACKUP, BACKUP_FOLDER, SUPPORT }

@Composable
fun FilezzRoot(requestedTab: MutableState<String?>) {
    val context = LocalContext.current
    val activity = context as Activity
    var hasAccess by remember { mutableStateOf(Perms.hasAllFiles(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { hasAccess = Perms.hasAllFiles(context) }

    val legacyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasAccess = Perms.hasAllFiles(context)
    }

    var noSettingsScreen by rememberSaveable { mutableStateOf(false) }
    if (!hasAccess) {
        PermissionScreen(
            adbCommand = if (noSettingsScreen) Perms.adbGrantCommand(context) else null,
            onGrant = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) noSettingsScreen = !Perms.openAllFilesSettings(activity)
                else legacyLauncher.launch(Perms.legacyStoragePermissions)
            },
        )
        return
    }

    // Quick Share : demande d'envoi et progression, par-dessus tous les écrans.
    be.elbejjati.filezz.app.ui.quickshare.QuickShareDialog()
    // Filezz Link : un autre appareil veut s'appairer, son code à taper.
    be.elbejjati.filezz.app.ui.link.PairAskDialog()

    val prefs = remember { Prefs(context) }
    val tv = remember { Device.isTv(context) }
    val config = LocalConfiguration.current
    var dualMode by remember { mutableStateOf(prefs.dualPane) }
    val dual = when (dualMode) {
        DualPaneMode.ALWAYS -> true
        DualPaneMode.NEVER -> false
        DualPaneMode.AUTO -> tv || config.screenWidthDp >= 720
    }
    // TV et grands écrans : barre de navigation à gauche plutôt qu'en bas.
    val rail = tv || config.screenWidthDp >= 840

    val ws: WorkspaceViewModel = viewModel()
    LaunchedEffect(dual) { if (dual) ws.ensureSecondPane() else ws.singlePane() }
    val wsUi by ws.ui.collectAsStateWithLifecycle()
    val explorer = ws.tab(wsUi.activeTab)
    val home: HomeViewModel = viewModel()
    val explorerUi by explorer.ui.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var overlay by rememberSaveable { mutableStateOf(Overlay.NONE) }
    // Contenu des écrans plein écran (chemins : survit à une rotation)
    var viewPaths by rememberSaveable { mutableStateOf(listOf<String>()) }
    var viewIndex by rememberSaveable { mutableIntStateOf(0) }
    var renamePaths by rememberSaveable { mutableStateOf(listOf<String>()) }
    var linkConn by rememberSaveable { mutableStateOf("") }
    // Coffre : éléments choisis dans l'explorateur ; visionneuse ouverte depuis le coffre (Retour y ramène).
    var vaultPending by rememberSaveable { mutableStateOf(listOf<String>()) }
    var viewBack by rememberSaveable { mutableStateOf(Overlay.NONE) }
    var backupAdd by rememberSaveable { mutableStateOf<String?>(null) }
    val vaultStore by be.elbejjati.filezz.app.data.VaultSession.store.collectAsStateWithLifecycle()
    // Coffre refermé pendant qu'une de ses copies est affichée : on revient à l'écran du coffre.
    LaunchedEffect(vaultStore) {
        if (vaultStore == null && overlay == Overlay.VIEWER && viewBack == Overlay.VAULT) overlay = Overlay.VAULT
    }

    LaunchedEffect(requestedTab.value) {
        val r = requestedTab.value
        when {
            r == MainActivity.TAB_TRANSFER -> { tab = Tab.TRANSFER; overlay = Overlay.NONE }
            r == MainActivity.TAB_HOME -> { tab = Tab.HOME; overlay = Overlay.NONE }
            r == MainActivity.TAB_FILES -> { tab = Tab.FILES; overlay = Overlay.NONE }
            r != null && r.startsWith(MainActivity.OPEN_PREFIX) -> {
                explorer.openFromHome(java.io.File(r.removePrefix(MainActivity.OPEN_PREFIX)))
                tab = Tab.FILES
                overlay = Overlay.NONE
            }
        }
        requestedTab.value = null
    }

    val close = { overlay = Overlay.NONE }
    when (overlay) {
        Overlay.NONE -> Unit
        Overlay.SERVER_SETTINGS -> { TransferSettingsScreen(onBack = close); return }
        Overlay.ANALYSIS -> {
            AnalysisScreen(onBack = close, onOpenDir = { explorer.openFromHome(it); overlay = Overlay.NONE; tab = Tab.FILES })
            return
        }
        Overlay.DUPLICATES -> { DuplicatesScreen(onBack = close); return }
        Overlay.CLEANER -> { CleanerScreen(onBack = close); return }
        Overlay.NETWORK -> {
            NetworkScreen(
                onBack = close,
                onOpenServer = { c -> explorer.openRemote(c.id); overlay = Overlay.NONE; tab = Tab.FILES },
                onOpenDevice = { id -> linkConn = id; overlay = Overlay.LINK_DEVICE },
            )
            return
        }
        Overlay.PAIR -> { PairScreen(onBack = close); return }
        Overlay.LINK_DEVICE -> {
            LinkDeviceScreen(
                linkConn,
                onBack = { overlay = Overlay.NETWORK },
                onBrowse = { id -> explorer.openRemote(id); overlay = Overlay.NONE; tab = Tab.FILES },
                onRemote = { overlay = Overlay.LINK_REMOTE },
            )
            return
        }
        Overlay.LINK_REMOTE -> { RemoteScreen(linkConn, onBack = { overlay = Overlay.LINK_DEVICE }); return }
        Overlay.TRASH -> { TrashScreen(onBack = close); return }
        Overlay.APPS -> { AppsScreen(onBack = close); return }
        Overlay.VIEWER -> {
            if (viewPaths.isEmpty()) SideEffect { overlay = Overlay.NONE }
            else {
                ViewerScreen(viewPaths.map { java.io.File(it) }, viewIndex, onBack = { overlay = viewBack; viewBack = Overlay.NONE })
                return
            }
        }
        Overlay.VAULT -> {
            be.elbejjati.filezz.app.ui.vault.VaultScreen(
                pending = vaultPending,
                onPendingTaken = { vaultPending = emptyList() },
                onBack = close,
                onView = { f ->
                    viewPaths = listOf(f.absolutePath)
                    viewIndex = 0
                    viewBack = Overlay.VAULT
                    overlay = Overlay.VIEWER
                },
            )
            return
        }
        Overlay.BACKUP -> {
            be.elbejjati.filezz.app.ui.backup.BackupScreen(
                addPath = backupAdd,
                onPathTaken = { backupAdd = null },
                onBack = close,
                onChooseFolder = { overlay = Overlay.BACKUP_FOLDER },
            )
            return
        }
        Overlay.SUPPORT -> { be.elbejjati.filezz.app.ui.support.SupportScreen(onBack = close); return }
        Overlay.BACKUP_FOLDER -> {
            val backupVm: be.elbejjati.filezz.app.ui.backup.BackupViewModel = viewModel()
            be.elbejjati.filezz.app.ui.backup.BackupFolderScreen(
                onBack = { overlay = Overlay.BACKUP },
                onChosen = { id, dir -> backupVm.setDestination(id, dir); overlay = Overlay.BACKUP },
                onOpenNetwork = { overlay = Overlay.NETWORK },
            )
            return
        }
        Overlay.BULK_RENAME -> {
            if (renamePaths.isEmpty()) SideEffect { overlay = Overlay.NONE }
            else {
                BulkRenameScreen(
                    renamePaths.map { java.io.File(it) },
                    onBack = close,
                    onDone = { overlay = Overlay.NONE; explorer.load(showSpinner = false) },
                )
                return
            }
        }
    }

    BackHandler(enabled = tab == Tab.TRANSFER) { tab = Tab.HOME }

    val content: @Composable () -> Unit = {
            when (tab) {
                Tab.HOME -> HomeScreen(
                    vm = home,
                    showHidden = explorerUi.showHidden,
                    foldersFirst = explorerUi.foldersFirst,
                    onShowHidden = explorer::setShowHidden,
                    onFoldersFirst = explorer::setFoldersFirst,
                    dualPane = dualMode,
                    onDualPane = { prefs.dualPane = it; dualMode = it },
                    onOpenDir = { explorer.openFromHome(it); tab = Tab.FILES },
                    onOpenCategory = { explorer.openCategory(it); tab = Tab.FILES },
                    onSearch = {
                        explorer.openFromHome(be.elbejjati.filezz.app.data.Storage.internalRoot)
                        explorer.openSearch()
                        tab = Tab.FILES
                    },
                    onTool = { t ->
                        overlay = when (t) {
                            Tool.ANALYSIS -> Overlay.ANALYSIS
                            Tool.DUPLICATES -> Overlay.DUPLICATES
                            Tool.CLEANER -> Overlay.CLEANER
                            Tool.NETWORK -> Overlay.NETWORK
                            Tool.TRASH -> Overlay.TRASH
                            Tool.APPS -> Overlay.APPS
                            Tool.VAULT -> Overlay.VAULT
                            Tool.BACKUP -> Overlay.BACKUP
                            Tool.SUPPORT -> Overlay.SUPPORT
                        }
                    },
                )
                Tab.FILES -> ExplorerWorkspace(
                    ws,
                    dual = dual,
                    onExit = { src ->
                        if (src is Source.Remote) overlay = Overlay.NETWORK
                        else tab = Tab.HOME
                    },
                    onOpenNetwork = { overlay = Overlay.NETWORK },
                    onView = { files, index ->
                        viewPaths = files.map { it.absolutePath }
                        viewIndex = index
                        overlay = Overlay.VIEWER
                    },
                    onBulkRename = { files ->
                        renamePaths = files.map { it.absolutePath }
                        overlay = Overlay.BULK_RENAME
                    },
                    onVault = { files ->
                        val vaultDir = be.elbejjati.filezz.app.data.VaultSession.dir.absolutePath
                        vaultPending = files.map { it.absolutePath }.filterNot { it == vaultDir || it.startsWith("$vaultDir/") }
                        overlay = Overlay.VAULT
                    },
                    onBackupDir = { dir ->
                        backupAdd = dir.absolutePath
                        overlay = Overlay.BACKUP
                    },
                )
                Tab.TRANSFER -> TransferScreen(onOpenSettings = { overlay = Overlay.SERVER_SETTINGS }, onPair = { overlay = Overlay.PAIR })
            }
    }

    // Filezz Link : fichiers reçus d'un appareil appairé, télécommande en cours.
    val withBanners: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize()) {
            content()
            LinkBanners(onOpen = { dir -> explorer.openFromHome(dir); tab = Tab.FILES })
        }
    }
    if (rail) {
        Row(Modifier.fillMaxSize().background(K.c.bg)) {
            NavRail(tab) { tab = it }
            Box(Modifier.weight(1f).fillMaxHeight()) { withBanners() }
        }
    } else {
        Column(Modifier.fillMaxSize().background(K.c.bg)) {
            Box(Modifier.weight(1f).fillMaxWidth()) { withBanners() }
            if (!(tab == Tab.FILES && explorerUi.selectionMode)) {
                BottomNav(tab) { tab = it }
            }
        }
    }
}

@Composable
private fun LinkBanners(onOpen: (java.io.File) -> Unit) {
    val k = K.c
    val received by LinkHub.received.collectAsStateWithLifecycle()
    val remote by LinkHub.remote.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(received, remote) {
        while (true) {
            now = System.currentTimeMillis()
            val r = received
            if (r != null && now - r.at > 12_000) LinkHub.consumeReceived()
            delay(1000)
        }
    }
    Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        val rem = remote
        if (rem != null && now - rem.at < 8_000) {
            Row(
                Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 12.dp).height(32.dp).clip(RoundedCornerShape(16.dp))
                    .background(k.cats.getValue(be.elbejjati.filezz.app.data.Kind.AUDIO).first).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val fg = k.cats.getValue(be.elbejjati.filezz.app.data.Kind.AUDIO).second
                Icon(KIcons.Remote, null, tint = fg, modifier = Modifier.size(16.dp))
                Text(tr("Télécommande : %1\$s", rem.from), style = KType.smallStrong, color = fg)
            }
        }
        val r = received
        if (r != null) {
            Row(
                Modifier.align(Alignment.BottomEnd).padding(16.dp).widthIn(max = 420.dp).clip(RoundedCornerShape(20.dp))
                    .background(k.ink).padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(KIcons.Download, null, tint = k.bg, modifier = Modifier.size(22.dp))
                Column(Modifier.weight(1f, fill = false)) {
                    Text(
                        tr("%1\$s de %2\$s", trn(r.count, tr("1 fichier reçu"), tr("%1\$s fichiers reçus", r.count)), r.from),
                        style = KType.bodyStrong, color = k.bg,
                    )
                    Text(r.folder, style = KType.small, color = k.bg.copy(alpha = 0.75f))
                }
                Row(
                    Modifier.height(40.dp).clip(RoundedCornerShape(12.dp)).background(k.accent)
                        .clickable(role = Role.Button) { LinkHub.consumeReceived(); onOpen(java.io.File(r.dir)) }.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) { Text(tr("Ouvrir"), style = KType.labelStrong, color = k.onAccent) }
            }
        }
    }
}

private fun tabIcon(t: Tab) = when (t) {
    Tab.HOME -> KIcons.Home
    Tab.FILES -> KIcons.Folder
    Tab.TRANSFER -> KIcons.Wifi
}

/** Navigation à gauche (TV, tablette en paysage) : icônes et libellés, gros éléments faciles à viser au D-pad. */
@Composable
private fun NavRail(current: Tab, onSelect: (Tab) -> Unit) {
    val k = K.c
    Row(Modifier.fillMaxHeight()) {
        Column(
            Modifier.fillMaxHeight().width(96.dp).background(k.surface).statusBarsPadding().navigationBarsPadding().padding(vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilezzGlyph(40.dp, ring = k.surface)
            Spacer(Modifier.height(16.dp))
            Tab.entries.forEach { t ->
                val on = t == current
                Column(
                    Modifier
                        .width(80.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (on) k.accentSoft else k.surface)
                        .clickable(role = Role.Tab, onClickLabel = t.label) { onSelect(t) }
                        .padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(tabIcon(t), t.label, tint = if (on) k.accentInk else k.ink2, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.height(4.dp))
                    Text(t.label, style = if (on) KType.tab.copy(fontWeight = KType.labelStrong.fontWeight) else KType.tab, color = if (on) k.ink else k.ink2)
                }
            }
        }
        Box(Modifier.fillMaxHeight().width(1.dp).background(k.border))
    }
}

@Composable
private fun BottomNav(current: Tab, onSelect: (Tab) -> Unit) {
    val k = K.c
    Column(Modifier.fillMaxWidth().background(k.surface)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(k.border))
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(top = 10.dp, bottom = 10.dp, start = 12.dp, end = 12.dp),
            horizontalArrangement = Arrangement.SpaceAround,
        ) {
            Tab.entries.forEach { t ->
                val on = t == current
                val icon = tabIcon(t)
                Column(
                    Modifier
                        .width(96.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(role = Role.Tab, onClickLabel = t.label) { onSelect(t) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(width = 64.dp, height = 32.dp).clip(RoundedCornerShape(16.dp))
                            .background(if (on) k.accentSoft else k.surface),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, t.label, tint = if (on) k.accentInk else k.ink2, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(t.label, style = if (on) KType.tab.copy(fontWeight = KType.labelStrong.fontWeight) else KType.tab, color = if (on) k.ink else k.ink2)
                }
            }
        }
    }
}

@Composable
private fun PermissionScreen(adbCommand: String?, onGrant: () -> Unit) {
    val k = K.c
    Column(
        Modifier.fillMaxSize().background(k.surface).statusBarsPadding().navigationBarsPadding().padding(24.dp),
    ) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().padding(top = 32.dp).height(240.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(width = 220.dp, height = 176.dp).clip(RoundedCornerShape(40.dp)).background(k.accentSoft))
                FilezzGlyph(150.dp, ring = k.accentSoft)
                Box(
                    Modifier.offset(x = 90.dp, y = 62.dp).size(56.dp).clip(CircleShape).background(k.surface).padding(4.dp)
                        .clip(CircleShape).background(k.ok),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(KIcons.Lock, null, tint = k.surface, modifier = Modifier.size(24.dp))
                }
            }
            Text(
                tr("Filezz a besoin d’accéder à tes fichiers"),
                style = KType.display, color = k.ink, modifier = Modifier.padding(top = 40.dp),
            )
            Text(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                    tr("Android demande l’autorisation « Accès à tous les fichiers » pour qu’un explorateur puisse parcourir, copier et partager ton stockage.")
                else
                    tr("Android demande l’accès au stockage pour qu’un explorateur puisse parcourir, copier et partager tes fichiers."),
                style = KType.text.copy(fontSize = KType.body.fontSize, lineHeight = KType.body.lineHeight * 1.1f),
                color = k.ink2, modifier = Modifier.padding(top = 12.dp),
            )
            Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    tr("Tes fichiers restent sur ton téléphone"),
                    tr("Aucune publicité, aucun traceur"),
                    tr("Le serveur Wi-Fi ne démarre que si tu le lances"),
                ).forEach { line ->
                    Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(32.dp).clip(CircleShape).background(k.okSoft), contentAlignment = Alignment.Center) {
                            Icon(KIcons.Check, null, tint = k.okInk, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(line, style = KType.label, color = k.ink)
                    }
                }
            }
        }
        if (adbCommand != null) {
            // Beaucoup de TV Android n'ont pas l'écran « Accès à tous les fichiers ».
            Column(
                Modifier.padding(top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(k.accentSoft).padding(16.dp),
            ) {
                Text(tr("Cet appareil n’a pas l’écran d’autorisation"), style = KType.labelStrong, color = k.accentInk)
                Text(
                    tr("Depuis un PC sur le même réseau, active le débogage ADB de l’appareil puis tape :"),
                    style = KType.small, color = k.accentInk, modifier = Modifier.padding(top = 4.dp),
                )
                Text(adbCommand, style = KType.mono, color = k.ink, modifier = Modifier.padding(top = 8.dp))
                Text(tr("Reviens ensuite dans Filezz."), style = KType.small, color = k.accentInk, modifier = Modifier.padding(top = 8.dp))
            }
        }
        PrimaryButton(tr("Autoriser l’accès"), onGrant, modifier = Modifier.padding(top = 16.dp))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Text(
                tr("Dans l’écran qui s’ouvre, active « Autoriser l’accès pour gérer tous les fichiers », puis reviens ici."),
                style = KType.small, color = k.ink3, modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}
