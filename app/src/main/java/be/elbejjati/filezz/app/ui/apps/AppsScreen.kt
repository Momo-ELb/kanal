@file:OptIn(ExperimentalMaterial3Api::class)

package be.elbejjati.filezz.app.ui.apps

import be.elbejjati.filezz.app.util.tr

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.LruCache
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import be.elbejjati.filezz.app.data.InstalledApp
import be.elbejjati.filezz.app.ui.components.KDivider
import be.elbejjati.filezz.app.ui.components.KIconButton
import be.elbejjati.filezz.app.ui.components.rememberKeyboardOnClick
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.ui.tools.ToolHeader
import be.elbejjati.filezz.app.util.Fmt
import be.elbejjati.filezz.app.util.Intents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val icons = LruCache<String, ImageBitmap>(160)

@Composable
private fun AppIcon(packageName: String, size: Dp, radius: Dp) {
    val context = LocalContext.current
    val k = K.c
    val bmp by produceState(icons.get(packageName), packageName) {
        if (value == null) value = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getApplicationIcon(packageName).toBitmap(144, 144).asImageBitmap().also { icons.put(packageName, it) }
            }.getOrNull()
        }
    }
    Box(Modifier.size(size).clip(RoundedCornerShape(radius)).background(k.surface2), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) Image(b, null, modifier = Modifier.size(size))
        else Icon(KIcons.Apk, null, tint = k.ink3, modifier = Modifier.size(size * 0.5f))
    }
}

/** Gestionnaire d'apps : apps installées, extraction et partage de l'APK, infos, désinstallation. */
@Composable
fun AppsScreen(onBack: () -> Unit, vm: AppsViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val k = K.c
    val context = LocalContext.current
    var selected by remember { mutableStateOf<InstalledApp?>(null) }
    var sortMenu by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.load() } // après une désinstallation
    BackHandler { if (ui.searching) vm.setSearching(false) else onBack() }
    LaunchedEffect(ui.message) { ui.message?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show(); vm.consumeMessage() } }
    LaunchedEffect(ui.share) { ui.share?.let { Intents.share(context, listOf(it)); vm.consumeShare() } }

    Column(Modifier.fillMaxSize().background(k.surface).statusBarsPadding()) {
        if (ui.searching) {
            val focus = remember { FocusRequester() }
            val kb = rememberKeyboardOnClick()
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                KIconButton(KIcons.Back, tr("Fermer la recherche"), { vm.setSearching(false) }, tint = k.ink)
                Box(Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(14.dp)).background(k.surface2).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                    if (ui.query.isEmpty()) Text(tr("Rechercher une app"), style = KType.label, color = k.ink3)
                    BasicTextField(
                        ui.query, vm::setQuery, singleLine = true, textStyle = KType.label.copy(color = k.ink), cursorBrush = SolidColor(k.accent),
                        readOnly = kb.readOnly, interactionSource = kb.interactionSource,
                        modifier = kb.modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = tr("Nom de l’app") },
                    )
                }
            }
        } else {
            val shownSize = ui.all.filter { it.system == (ui.filter == AppFilter.SYSTEM) }.sumOf { it.apkSize }
            ToolHeader(tr("Apps"), if (ui.loading) tr("Chargement…") else tr("%1\$s apps · %2\$s", ui.userCount, Fmt.size(shownSize)), onBack) {
                KIconButton(KIcons.Search, tr("Rechercher une app"), { vm.setSearching(true) })
            }
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Chip(tr("Par toi · %1\$s", ui.userCount), ui.filter == AppFilter.USER) { vm.setFilter(AppFilter.USER) }
            Chip(tr("Système · %1\$s", ui.systemCount), ui.filter == AppFilter.SYSTEM) { vm.setFilter(AppFilter.SYSTEM) }
            Box {
                Chip(tr("Tri : %1\$s", ui.sort.label), false) { sortMenu = true }
                DropdownMenu(sortMenu, { sortMenu = false }, containerColor = k.surface) {
                    AppSort.entries.forEach { s -> DropdownMenuItem(text = { Text(s.label, style = KType.label) }, onClick = { vm.setSort(s); sortMenu = false }) }
                }
            }
        }
        if (ui.loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = k.accent, strokeWidth = 3.dp, modifier = Modifier.size(36.dp)) }
        } else {
            val shown = ui.shown
            if (shown.isEmpty()) {
                Text(if (ui.query.isNotBlank()) tr("Aucune app ne correspond à « %1\$s »", ui.query) else tr("Aucune app"), style = KType.small, color = k.ink3, modifier = Modifier.padding(24.dp))
            }
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(shown, key = { it.packageName }) { a ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp).clip(RoundedCornerShape(16.dp))
                            .clickable(role = Role.Button, onClickLabel = tr("Actions pour %1\$s", a.label)) { selected = a }
                            .padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        AppIcon(a.packageName, 44.dp, 14.dp)
                        Column(Modifier.weight(1f)) {
                            Text(a.label, style = KType.body, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(a.versionName.takeIf { it.isNotBlank() }?.let { "v$it" }, Fmt.size(a.apkSize), tr("installée %1\$s", Fmt.date(a.installedAt))).joinToString(" · "),
                                style = KType.meta, color = k.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    selected?.let { a ->
        AppSheet(
            a,
            busy = ui.busy,
            onDismiss = { selected = null },
            onExtract = { vm.extract(a) },
            onShare = { vm.share(a) },
            onOpen = {
                context.packageManager.getLaunchIntentForPackage(a.packageName)?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    ?: Toast.makeText(context, tr("Cette app ne s’ouvre pas depuis un lanceur"), Toast.LENGTH_SHORT).show()
            },
            onInfo = {
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${a.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            },
            onUninstall = if (a.system) null else ({
                selected = null
                runCatching {
                    @Suppress("DEPRECATION")
                    context.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${a.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }),
        )
    }
}

@Composable
private fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    val k = K.c
    Box(
        Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(if (on) k.accentSoft else k.surface)
            .border(1.dp, if (on) k.accent else k.border, RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = KType.smallStrong, color = if (on) k.accentInk else k.ink2, maxLines = 1) }
}

@Composable
private fun AppSheet(
    a: InstalledApp,
    busy: String?,
    onDismiss: () -> Unit,
    onExtract: () -> Unit,
    onShare: () -> Unit,
    onOpen: () -> Unit,
    onInfo: () -> Unit,
    onUninstall: (() -> Unit)?,
) {
    val k = K.c
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun close(then: () -> Unit) { scope.launch { state.hide() }.invokeOnCompletion { onDismiss(); then() } }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = k.surface, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Column(Modifier.navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                AppIcon(a.packageName, 56.dp, 18.dp)
                Column(Modifier.weight(1f)) {
                    Text(a.label, style = KType.sheetTitle, color = k.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(a.packageName + (if (a.versionName.isNotBlank()) " · v${a.versionName}" else ""), style = KType.meta.copy(fontFamily = KType.mono.fontFamily), color = k.ink3, maxLines = 2)
                }
            }
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stat(Fmt.size(a.apkSize), if (a.splits.isEmpty()) "APK" else tr("APK (%1\$s parties)", a.splits.size + 1), Modifier.weight(1f))
                Stat(Fmt.date(a.installedAt), tr("Installée"), Modifier.weight(1f))
                Stat(Fmt.date(a.updatedAt), tr("Mise à jour"), Modifier.weight(1f))
            }
            if (busy != null) {
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(color = k.accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Text(busy, style = KType.small, color = k.ink2)
                }
            }
            Spacer(Modifier.height(8.dp))
            SheetAction(KIcons.Download, tr("Extraire l’APK"), tr("Enregistré dans Download/Filezz")) { onExtract() }
            SheetAction(KIcons.Share, tr("Partager l’APK"), tr("Envoyer le fichier d’installation")) { onShare() }
            SheetAction(KIcons.External, tr("Ouvrir l’app"), null) { close(onOpen) }
            SheetAction(KIcons.Info, tr("Infos de l’app"), tr("Autorisations, stockage, notifications")) { close(onInfo) }
            if (onUninstall != null) {
                KDivider(Modifier.padding(vertical = 4.dp))
                SheetAction(KIcons.Uninstall, tr("Désinstaller"), tr("Android te demande de confirmer"), danger = true) { onUninstall() }
            }
        }
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
    val k = K.c
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(k.surface2).padding(vertical = 10.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = KType.labelStrong, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = KType.meta, color = k.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SheetAction(icon: ImageVector, label: String, sub: String?, danger: Boolean = false, onClick: () -> Unit) {
    val k = K.c
    val col = if (danger) k.dangerInk else k.ink
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(if (danger) k.dangerSoft else k.surface2), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = col, modifier = Modifier.size(20.dp))
        }
        Column {
            Text(label, style = KType.bodyStrong, color = col)
            if (sub != null) Text(sub, style = KType.meta, color = k.ink3)
        }
    }
}
