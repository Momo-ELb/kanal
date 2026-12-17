package be.elbejjati.filezz.app.ui.tools

import be.elbejjati.filezz.app.util.tr
import be.elbejjati.filezz.app.util.trn

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import be.elbejjati.filezz.app.data.DupGroup
import be.elbejjati.filezz.app.data.FileItem
import be.elbejjati.filezz.app.data.JunkKind
import be.elbejjati.filezz.app.data.KeepPolicy
import be.elbejjati.filezz.app.data.Kind
import be.elbejjati.filezz.app.data.Storage
import be.elbejjati.filezz.app.ui.components.FileThumb
import be.elbejjati.filezz.app.ui.components.KCard
import be.elbejjati.filezz.app.ui.components.KDivider
import be.elbejjati.filezz.app.ui.components.KIconButton
import be.elbejjati.filezz.app.ui.components.KindTile
import be.elbejjati.filezz.app.ui.components.PrimaryButton
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.util.Fmt
import be.elbejjati.filezz.app.util.Intents
import java.io.File

// ---------------------------------------------------------------------------------------------
// Éléments communs
// ---------------------------------------------------------------------------------------------

@Composable
fun ToolHeader(title: String, subtitle: String?, onBack: () -> Unit, action: (@Composable () -> Unit)? = null) {
    val k = K.c
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp, end = 8.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        KIconButton(KIcons.Back, tr("Retour"), onBack, tint = k.ink)
        Column(Modifier.weight(1f)) {
            Text(title, style = KType.title, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = KType.meta, color = k.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        action?.invoke()
    }
}

@Composable
private fun Scanning(text: String, detail: String?, fraction: Float? = null) {
    val k = K.c
    Column(Modifier.fillMaxWidth().padding(top = 80.dp, start = 32.dp, end = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = k.accent, strokeWidth = 3.dp, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(20.dp))
        Text(text, style = KType.bodyStrong, color = k.ink, textAlign = TextAlign.Center)
        if (detail != null) Text(detail, style = KType.small, color = k.ink3, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (fraction != null) {
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(
                progress = { fraction.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = k.accent, trackColor = k.surface2, drawStopIndicator = {},
            )
        }
    }
}

@Composable
private fun Toasts(message: String?, consume: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(message) {
        if (message != null) {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            consume()
        }
    }
}

@Composable
private fun CheckBox(checked: Boolean, label: String, onToggle: () -> Unit) {
    val k = K.c
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(role = Role.Checkbox, onClickLabel = label, onClick = onToggle)
            .semantics { contentDescription = label; stateDescription = if (checked) tr("coché") else tr("non coché") },
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            Box(Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(k.accent), contentAlignment = Alignment.Center) {
                Icon(KIcons.Check, null, tint = k.onAccent, modifier = Modifier.size(16.dp))
            }
        } else {
            Box(Modifier.size(20.dp).clip(RoundedCornerShape(7.dp)).border(2.dp, k.off, RoundedCornerShape(7.dp)))
        }
    }
}

@Composable
private fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val k = K.c
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = k.surface,
        shape = RoundedCornerShape(24.dp),
        title = { Text(title, style = KType.title, color = k.ink) },
        text = { Text(text, style = KType.text, color = k.ink2) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, style = KType.labelStrong, color = k.dangerInk) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler"), style = KType.label, color = k.ink2) } },
    )
}

private fun filesCount(n: Int) = trn(n, tr("%1\$s fichier", n), tr("%1\$s fichiers", "%,d".format(java.util.Locale.FRENCH, n).replace('\u202F', ' ').replace('\u00A0', ' ')))

private fun relativeFolder(f: File): String {
    val root = Storage.internalRoot.absolutePath
    val parent = f.parentFile?.absolutePath ?: return "/"
    return parent.removePrefix(root).trim('/').ifEmpty { tr("Stockage interne") }
}

// ---------------------------------------------------------------------------------------------
// Analyse du stockage
// ---------------------------------------------------------------------------------------------

private data class Segment(val label: String, val bytes: Long, val color: Color)

@Composable
fun AnalysisScreen(onBack: () -> Unit, onOpenDir: (File) -> Unit, vm: AnalysisViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val k = K.c
    val context = LocalContext.current
    BackHandler(onBack = onBack)
    LaunchedEffect(Unit) { if (ui.result == null && !ui.scanning) vm.start() }
    Toasts(ui.message, vm::consumeMessage)
    var showAll by remember { mutableStateOf(false) }
    var deleteFor by remember { mutableStateOf<FileItem?>(null) }

    Column(Modifier.fillMaxSize().background(k.bg).statusBarsPadding()) {
        val r = ui.result
        ToolHeader(
            tr("Analyse du stockage"),
            when {
                ui.scanning -> tr("Analyse en cours… %1\$s", filesCount(ui.files))
                r != null -> tr("Stockage interne · %1\$s", filesCount(r.fileCount))
                else -> null
            },
            onBack,
        ) { KIconButton(KIcons.Refresh, tr("Relancer l’analyse"), { vm.start() }, enabled = !ui.scanning) }

        if (r == null) {
            Scanning(tr("Analyse du stockage…"), if (ui.current.isNotEmpty()) "${filesCount(ui.files)} · ${ui.current}" else filesCount(ui.files))
            return@Column
        }
        val vol = ui.volume
        val used = vol?.used ?: r.scannedBytes
        val order = listOf(Kind.VIDEO, Kind.IMAGE, Kind.ARCHIVE, Kind.AUDIO, Kind.APK, Kind.DOC, Kind.OTHER)
        val labels = mapOf(Kind.VIDEO to tr("Vidéos"), Kind.IMAGE to tr("Images"), Kind.ARCHIVE to tr("Archives"), Kind.AUDIO to tr("Audio"), Kind.APK to "APK", Kind.DOC to tr("Documents"), Kind.OTHER to tr("Autres"))
        val segments = order.map { Segment(labels.getValue(it), r.byKind[it] ?: 0L, k.cats[it]?.second ?: k.ink2) } +
            Segment(tr("Système"), (used - r.scannedBytes).coerceAtLeast(0), k.off)

        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp)) {
            item {
                KCard(Modifier.padding(top = 12.dp).fillMaxWidth(), radius = 24.dp, padding = 20.dp) {
                    Donut(segments, center = Fmt.size(used), sub = vol?.let { tr("sur %1\$s", Fmt.size(it.total)) } ?: tr("analysés"))
                    Spacer(Modifier.height(16.dp))
                    segments.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            pair.forEach { s -> LegendItem(s, Modifier.weight(1f)) }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            if (r.topFolders.isNotEmpty()) {
                item { Text(tr("Dossiers les plus lourds"), style = KType.section, color = k.ink, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp)) }
                val max = r.topFolders.first().bytes.coerceAtLeast(1)
                items(r.topFolders.take(5), key = { "f" + it.dir.path }) { f ->
                    Row(
                        Modifier.fillMaxWidth().height(56.dp).clickable(role = Role.Button) { onOpenDir(f.dir) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        KindTile(Kind.DIR, 40.dp, 12.dp, 20.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row {
                                Text(f.dir.name, style = KType.labelStrong, color = k.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(Fmt.size(f.bytes), style = KType.label, color = k.ink2)
                            }
                            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(k.surface2)) {
                                Box(Modifier.fillMaxHeight().fillMaxWidth(f.bytes.toFloat() / max).clip(RoundedCornerShape(3.dp)).background(k.accent))
                            }
                        }
                    }
                }
            }
            if (r.largest.isNotEmpty()) {
                item { Text(tr("Plus gros fichiers"), style = KType.section, color = k.ink, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp)) }
                items(if (showAll) r.largest else r.largest.take(3), key = { "l" + it.path }) { f ->
                    Row(
                        Modifier.fillMaxWidth().height(60.dp).clickable(role = Role.Button) { Intents.open(context, f.file) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        FileThumb(f, 40.dp, 12.dp, 20.dp)
                        Column(Modifier.weight(1f)) {
                            Text(f.name, style = KType.labelStrong, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${Fmt.size(f.size)} · ${relativeFolder(f.file)}", style = KType.meta, color = k.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        KIconButton(KIcons.Trash, tr("Supprimer %1\$s", f.name), { deleteFor = f }, tint = k.ink3, iconSize = 20.dp)
                    }
                }
                if (!showAll && r.largest.size > 3) item {
                    Row(
                        Modifier.fillMaxWidth().height(44.dp).clickable(role = Role.Button) { showAll = true },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(tr("Voir les %1\$s plus gros fichiers", r.largest.size), style = KType.labelStrong, color = k.accentInk)
                        Icon(KIcons.Chevron, null, tint = k.accentInk, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
    deleteFor?.let { f ->
        ConfirmDialog(
            tr("Supprimer « %1\$s » ?", f.name), tr("%1\$s seront libérés. La suppression est définitive.", Fmt.size(f.size)), tr("Supprimer"),
            onDismiss = { deleteFor = null }, onConfirm = { vm.delete(f); deleteFor = null },
        )
    }
}

@Composable
private fun Donut(segments: List<Segment>, center: String, sub: String) {
    val k = K.c
    val total = segments.sumOf { it.bytes }.coerceAtLeast(1)
    val description = segments.filter { it.bytes > 0 }.joinToString(", ") { "${it.label} ${Fmt.size(it.bytes)}" }
    Box(Modifier.fillMaxWidth().height(180.dp).semantics { contentDescription = tr("Répartition : %1\$s", description) }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(180.dp)) {
            val strokePx = 22.dp.toPx()
            val inset = strokePx / 2
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            var start = -90f
            val gap = if (segments.count { it.bytes > 0 } > 1) 1.2f else 0f
            segments.filter { it.bytes > 0 }.forEach { s ->
                val sweep = 360f * s.bytes / total
                drawArc(
                    color = s.color, startAngle = start + gap / 2, sweepAngle = (sweep - gap).coerceAtLeast(0.5f),
                    useCenter = false, topLeft = Offset(inset, inset), size = arcSize, style = Stroke(width = strokePx),
                )
                start += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(center, style = KType.big.copy(fontSize = KType.big.fontSize * 0.85f), color = k.ink)
            Text(sub, style = KType.meta, color = k.ink3)
        }
    }
}

@Composable
private fun LegendItem(s: Segment, modifier: Modifier) {
    val k = K.c
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(s.color))
        Text(s.label, style = KType.small, color = k.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(Fmt.size(s.bytes), style = KType.smallStrong, color = k.ink)
    }
}

// ---------------------------------------------------------------------------------------------
// Doublons
// ---------------------------------------------------------------------------------------------

@Composable
fun DuplicatesScreen(onBack: () -> Unit, vm: DuplicatesViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val k = K.c
    BackHandler(onBack = onBack)
    LaunchedEffect(Unit) { if (ui.groups == null && !ui.scanning) vm.start() }
    Toasts(ui.message, vm::consumeMessage)
    var confirm by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(k.bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            val groups = ui.groups
            ToolHeader(
                tr("Doublons"),
                when {
                    ui.scanning -> "${ui.phase}…"
                    groups != null -> tr("Stockage interne · %1\$s groupe%2\$s", groups.size, if (groups.size > 1) "s" else "")
                    else -> null
                },
                onBack,
            ) { KIconButton(KIcons.Refresh, tr("Relancer la recherche"), { vm.start() }, enabled = !ui.scanning) }

            if (groups == null) {
                Scanning(
                    if (ui.phase == "Comparaison") tr("Comparaison des fichiers…") else tr("Inventaire des fichiers…"),
                    if (ui.total > 0) tr("%1\$s sur %2\$s", ui.done, ui.total) else if (ui.done > 0) filesCount(ui.done) else null,
                    if (ui.total > 0) ui.done.toFloat() / ui.total else null,
                )
                return@Column
            }
            if (groups.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(top = 80.dp, start = 32.dp, end = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(64.dp).clip(RoundedCornerShape(22.dp)).background(k.okSoft), contentAlignment = Alignment.Center) {
                        Icon(KIcons.Check, null, tint = k.okInk, modifier = Modifier.size(30.dp))
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(tr("Aucun doublon trouvé"), style = KType.bodyStrong, color = k.ink)
                    Text(tr("Chaque fichier n’existe qu’une fois sur ce stockage."), style = KType.small, color = k.ink3, textAlign = TextAlign.Center)
                }
                return@Column
            }
            LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 110.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    KCard(Modifier.padding(top = 8.dp).fillMaxWidth(), radius = 24.dp, padding = 20.dp) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(Fmt.size(ui.selectedBytes), style = KType.big, color = k.ink)
                            Spacer(Modifier.width(8.dp))
                            Text(tr("récupérables"), style = KType.label, color = k.ink2)
                        }
                        Text(
                            tr("%1\$s groupe%2\$s de fichiers identiques · %3\$s copie%4\$s en trop", groups.size, if (groups.size > 1) "s" else "", ui.extraCopies, if (ui.extraCopies > 1) "s" else ""),
                            style = KType.small, color = k.ink3, modifier = Modifier.padding(top = 4.dp),
                        )
                        PolicyChip(ui.policy, vm::setPolicy)
                    }
                }
                items(groups, key = { g -> g.files.first().path }) { g -> GroupCard(g, ui.selected, vm::toggle) }
            }
        }
        if (!ui.groups.isNullOrEmpty()) {
            val n = ui.selected.size
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(k.surface)
                    .navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(tr("%1\$s copie%2\$s sélectionnée%3\$s", n, if (n > 1) "s" else "", if (n > 1) "s" else ""), style = KType.bodyStrong, color = k.ink)
                    Text(tr("%1\$s libérés", Fmt.size(ui.selectedBytes)), style = KType.meta, color = k.ink3)
                }
                Row(
                    Modifier.height(48.dp).clip(RoundedCornerShape(16.dp)).background(if (n > 0) k.danger else k.danger.copy(alpha = 0.4f))
                        .clickable(enabled = n > 0 && !ui.deleting, role = Role.Button) { confirm = true }.padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(KIcons.Trash, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Text(if (ui.deleting) tr("Suppression…") else tr("Supprimer"), style = KType.bodyStrong, color = Color.White)
                }
            }
        }
    }
    if (confirm) {
        ConfirmDialog(
            tr("Supprimer %1\$s copie%2\$s ?", ui.selected.size, if (ui.selected.size > 1) "s" else ""),
            tr("Une copie de chaque fichier est gardée. %1\$s seront libérés, sans corbeille.", Fmt.size(ui.selectedBytes)),
            tr("Supprimer"),
            onDismiss = { confirm = false }, onConfirm = { vm.deleteSelected(); confirm = false },
        )
    }
}

@Composable
private fun PolicyChip(policy: KeepPolicy, onChange: (KeepPolicy) -> Unit) {
    val k = K.c
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(top = 12.dp)) {
        Row(
            Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(k.accentSoft)
                .clickable(role = Role.Button) { open = true }.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(tr("Garder : %1\$s", policy.label), style = KType.smallStrong, color = k.accentInk)
            Icon(KIcons.ChevronDown, null, tint = k.accentInk, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = k.surface) {
            KeepPolicy.entries.forEach { p ->
                DropdownMenuItem(text = { Text(tr("Garder %1\$s", p.label), style = KType.label) }, onClick = { open = false; onChange(p) })
            }
        }
    }
}

@Composable
private fun GroupCard(g: DupGroup, selected: Set<String>, onToggle: (String) -> Unit) {
    val k = K.c
    KCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FileThumb(g.files.first(), 40.dp, 12.dp, 20.dp)
            Column(Modifier.weight(1f)) {
                Text(g.files.first().name, style = KType.labelStrong, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(tr("%1\$s copies · %2\$s chacune", g.files.size, Fmt.size(g.size)), style = KType.meta, color = k.ink3)
            }
        }
        KDivider(Modifier.padding(horizontal = 16.dp))
        g.files.forEach { f ->
            val sel = f.path in selected
            Row(Modifier.padding(start = 4.dp, end = 16.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                CheckBox(sel, tr("Supprimer la copie dans %1\$s", relativeFolder(f.file))) { onToggle(f.path) }
                Column(Modifier.weight(1f)) {
                    Text(relativeFolder(f.file), style = KType.small.copy(fontWeight = KType.label.fontWeight), color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(Fmt.date(f.modified), style = KType.meta, color = k.ink3)
                }
                if (!sel) {
                    Box(Modifier.height(24.dp).clip(RoundedCornerShape(8.dp)).background(k.okSoft).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                        Text(tr("Gardé"), style = KType.meta.copy(fontWeight = KType.labelStrong.fontWeight), color = k.okInk)
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

// ---------------------------------------------------------------------------------------------
// Nettoyage
// ---------------------------------------------------------------------------------------------

private fun junkKindTile(kind: JunkKind): Kind = when (kind) {
    JunkKind.INSTALLED_APKS -> Kind.APK
    JunkKind.THUMBNAILS -> Kind.IMAGE
    JunkKind.EMPTY_FILES -> Kind.OTHER
    JunkKind.EMPTY_DIRS -> Kind.DIR
    JunkKind.LOGS -> Kind.DOC
}

@Composable
fun CleanerScreen(onBack: () -> Unit, vm: CleanerViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val k = K.c
    BackHandler(onBack = onBack)
    LaunchedEffect(Unit) { if (ui.groups == null && !ui.scanning) vm.start() }
    Toasts(ui.message, vm::consumeMessage)
    var confirm by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(k.bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            ToolHeader(tr("Nettoyage"), if (ui.scanning) tr("Recherche en cours…") else tr("Stockage interne"), onBack) {
                KIconButton(KIcons.Refresh, tr("Relancer la recherche"), { vm.start() }, enabled = !ui.scanning)
            }
            val groups = ui.groups
            if (groups == null) {
                Scanning(tr("Recherche des fichiers inutiles…"), null)
                return@Column
            }
            LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 110.dp)) {
                item {
                    KCard(Modifier.padding(top = 8.dp).fillMaxWidth(), radius = 24.dp, padding = 20.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(k.okSoft), contentAlignment = Alignment.Center) {
                                Icon(KIcons.Sparkle, null, tint = k.okInk, modifier = Modifier.size(28.dp))
                            }
                            Column {
                                if (groups.isEmpty()) {
                                    Text(tr("Tout est propre"), style = KType.big.copy(fontSize = KType.big.fontSize * 0.8f), color = k.ink)
                                    Text(tr("Rien d’inutile à retirer"), style = KType.label, color = k.ink2)
                                } else {
                                    Text(Fmt.size(ui.checkedBytes), style = KType.big, color = k.ink)
                                    Text(tr("à libérer sans risque"), style = KType.label, color = k.ink2)
                                }
                            }
                        }
                    }
                }
                if (groups.isNotEmpty()) {
                    item { Text(tr("Ce que Filezz peut retirer"), style = KType.section, color = k.ink, modifier = Modifier.padding(top = 20.dp, bottom = 12.dp)) }
                    item {
                        KCard(Modifier.fillMaxWidth()) {
                            groups.forEachIndexed { i, g ->
                                if (i > 0) KDivider(Modifier.padding(horizontal = 16.dp))
                                val open = g.kind in ui.expanded
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable(role = Role.Button) { vm.expand(g.kind) }.padding(start = 4.dp, end = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CheckBox(g.kind in ui.checked, g.kind.title) { vm.toggle(g.kind) }
                                    KindTile(junkKindTile(g.kind), 40.dp, 12.dp, 20.dp)
                                    Column(Modifier.weight(1f).padding(start = 4.dp)) {
                                        Text(g.kind.title, style = KType.labelStrong, color = k.ink)
                                        Text("${Fmt.count(g.files.size)} · ${g.kind.description}", style = KType.meta, color = k.ink3)
                                    }
                                    Text(if (g.kind == JunkKind.EMPTY_DIRS) "—" else Fmt.size(g.bytes), style = KType.smallStrong, color = k.ink2)
                                    Icon(if (open) KIcons.ChevronDown else KIcons.Chevron, null, tint = k.ink3, modifier = Modifier.size(18.dp))
                                }
                                if (open) {
                                    Column(Modifier.padding(start = 56.dp, end = 16.dp, bottom = 12.dp)) {
                                        g.files.take(20).forEach { f ->
                                            Text(f.absolutePath.removePrefix(Storage.internalRoot.absolutePath).trimStart('/'), style = KType.meta, color = k.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        if (g.files.size > 20) Text(tr("et %1\$s autres…", g.files.size - 20), style = KType.meta, color = k.ink3)
                                    }
                                }
                            }
                        }
                    }
                    item {
                        Text(
                            tr("Rien n’est supprimé sans ton accord. Touche une ligne pour voir les fichiers concernés."),
                            style = KType.small, color = k.ink3, modifier = Modifier.padding(top = 12.dp, start = 4.dp),
                        )
                    }
                }
            }
        }
        if (!ui.groups.isNullOrEmpty()) {
            PrimaryButton(
                text = if (ui.cleaning) tr("Nettoyage…") else tr("Nettoyer %1\$s", Fmt.size(ui.checkedBytes)),
                icon = KIcons.Sparkle,
                enabled = ui.checkedCount > 0 && !ui.cleaning,
                onClick = { confirm = true },
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(20.dp),
            )
        }
    }
    if (confirm) {
        ConfirmDialog(
            tr("Nettoyer %1\$s ?", Fmt.count(ui.checkedCount)),
            tr("%1\$s seront libérés. Les fichiers retirés ne vont pas dans une corbeille.", Fmt.size(ui.checkedBytes)),
            tr("Nettoyer"),
            onDismiss = { confirm = false }, onConfirm = { vm.clean(); confirm = false },
        )
    }
}

/** Tuile d'outil sur l'accueil. */
@Composable
fun ToolTile(icon: ImageVector, title: String, subtitle: String, tint: Pair<Color, Color>, modifier: Modifier, onClick: () -> Unit) {
    val k = K.c
    Row(
        modifier
            .height(72.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(k.surface)
            .border(1.dp, k.border, RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(tint.first), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint.second, modifier = Modifier.size(20.dp))
        }
        Column {
            Text(title, style = KType.labelStrong, color = k.ink, maxLines = 1)
            Text(subtitle, style = KType.meta, color = k.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
