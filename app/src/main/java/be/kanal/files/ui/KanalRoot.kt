package be.kanal.files.ui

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import be.kanal.files.MainActivity
import be.kanal.files.ui.components.KanalGlyph
import be.kanal.files.ui.components.PrimaryButton
import be.kanal.files.ui.explorer.ExplorerScreen
import be.kanal.files.ui.explorer.ExplorerViewModel
import be.kanal.files.ui.explorer.Source
import be.kanal.files.ui.home.HomeScreen
import be.kanal.files.ui.home.HomeViewModel
import be.kanal.files.ui.home.Tool
import be.kanal.files.ui.network.NetworkScreen
import be.kanal.files.ui.apps.AppsScreen
import be.kanal.files.ui.rename.BulkRenameScreen
import be.kanal.files.ui.trash.TrashScreen
import be.kanal.files.ui.viewer.ViewerScreen
import be.kanal.files.ui.theme.K
import be.kanal.files.ui.theme.KIcons
import be.kanal.files.ui.theme.KType
import be.kanal.files.ui.tools.AnalysisScreen
import be.kanal.files.ui.tools.CleanerScreen
import be.kanal.files.ui.tools.DuplicatesScreen
import be.kanal.files.ui.transfer.TransferScreen
import be.kanal.files.ui.transfer.TransferSettingsScreen
import be.kanal.files.util.Perms

enum class Tab(val label: String) { HOME("Accueil"), FILES("Fichiers"), TRANSFER("Transfert") }

/** Écrans plein écran ouverts par-dessus les onglets. */
enum class Overlay { NONE, SERVER_SETTINGS, ANALYSIS, DUPLICATES, CLEANER, NETWORK, TRASH, APPS, VIEWER, BULK_RENAME }

@Composable
fun KanalRoot(requestedTab: MutableState<String?>) {
    val context = LocalContext.current
    val activity = context as Activity
    var hasAccess by remember { mutableStateOf(Perms.hasAllFiles(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { hasAccess = Perms.hasAllFiles(context) }

    val legacyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasAccess = Perms.hasAllFiles(context)
    }

    if (!hasAccess) {
        PermissionScreen(onGrant = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Perms.openAllFilesSettings(activity)
            else legacyLauncher.launch(Perms.legacyStoragePermissions)
        })
        return
    }

    val explorer: ExplorerViewModel = viewModel()
    val home: HomeViewModel = viewModel()
    val explorerUi by explorer.ui.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var overlay by rememberSaveable { mutableStateOf(Overlay.NONE) }
    // Contenu des écrans plein écran (chemins : survit à une rotation)
    var viewPaths by rememberSaveable { mutableStateOf(listOf<String>()) }
    var viewIndex by rememberSaveable { mutableStateOf(0) }
    var renamePaths by rememberSaveable { mutableStateOf(listOf<String>()) }

    LaunchedEffect(requestedTab.value) {
        if (requestedTab.value == MainActivity.TAB_TRANSFER) {
            tab = Tab.TRANSFER
            overlay = Overlay.NONE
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
                onOpenServer = { s -> explorer.openSmb(s.id); overlay = Overlay.NONE; tab = Tab.FILES },
            )
            return
        }
        Overlay.TRASH -> { TrashScreen(onBack = close); return }
        Overlay.APPS -> { AppsScreen(onBack = close); return }
        Overlay.VIEWER -> {
            if (viewPaths.isEmpty()) SideEffect { overlay = Overlay.NONE }
            else {
                ViewerScreen(viewPaths.map { java.io.File(it) }, viewIndex, onBack = close)
                return
            }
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

    Column(Modifier.fillMaxSize().background(K.c.bg)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                Tab.HOME -> HomeScreen(
                    vm = home,
                    showHidden = explorerUi.showHidden,
                    foldersFirst = explorerUi.foldersFirst,
                    onShowHidden = explorer::setShowHidden,
                    onFoldersFirst = explorer::setFoldersFirst,
                    onOpenDir = { explorer.openFromHome(it); tab = Tab.FILES },
                    onOpenCategory = { explorer.openCategory(it); tab = Tab.FILES },
                    onSearch = {
                        explorer.openFromHome(be.kanal.files.data.Storage.internalRoot)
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
                        }
                    },
                )
                Tab.FILES -> ExplorerScreen(
                    explorer,
                    onExit = { src ->
                        if (src is Source.Smb) overlay = Overlay.NETWORK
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
                )
                Tab.TRANSFER -> TransferScreen(onOpenSettings = { overlay = Overlay.SERVER_SETTINGS })
            }
        }
        if (!(tab == Tab.FILES && explorerUi.selectionMode)) {
            BottomNav(tab) { tab = it }
        }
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
                val icon = when (t) {
                    Tab.HOME -> KIcons.Home
                    Tab.FILES -> KIcons.Folder
                    Tab.TRANSFER -> KIcons.Wifi
                }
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
private fun PermissionScreen(onGrant: () -> Unit) {
    val k = K.c
    Column(
        Modifier.fillMaxSize().background(k.surface).statusBarsPadding().navigationBarsPadding().padding(24.dp),
    ) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().padding(top = 32.dp).height(240.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(width = 220.dp, height = 176.dp).clip(RoundedCornerShape(40.dp)).background(k.accentSoft))
                KanalGlyph(150.dp, ring = k.accentSoft)
                Box(
                    Modifier.offset(x = 90.dp, y = 62.dp).size(56.dp).clip(CircleShape).background(k.surface).padding(4.dp)
                        .clip(CircleShape).background(k.ok),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(KIcons.Lock, null, tint = k.surface, modifier = Modifier.size(24.dp))
                }
            }
            Text(
                "Kanal a besoin d’accéder à tes fichiers",
                style = KType.display, color = k.ink, modifier = Modifier.padding(top = 40.dp),
            )
            Text(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                    "Android demande l’autorisation « Accès à tous les fichiers » pour qu’un explorateur puisse parcourir, copier et partager ton stockage."
                else
                    "Android demande l’accès au stockage pour qu’un explorateur puisse parcourir, copier et partager tes fichiers.",
                style = KType.text.copy(fontSize = KType.body.fontSize, lineHeight = KType.body.lineHeight * 1.1f),
                color = k.ink2, modifier = Modifier.padding(top = 12.dp),
            )
            Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "Tes fichiers restent sur ton téléphone",
                    "Aucune publicité, aucun traceur",
                    "Le serveur Wi-Fi ne démarre que si tu le lances",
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
        PrimaryButton("Autoriser l’accès", onGrant, modifier = Modifier.padding(top = 16.dp))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Text(
                "Dans l’écran qui s’ouvre, active « Autoriser l’accès pour gérer tous les fichiers », puis reviens ici.",
                style = KType.small, color = k.ink3, modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}
