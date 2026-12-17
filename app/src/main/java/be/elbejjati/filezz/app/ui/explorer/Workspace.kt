package be.elbejjati.filezz.app.ui.explorer

import be.elbejjati.filezz.app.util.tr

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.elbejjati.filezz.app.data.FileItem
import be.elbejjati.filezz.app.data.Kind
import be.elbejjati.filezz.app.data.Storage
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import kotlin.math.roundToInt

/** Onglets d'un volet. */
data class PaneTabs(val tabs: List<Int>, val active: Int)

/** Les deux volets (le second ne s'affiche qu'en double volet) et celui qui a la main. */
data class WorkspaceUi(val panes: List<PaneTabs>, val focused: Int = 0) {
    val activeTab: Int get() = panes[focused].active
}

/**
 * Onglets et volets de l'explorateur. Chaque onglet a son [ExplorerViewModel] ; le presse-papiers est commun.
 * En simple volet, on affiche le volet qui a la main ; en double volet, les deux côte à côte.
 */
class WorkspaceViewModel(private val app: Application) : AndroidViewModel(app) {
    private var nextId = 1
    private val tabs = HashMap<Int, ExplorerViewModel>()

    private val _ui: MutableStateFlow<WorkspaceUi>
    val ui: StateFlow<WorkspaceUi>

    init {
        // Nouvelle ouverture de l'app : le presse-papiers d'une session précédente ne vaut plus.
        KClipboard.clip.value = null
        val first = create(null)
        _ui = MutableStateFlow(WorkspaceUi(listOf(PaneTabs(listOf(first), first), PaneTabs(emptyList(), 0))))
        ui = _ui.asStateFlow()
    }

    private fun create(source: Source?): Int {
        val id = nextId++
        tabs[id] = ExplorerViewModel(app).also { vm -> source?.let { vm.openSource(it) } }
        return id
    }

    fun tab(id: Int): ExplorerViewModel = tabs[id] ?: tabs.values.first()

    /** L'onglet qui reçoit les actions de l'accueil (ouvrir un dossier, une catégorie, une connexion). */
    val active: ExplorerViewModel get() = tab(_ui.value.activeTab)

    fun focus(pane: Int) {
        if (pane != _ui.value.focused && _ui.value.panes[pane].tabs.isNotEmpty()) _ui.update { it.copy(focused = pane) }
    }

    /** Le second volet existe dès qu'on passe en double volet (ouvert sur le même dossier que le premier). */
    fun ensureSecondPane() {
        if (_ui.value.panes[1].tabs.isNotEmpty()) return
        val src = tab(_ui.value.panes[0].active).ui.value.source.takeIf { it is Source.Folder } ?: Source.Folder(Storage.internalRoot)
        val id = create(src)
        _ui.update { it.copy(panes = listOf(it.panes[0], PaneTabs(listOf(id), id))) }
    }

    /** Revenir en simple volet : on garde le volet qui a la main. */
    fun singlePane() {
        if (_ui.value.panes[_ui.value.focused].tabs.isEmpty()) _ui.update { it.copy(focused = 0) }
    }

    fun select(pane: Int, id: Int) = _ui.update { s ->
        s.copy(panes = s.panes.mapIndexed { i, p -> if (i == pane) p.copy(active = id) else p }, focused = pane)
    }

    /** Nouvel onglet dans [pane], sur le même dossier que l'onglet actif (ou [source]). */
    fun newTab(pane: Int, source: Source? = null) {
        val cur = _ui.value.panes[pane]
        val from = source ?: cur.tabs.takeIf { it.isNotEmpty() }?.let { tab(cur.active).ui.value.source } ?: Source.Folder(Storage.internalRoot)
        val id = create(from)
        _ui.update { s ->
            s.copy(
                panes = s.panes.mapIndexed { i, p -> if (i == pane) PaneTabs(p.tabs + id, id) else p },
                focused = pane,
            )
        }
    }

    fun closeTab(pane: Int, id: Int) {
        val p = _ui.value.panes[pane]
        if (p.tabs.size <= 1) return
        val idx = p.tabs.indexOf(id)
        val rest = p.tabs - id
        val active = if (p.active == id) rest[(idx - 1).coerceAtLeast(0).coerceAtMost(rest.lastIndex)] else p.active
        _ui.update { s -> s.copy(panes = s.panes.mapIndexed { i, pp -> if (i == pane) PaneTabs(rest, active) else pp }) }
        tabs.remove(id)?.dispose()
    }

    fun other(pane: Int): ExplorerViewModel? = _ui.value.panes[1 - pane].takeIf { it.tabs.isNotEmpty() }?.let { tab(it.active) }

    override fun onCleared() {
        tabs.values.forEach { it.dispose() }
        tabs.clear()
    }
}

// ---------------------------------------------------------------------------------------------
// Glisser-déposer entre les volets
// ---------------------------------------------------------------------------------------------

/** Éléments en cours de glisser (appui long puis glisser), position du doigt et zones des volets. */
@Stable
class DragDrop {
    var items by mutableStateOf<List<FileItem>>(emptyList())
        private set
    var from by mutableIntStateOf(-1)
        private set
    var source by mutableStateOf<Source?>(null)
        private set
    var fromName by mutableStateOf("")
        private set
    var pointer by mutableStateOf(Offset.Zero)
    private var startAt = Offset.Zero
    val panes = mutableStateMapOf<Int, Rect>()

    /** Demande de dépôt à confirmer (Copier / Déplacer). */
    var pending by mutableStateOf<Pending?>(null)

    data class Pending(val items: List<FileItem>, val source: Source, val fromName: String, val fromPane: Int, val toPane: Int)

    val active: Boolean get() = items.isNotEmpty()

    /** Le doigt a vraiment bougé après l'appui long (sinon c'est une simple sélection). */
    val dragging: Boolean get() = active && (pointer - startAt).getDistance() > 32f

    fun start(items: List<FileItem>, pane: Int, source: Source, fromName: String, at: Offset) {
        this.items = items
        this.from = pane
        this.source = source
        this.fromName = fromName
        pointer = at
        startAt = at
    }

    fun move(by: Offset) { pointer += by }

    fun hover(): Int? = panes.entries.firstOrNull { it.value.contains(pointer) }?.key

    fun end() {
        val target = hover()
        val src = source
        if (dragging && target != null && target != from && src != null) pending = Pending(items, src, fromName, from, target)
        cancel()
    }

    fun cancel() {
        items = emptyList()
        from = -1
        source = null
    }
}

/** Fourni seulement en double volet : sans lui, les éléments ne se glissent pas. */
val LocalDragDrop = compositionLocalOf<DragDrop?> { null }

/** Index du volet (0 ou 1) qui compose l'écran courant. */
val LocalPane = compositionLocalOf { 0 }

// ---------------------------------------------------------------------------------------------

@Composable
fun ExplorerWorkspace(
    ws: WorkspaceViewModel,
    dual: Boolean,
    onExit: (Source) -> Unit,
    onOpenNetwork: () -> Unit,
    onView: (files: List<File>, index: Int) -> Unit,
    onBulkRename: (List<File>) -> Unit,
    onVault: ((List<File>) -> Unit)? = null,
    onBackupDir: ((File) -> Unit)? = null,
) {
    val k = K.c
    val wui by ws.ui.collectAsStateWithLifecycle()
    val dd = remember { DragDrop() }
    val shown = if (dual && wui.panes[1].tabs.isNotEmpty()) listOf(0, 1) else listOf(wui.focused)

    CompositionLocalProvider(LocalDragDrop provides if (shown.size == 2) dd else null) {
        Box(Modifier.fillMaxSize().background(k.bg).statusBarsPadding()) {
            Row(Modifier.fillMaxSize()) {
                shown.forEachIndexed { n, pane ->
                    if (n > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(k.border))
                    val p = wui.panes[pane]
                    val focused = pane == wui.focused
                    val hovered = dd.dragging && dd.hover() == pane && dd.from != pane
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .testTag("pane-$pane")
                            .onGloballyPositioned { dd.panes[pane] = it.boundsInRoot() }
                            .pointerInput(pane) {
                                // Un appui n'importe où dans le volet lui donne la main (sans consommer l'événement).
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                    ws.focus(pane)
                                }
                            },
                    ) {
                        if (shown.size == 2 || p.tabs.size > 1) {
                            TabStrip(ws, pane, p, focused = focused && shown.size == 2)
                        }
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            CompositionLocalProvider(LocalPane provides pane) {
                                key(p.active) {
                                    ExplorerScreen(
                                        vm = ws.tab(p.active),
                                        onExit = onExit,
                                        onOpenNetwork = onOpenNetwork,
                                        onView = onView,
                                        onBulkRename = onBulkRename,
                                        onVault = onVault,
                                        onBackupDir = onBackupDir,
                                        active = focused,
                                        topInset = false,
                                        onNewTab = { ws.newTab(pane) },
                                        onSendToOther = if (shown.size == 2) ({ items ->
                                            val vm = ws.tab(p.active)
                                            dd.pending = DragDrop.Pending(items, vm.ui.value.source, vm.ui.value.title, pane, 1 - pane)
                                        }) else null,
                                    )
                                }
                            }
                            if (hovered) DropHint(ws.other(dd.from)?.ui?.value?.title ?: "")
                        }
                    }
                }
            }
            if (dd.dragging) DragGhost(dd)
        }
    }

    dd.pending?.let { pend ->
        val target = ws.tab(wui.panes[pend.toPane].active)
        val fromVm = ws.tab(wui.panes[pend.fromPane].active)
        DropDialog(
            pend,
            targetName = target.ui.value.title,
            canMove = pend.source !is Source.Archive,
            onDismiss = { dd.pending = null },
            onConfirm = { move ->
                dd.pending = null
                fromVm.clearSelection()
                target.receive(Clip(pend.items, pend.source, move, pend.fromName, pend.items.sumOf { it.size }))
                ws.focus(pend.toPane)
            },
        )
    }
}

@Composable
private fun TabStrip(ws: WorkspaceViewModel, pane: Int, p: PaneTabs, focused: Boolean) {
    val k = K.c
    Row(
        Modifier.fillMaxWidth().height(44.dp).background(k.bg).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        p.tabs.forEach { id -> key(id) {
            val vm = ws.tab(id)
            val tui by vm.ui.collectAsStateWithLifecycle()
            val on = id == p.active
            val title = tui.title
            Row(
                Modifier
                    .height(34.dp)
                    .widthIn(max = 200.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (on) k.surface else k.surface2)
                    .border(1.dp, if (on && focused) k.accent else if (on) k.border else k.surface2, RoundedCornerShape(12.dp)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier
                        .weight(1f, fill = false)
                        .fillMaxHeight()
                        .clearAndSetSemantics {
                            contentDescription = tr("Onglet %1\$s", title)
                            role = Role.Tab
                            selected = on
                            onClick(label = tr("Afficher l’onglet %1\$s", title)) { ws.select(pane, id); true }
                        }
                        .clickable { ws.select(pane, id) }
                        .padding(start = 10.dp, end = if (p.tabs.size > 1) 4.dp else 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        when (tui.source) {
                            is Source.Remote -> KIcons.Server
                            is Source.Archive -> KIcons.Archive
                            is Source.Cat -> KIcons.Layers
                            else -> KIcons.Folder
                        },
                        null, tint = if (on) k.accent else k.ink3, modifier = Modifier.size(16.dp),
                    )
                    Text(
                        title, style = if (on) KType.smallStrong else KType.small, color = if (on) k.ink else k.ink2,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (p.tabs.size > 1) {
                    Box(
                        Modifier.padding(end = 3.dp).size(28.dp).clip(RoundedCornerShape(8.dp))
                            .clearAndSetSemantics {
                                contentDescription = tr("Fermer l’onglet %1\$s", title)
                                role = Role.Button
                                onClick { ws.closeTab(pane, id); true }
                            }
                            .clickable { ws.closeTab(pane, id) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(KIcons.Close, null, tint = k.ink3, modifier = Modifier.size(14.dp)) }
                }
            }
        } }
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(12.dp))
                .clearAndSetSemantics {
                    contentDescription = tr("Nouvel onglet")
                    role = Role.Button
                    onClick { ws.newTab(pane); true }
                }
                .clickable { ws.newTab(pane) },
            contentAlignment = Alignment.Center,
        ) { Icon(KIcons.Plus, null, tint = k.ink2, modifier = Modifier.size(18.dp)) }
    }
}

@Composable
private fun DropHint(name: String) {
    val k = K.c
    Box(
        Modifier.fillMaxSize().padding(8.dp).clip(RoundedCornerShape(20.dp))
            .background(k.accentSoft.copy(alpha = 0.55f)).border(2.dp, k.accent, RoundedCornerShape(20.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(KIcons.Download, null, tint = k.accentInk, modifier = Modifier.size(28.dp))
            Text(tr("Lâche pour copier ou déplacer ici"), style = KType.labelStrong, color = k.accentInk, modifier = Modifier.padding(top = 6.dp))
            if (name.isNotEmpty()) Text("« $name »", style = KType.small, color = k.accentInk)
        }
    }
}

@Composable
private fun DragGhost(dd: DragDrop) {
    val k = K.c
    val density = LocalDensity.current
    val first = dd.items.firstOrNull() ?: return
    Row(
        Modifier
            .offset { IntOffset((dd.pointer.x - with(density) { 24.dp.toPx() }).roundToInt(), (dd.pointer.y - with(density) { 64.dp.toPx() }).roundToInt()) }
            .shadow(12.dp, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .background(k.surface)
            .border(1.dp, k.accent, RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(if (first.isDir) KIcons.Folder else if (first.kind == Kind.IMAGE) KIcons.Image else KIcons.File, null, tint = k.accent, modifier = Modifier.size(20.dp))
        Text(
            if (dd.items.size > 1) tr("%1\$s éléments", dd.items.size) else first.name,
            style = KType.labelStrong, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp),
        )
    }
}

/** « 2 photos vers « Chantier » » : Copier, Déplacer ou Annuler. */
@Composable
private fun DropDialog(p: DragDrop.Pending, targetName: String, canMove: Boolean, onDismiss: () -> Unit, onConfirm: (move: Boolean) -> Unit) {
    val k = K.c
    val n = p.items.size
    val what = when {
        n == 1 -> "« ${p.items[0].name} »"
        p.items.all { it.kind == Kind.IMAGE } -> tr("%1\$s photos", n)
        p.items.all { it.isDir } -> tr("%1\$s dossiers", n)
        p.items.none { it.isDir } -> tr("%1\$s fichiers", n)
        else -> tr("%1\$s éléments", n)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = k.surface,
        title = { Text(tr("%1\$s vers « %2\$s »", what, targetName), style = KType.title, color = k.ink) },
        text = {
            Text(
                tr("Depuis « %1\$s ». Copier garde l’original ; déplacer le retire de « %2\$s ».", p.fromName, p.fromName),
                style = KType.text, color = k.ink2,
            )
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (canMove) TextButton(onClick = { onConfirm(true) }) { Text(tr("Déplacer"), style = KType.labelStrong, color = k.accentInk) }
                TextButton(onClick = { onConfirm(false) }) { Text(if (p.source is Source.Archive) tr("Extraire") else tr("Copier"), style = KType.labelStrong, color = k.accentInk) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler"), style = KType.label, color = k.ink2) } },
    )
}
