@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)

package be.elbejjati.filezz.app.ui.explorer

import be.elbejjati.filezz.app.util.tr
import be.elbejjati.filezz.app.util.trn

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.elbejjati.filezz.app.data.Archives
import be.elbejjati.filezz.app.data.FileItem
import be.elbejjati.filezz.app.data.Origin
import be.elbejjati.filezz.app.data.Kind
import be.elbejjati.filezz.app.data.SortBy
import be.elbejjati.filezz.app.ui.components.FileThumb
import be.elbejjati.filezz.app.ui.components.KIconButton
import be.elbejjati.filezz.app.ui.components.SelectCircle
import be.elbejjati.filezz.app.ui.components.rememberKeyboardOnClick
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.util.Device
import be.elbejjati.filezz.app.util.Fmt
import be.elbejjati.filezz.app.util.Intents
import java.io.File

@Composable
fun ExplorerScreen(
    vm: ExplorerViewModel,
    onExit: (Source) -> Unit,
    onOpenNetwork: () -> Unit,
    onView: (files: List<File>, index: Int) -> Unit = { _, _ -> },
    onBulkRename: (List<File>) -> Unit = {},
    /** Volet qui a la main : lui seul répond au bouton Retour. */
    active: Boolean = true,
    topInset: Boolean = true,
    onNewTab: (() -> Unit)? = null,
    /** Double volet : copier ou déplacer la sélection vers le dossier de l'autre volet. */
    onSendToOther: ((List<FileItem>) -> Unit)? = null,
    /** « Mettre au coffre » : fichiers et dossiers du téléphone, chiffrés puis supprimés d'ici. */
    onVault: ((List<File>) -> Unit)? = null,
    /** « Sauvegarder automatiquement » sur un dossier du téléphone. */
    onBackupDir: ((File) -> Unit)? = null,
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val k = K.c
    val context = LocalContext.current

    var sheetFor by remember { mutableStateOf<FileItem?>(null) }
    var renameFor by remember { mutableStateOf<FileItem?>(null) }
    var deleteFor by remember { mutableStateOf<List<FileItem>?>(null) }
    var detailsFor by remember { mutableStateOf<FileItem?>(null) }
    var compressFor by remember { mutableStateOf<List<FileItem>?>(null) }
    var newFolder by remember { mutableStateOf(false) }
    var sendFor by remember { mutableStateOf<List<FileItem>?>(null) }
    var vaultFor by remember { mutableStateOf<List<FileItem>?>(null) }
    val hasDevices = remember(ui.conns) { ui.conns.any { it.type == be.elbejjati.filezz.app.data.ConnType.FILEZZ } }

    // Relit le dossier à chaque arrivée sur l'onglet et à chaque retour dans l'app
    // (fichiers ajoutés entre-temps par une autre app, par le PC en FTP / SFTP, etc.).
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.load(showSpinner = false) }

    LaunchedEffect(ui.message) {
        ui.message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            vm.consumeMessage()
        }
    }
    LaunchedEffect(ui.openFile) {
        ui.openFile?.let { f ->
            // Images, texte, PDF, audio et vidéo : visionneuses intégrées. Le reste : une autre app.
            if (be.elbejjati.filezz.app.ui.viewer.Viewers.kindOf(f) != null) {
                val list = ui.openSiblings.ifEmpty { listOf(f) }
                onView(list, list.indexOf(f).coerceAtLeast(0))
            } else {
                Intents.open(context, f)
            }
            vm.consumeOpenFile()
        }
    }

    BackHandler(enabled = active) {
        if (!vm.back()) onExit(ui.source)
    }

    Box(Modifier.fillMaxSize().background(k.surface)) {
        Column(Modifier.fillMaxSize().then(if (topInset) Modifier.statusBarsPadding() else Modifier)) {
            when {
                ui.selectionMode -> SelectionHeader(ui, onClose = vm::clearSelection, onSelectAll = vm::selectAll)
                ui.searching -> SearchHeader(ui.query, ui.title, vm::setQuery, vm::closeSearch)
                else -> MainHeader(
                    ui = ui,
                    canGoBack = vm.canGoBack,
                    onBack = { if (!vm.back()) onExit(ui.source) },
                    onSearch = vm::openSearch,
                    onNewFolder = { newFolder = true },
                    onToggleHidden = { vm.setShowHidden(!ui.showHidden) },
                    onToggleFoldersFirst = { vm.setFoldersFirst(!ui.foldersFirst) },
                    onRefresh = { vm.load() },
                    onNewTab = onNewTab,
                )
            }
            if (ui.crumbs.isNotEmpty() && !ui.searching) {
                Crumbs(ui.crumbs) { c -> if (c.kind == CrumbKind.NETWORK) onOpenNetwork() else vm.openCrumb(c) }
            }
            Toolbar(ui, onSort = vm::setSort, onGrid = vm::setGrid)

            RefreshBox(
                onRefresh = { vm.refreshVolumes(); vm.load() },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                val bottomPad = if (ui.clip != null || ui.op != null || ui.isArchive) 170.dp else 96.dp
                val error = ui.error
                when {
                    ui.loading && ui.shown.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = k.accent, strokeWidth = 3.dp, modifier = Modifier.size(32.dp))
                    }
                    error != null -> EmptyState(
                        if (ui.isRemote) tr("Connexion impossible : %1\$s", error) else error,
                        actionLabel = tr("Réessayer"), onAction = { vm.load() },
                    )
                    ui.shown.isEmpty() -> EmptyState(
                        if (ui.searching && ui.query.isNotBlank()) tr("Aucun résultat pour « %1\$s »", ui.query)
                        else if (ui.searching) tr("Tape un nom de fichier")
                        else if (ui.isShareList) tr("Aucun partage visible sur ce serveur")
                        else tr("Ce dossier est vide")
                    )
                    ui.grid -> LazyVerticalGrid(
                        columns = GridCells.Adaptive(104.dp),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = bottomPad),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(ui.shown, key = { it.path }) { item ->
                            GridTile(
                                item = item,
                                selected = item.path in ui.selection,
                                selectionMode = ui.selectionMode,
                                onClick = { vm.open(item) },
                                onLongClick = { vm.toggleSelect(item) },
                                drag = Modifier.dragSource(vm, item),
                            )
                        }
                    }
                    else -> LazyColumn(
                        state = rememberLazyListState(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = bottomPad),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(ui.shown, key = { it.path }) { item ->
                            FileRow(
                                item = item,
                                showParent = ui.results != null || ui.source is Source.Cat,
                                selected = item.path in ui.selection,
                                selectionMode = ui.selectionMode,
                                onClick = { vm.open(item) },
                                onLongClick = { vm.toggleSelect(item) },
                                onMore = { sheetFor = item },
                                drag = Modifier.dragSource(vm, item),
                            )
                        }
                    }
                }
            }
        }

        // Nouveau dossier (téléphone ou dossier d'un partage)
        if (!ui.selectionMode && ui.clip == null && ui.op == null && ui.canCreateFolder && !ui.searching) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 16.dp)
                    .size(56.dp)
                    .shadow(10.dp, RoundedCornerShape(18.dp), spotColor = k.accent)
                    .clip(RoundedCornerShape(18.dp))
                    .background(k.accent)
                    .clickable(role = Role.Button, onClickLabel = tr("Nouveau dossier")) { newFolder = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(KIcons.FolderPlus, tr("Nouveau dossier"), tint = k.onAccent, modifier = Modifier.size(24.dp))
            }
        }

        // Opération en cours, presse-papiers ou barre d'archive
        val op = ui.op
        val clip = ui.clip
        val archiveSource = ui.source as? Source.Archive
        when {
            op != null -> OperationBar(op, onCancel = vm::cancelOp, modifier = Modifier.align(Alignment.BottomCenter))
            clip != null && !ui.selectionMode -> ClipBar(
                clip = clip,
                canPaste = ui.canPasteHere,
                onCancel = vm::cancelClip,
                onPaste = vm::paste,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
            archiveSource != null && !ui.selectionMode -> ArchiveBar(
                onExtractHere = { vm.extractHere(archiveSource.file) },
                onExtractTo = { vm.extractTo(archiveSource.file) },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        if (ui.selectionMode) {
            val single = ui.selection.size == 1
            val actions = when (ui.source) {
                is Source.Archive -> listOf(
                    BarItem(KIcons.Extract, tr("Extraire")) { vm.putInClip(ui.selectedItems, move = false) },
                )
                is Source.Remote -> listOf(
                    BarItem(KIcons.Copy, tr("Copier")) { vm.putInClip(ui.selectedItems, move = false) },
                    BarItem(KIcons.Cut, tr("Déplacer")) { vm.putInClip(ui.selectedItems, move = true) },
                    BarItem(KIcons.Trash, tr("Supprimer"), danger = true) { deleteFor = ui.selectedItems },
                )
                else -> listOf(
                    BarItem(KIcons.Copy, tr("Copier")) { vm.putInClip(ui.selectedItems, move = false) },
                    BarItem(KIcons.Cut, tr("Déplacer")) { vm.putInClip(ui.selectedItems, move = true) },
                    BarItem(KIcons.Share, tr("Partager")) { Intents.share(context, ui.selectedItems.map { it.file }) },
                    BarItem(KIcons.Trash, tr("Supprimer"), danger = true) { deleteFor = ui.selectedItems },
                )
            }
            val more = buildList {
                if (ui.source !is Source.Archive) {
                    val bulk = !single && ui.source !is Source.Remote
                    add(MenuAction(KIcons.Edit, if (bulk) tr("Renommer en masse") else tr("Renommer"), single || bulk) {
                        if (single) renameFor = ui.selectedItems.firstOrNull()
                        else {
                            onBulkRename(ui.selectedItems.map { it.file })
                            vm.clearSelection()
                        }
                    })
                }
                if (onSendToOther != null) add(MenuAction(KIcons.Split, tr("Vers l’autre volet"), true) { onSendToOther(ui.selectedItems) })
                val local = ui.selectedItems.all { it.origin == Origin.LOCAL }
                if (hasDevices && local) add(MenuAction(KIcons.Send, tr("Envoyer vers…"), true) { sendFor = ui.selectedItems })
                if (onVault != null && local && ui.source !is Source.Archive) add(MenuAction(KIcons.Lock, tr("Mettre au coffre"), true) { vaultFor = ui.selectedItems })
                add(MenuAction(KIcons.Info, tr("Détails"), single) { detailsFor = ui.selectedItems.firstOrNull() })
                if (ui.source is Source.Folder) add(MenuAction(KIcons.Archive, tr("Compresser"), true) { compressFor = ui.selectedItems })
            }
            SelectionBar(modifier = Modifier.align(Alignment.BottomCenter), actions = actions, more = more)
        }
    }

    sheetFor?.let { item ->
        val local = item.origin == Origin.LOCAL
        val isArchiveFile = local && !item.isDir && Archives.isArchive(item.name)
        FileActionsSheet(
            item = item,
            onDismiss = { sheetFor = null },
            onOpen = if (!item.isDir) ({ vm.open(item) }) else null,
            onOpenWith = if (local && !item.isDir) ({ Intents.open(context, item.file, chooser = true) }) else null,
            onShare = if (local && !item.isDir) ({ Intents.share(context, listOf(item.file)) }) else null,
            onCopy = { vm.putInClip(listOf(item), move = false) },
            copyLabel = if (item.origin == Origin.ARCHIVE) tr("Extraire") else tr("Copier"),
            onMove = if (item.origin != Origin.ARCHIVE) ({ vm.putInClip(listOf(item), move = true) }) else null,
            onRename = if (item.origin != Origin.ARCHIVE) ({ renameFor = item }) else null,
            onDetails = { detailsFor = item },
            onDelete = if (item.origin != Origin.ARCHIVE) ({ deleteFor = listOf(item) }) else null,
            onOpenFolder = if (local && (ui.source is Source.Cat || ui.results != null)) ({ item.file.parentFile?.let(vm::openDir) }) else null,
            onExtractHere = if (isArchiveFile) ({ vm.extractHereWithPasswordCheck(item.file) }) else null,
            onCompress = if (local && ui.source is Source.Folder) ({ compressFor = listOf(item) }) else null,
            onPin = if (local && item.isDir) ({ vm.toggleFavorite(item) }) else null,
            pinned = item.path in ui.favorites,
            onVault = if (local && onVault != null) ({ vaultFor = listOf(item) }) else null,
            onBackup = if (local && item.isDir && onBackupDir != null) ({ onBackupDir(item.file) }) else null,
        )
    }
    renameFor?.let { item ->
        NameDialog(
            title = tr("Renommer"),
            initial = item.name,
            confirm = tr("Renommer"),
            selectBaseName = !item.isDir,
            onDismiss = { renameFor = null },
            onConfirm = { vm.rename(item, it); renameFor = null },
        )
    }
    if (newFolder) {
        NameDialog(
            title = tr("Nouveau dossier"),
            initial = "",
            confirm = tr("Créer"),
            selectBaseName = false,
            onDismiss = { newFolder = false },
            onConfirm = { vm.mkdir(it); newFolder = false },
        )
    }
    deleteFor?.let { list ->
        DeleteDialog(
            list,
            remote = ui.isRemote,
            canTrash = !ui.isRemote && list.all { it.origin == Origin.LOCAL },
            onDismiss = { deleteFor = null },
            onConfirm = { permanent -> vm.delete(list, permanent); deleteFor = null },
        )
    }
    detailsFor?.let { item -> DetailsDialog(item, onDismiss = { detailsFor = null }) }
    sendFor?.let { list ->
        be.elbejjati.filezz.app.ui.link.SendToDeviceSheet(
            what = if (list.size == 1) "« ${list[0].name} »" else tr("%1\$s éléments", list.size),
            onDismiss = { sendFor = null },
            onPick = { conn -> sendFor = null; vm.sendTo(conn, list) },
        )
    }
    vaultFor?.let { list ->
        VaultMoveDialog(
            list,
            onDismiss = { vaultFor = null },
            onConfirm = {
                vaultFor = null
                vm.clearSelection()
                onVault?.invoke(list.map { it.file })
            },
        )
    }
    compressFor?.let { list ->
        CompressSheet(
            items = list,
            destName = ui.title,
            onDismiss = { compressFor = null },
            onConfirm = { name, format, level, password ->
                vm.compress(list, name, format, level, password)
                compressFor = null
            },
        )
    }
    ui.passwordFor?.let { name ->
        PasswordDialog(archiveName = name, wrong = ui.passwordWrong, onDismiss = vm::dismissPassword, onConfirm = vm::providePassword)
    }
}

/**
 * Tirer vers le bas pour actualiser, au doigt seulement. Sur TV, Compose garde l'élément qui a le focus à 30 % de la
 * hauteur : en haut de la liste, chaque appui sur la télécommande « tirait » la liste et faisait descendre l'icône.
 * À la télécommande, on actualise par le menu « Plus d'options ».
 */
@Composable
private fun RefreshBox(onRefresh: () -> Unit, modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val context = LocalContext.current
    val tv = remember(context) { Device.isTv(context) }
    if (tv) Box(modifier, content = content)
    else PullToRefreshBox(isRefreshing = false, onRefresh = onRefresh, modifier = modifier, content = content)
}

@Composable
private fun MainHeader(
    ui: ExplorerUi,
    canGoBack: Boolean,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onNewFolder: () -> Unit,
    onToggleHidden: () -> Unit,
    onToggleFoldersFirst: () -> Unit,
    onRefresh: () -> Unit,
    onNewTab: (() -> Unit)? = null,
) {
    val k = K.c
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp, end = 8.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (canGoBack) KIconButton(KIcons.Back, tr("Retour"), onBack, tint = k.ink) else Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(ui.title, style = KType.title, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val count = if (ui.loading && ui.items.isEmpty()) tr("Chargement…") else Fmt.count(ui.items.size)
            val sub = when (val src = ui.source) {
                is Source.Archive -> tr("Archive %1\$s · %2\$s", be.elbejjati.filezz.app.data.ArchiveFormat.of(src.file.name)?.label ?: "", count)
                is Source.Remote -> if (src.path.isEmpty()) ui.conn?.let { "${it.type.label} · ${it.subtitle}" } ?: count else count
                else -> count
            }
            Text(sub, style = KType.meta, color = k.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        KIconButton(KIcons.Search, tr("Rechercher"), onSearch)
        Box {
            KIconButton(KIcons.More, tr("Plus d’options"), { menu = true })
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = k.surface) {
                if (ui.currentDir != null) {
                    DropdownMenuItem(
                        text = { Text(tr("Nouveau dossier"), style = KType.label) },
                        leadingIcon = { Icon(KIcons.FolderPlus, null, modifier = Modifier.size(20.dp)) },
                        onClick = { menu = false; onNewFolder() },
                    )
                }
                DropdownMenuItem(
                    text = { Text(if (ui.showHidden) tr("Masquer les fichiers cachés") else tr("Afficher les fichiers cachés"), style = KType.label) },
                    leadingIcon = { Icon(KIcons.Eye, null, modifier = Modifier.size(20.dp)) },
                    onClick = { menu = false; onToggleHidden() },
                )
                DropdownMenuItem(
                    text = { Text(if (ui.foldersFirst) tr("Mélanger dossiers et fichiers") else tr("Dossiers en premier"), style = KType.label) },
                    leadingIcon = { Icon(KIcons.Folder, null, modifier = Modifier.size(20.dp)) },
                    onClick = { menu = false; onToggleFoldersFirst() },
                )
                if (onNewTab != null) {
                    DropdownMenuItem(
                        text = { Text(tr("Nouvel onglet"), style = KType.label) },
                        leadingIcon = { Icon(KIcons.Plus, null, modifier = Modifier.size(20.dp)) },
                        onClick = { menu = false; onNewTab() },
                    )
                }
                DropdownMenuItem(
                    text = { Text(tr("Actualiser"), style = KType.label) },
                    leadingIcon = { Icon(KIcons.Refresh, null, modifier = Modifier.size(20.dp)) },
                    onClick = { menu = false; onRefresh() },
                )
            }
        }
    }
}

@Composable
private fun SelectionHeader(ui: ExplorerUi, onClose: () -> Unit, onSelectAll: () -> Unit) {
    val k = K.c
    val sel = ui.selectedItems
    val size = sel.filter { !it.isDir }.sumOf { it.size }
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp, end = 8.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        KIconButton(KIcons.Close, tr("Quitter la sélection"), onClose, tint = k.ink)
        Column(Modifier.weight(1f)) {
            Text(
                trn(sel.size, tr("%1\$s sélectionné", sel.size), tr("%1\$s sélectionnés", sel.size)),
                style = KType.title, color = k.ink, maxLines = 1,
            )
            val folders = sel.count { it.isDir }
            Text(
                buildString {
                    if (size > 0) append(Fmt.size(size))
                    if (folders > 0) {
                        if (isNotEmpty()) append(" + ")
                        append(trn(folders, tr("1 dossier"), tr("%1\$s dossiers", folders)))
                    }
                },
                style = KType.meta, color = k.ink3,
            )
        }
        KIconButton(KIcons.SelectAll, tr("Tout sélectionner"), onSelectAll)
    }
}

@Composable
private fun SearchHeader(query: String, where: String, onQuery: (String) -> Unit, onClose: () -> Unit) {
    val k = K.c
    val focus = remember { FocusRequester() }
    val kb = rememberKeyboardOnClick()
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp, end = 12.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KIconButton(KIcons.Back, tr("Fermer la recherche"), onClose, tint = k.ink)
        Row(
            Modifier
                .weight(1f)
                .height(44.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(k.surface2)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(KIcons.Search, null, tint = k.ink3, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text(tr("Rechercher dans %1\$s", where), style = KType.label, color = k.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = KType.label.copy(color = k.ink),
                    cursorBrush = SolidColor(k.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { }),
                    readOnly = kb.readOnly, interactionSource = kb.interactionSource,
                    modifier = kb.modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            if (query.isNotEmpty()) {
                Icon(
                    KIcons.Close, tr("Effacer"), tint = k.ink3,
                    modifier = Modifier.size(28.dp).clip(RoundedCornerShape(14.dp)).clickable { onQuery("") }.padding(5.dp),
                )
            }
        }
    }
}

@Composable
private fun Crumbs(crumbs: List<Crumb>, onOpen: (Crumb) -> Unit) {
    val k = K.c
    val state = rememberLazyListState()
    LaunchedEffect(crumbs.size) { if (crumbs.isNotEmpty()) state.scrollToItem(crumbs.lastIndex) }
    LazyRow(
        state = state,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(36.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        itemsIndexed(crumbs) { i, c ->
            val last = i == crumbs.lastIndex
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (i > 0) Icon(KIcons.Chevron, null, tint = k.ink3, modifier = Modifier.padding(horizontal = 2.dp).size(16.dp))
                Row(
                    Modifier
                        .height(32.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (last) k.accentSoft else k.surface2)
                        .clickable(enabled = !last, role = Role.Button) { onOpen(c) }
                        .padding(start = if (crumbIcon(c.kind) != null) 10.dp else 12.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    crumbIcon(c.kind)?.let { Icon(it, null, tint = if (last) k.accentInk else k.ink2, modifier = Modifier.size(16.dp)) }
                    Text(
                        c.label, style = if (last) KType.smallStrong else KType.small.copy(fontWeight = KType.label.fontWeight),
                        color = if (last) k.accentInk else k.ink2, maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun crumbIcon(kind: CrumbKind) = when (kind) {
    CrumbKind.VOLUME -> KIcons.Phone
    CrumbKind.ARCHIVE -> KIcons.Archive
    CrumbKind.NETWORK -> KIcons.Network
    else -> null
}

@Composable
private fun Toolbar(ui: ExplorerUi, onSort: (SortBy) -> Unit, onGrid: (Boolean) -> Unit) {
    val k = K.c
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp, start = 8.dp, end = 16.dp).height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            Row(
                Modifier
                    .height(44.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .clickable(role = Role.Button) { menu = true }
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(KIcons.Sort, null, tint = k.ink2, modifier = Modifier.size(18.dp))
                Text("${ui.sortBy.label} · ${sortDirection(ui.sortBy, ui.asc)}", style = KType.small.copy(fontWeight = KType.label.fontWeight), color = k.ink2)
                Icon(KIcons.ChevronDown, null, tint = k.ink2, modifier = Modifier.size(16.dp))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = k.surface) {
                SortBy.entries.forEach { by ->
                    val current = by == ui.sortBy
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (current) "${by.label} · ${sortDirection(by, !ui.asc)}" else by.label,
                                style = if (current) KType.labelStrong else KType.label,
                                color = if (current) k.accentInk else k.ink,
                            )
                        },
                        trailingIcon = { if (current) Icon(KIcons.Check, null, tint = k.accentInk, modifier = Modifier.size(18.dp)) },
                        onClick = { menu = false; onSort(by) },
                    )
                }
            }
        }
        Row(
            Modifier.clip(RoundedCornerShape(14.dp)).background(k.surface2).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Segment(KIcons.List, tr("Liste"), !ui.grid) { onGrid(false) }
            Segment(KIcons.Grid, tr("Grille"), ui.grid) { onGrid(true) }
        }
    }
}

private fun sortDirection(by: SortBy, asc: Boolean): String = when (by) {
    SortBy.NAME, SortBy.TYPE -> if (asc) "A → Z" else "Z → A"
    SortBy.DATE -> if (asc) tr("anciens") else tr("récents")
    SortBy.SIZE -> if (asc) tr("petits") else tr("grands")
}

@Composable
private fun Segment(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    val k = K.c
    Box(
        Modifier
            .size(width = 44.dp, height = 34.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(if (on) k.surface else Color.Transparent)
            .clickable(role = Role.Tab, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = if (on) k.ink else k.ink3, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun FileRow(
    item: FileItem,
    showParent: Boolean,
    selected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMore: () -> Unit,
    drag: Modifier = Modifier,
) {
    val k = K.c
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .height(64.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) k.accentSoft else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .then(drag)
            .padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        FileThumb(item)
        Column(Modifier.weight(1f)) {
            Text(item.name, style = KType.body, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(meta(item, showParent), style = KType.meta, color = k.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selectionMode) SelectCircle(selected)
        else KIconButton(KIcons.More, tr("Options pour %1\$s", item.name), onMore, tint = k.ink3)
    }
}

/**
 * Double volet : appui long puis glisser vers l'autre volet. Placé après `combinedClickable` pour voir
 * les mouvements avant lui (l'appui long sélectionne aussi l'élément, ce qui est voulu).
 */
@Composable
private fun Modifier.dragSource(vm: ExplorerViewModel, item: FileItem): Modifier {
    val dd = LocalDragDrop.current ?: return this
    val pane = LocalPane.current
    val origin = remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    return this
        .onGloballyPositioned { origin.value = it.positionInRoot() }
        .pointerInput(item.path, pane) {
            detectDragGesturesAfterLongPress(
                onDragStart = { at ->
                    val s = vm.ui.value
                    val sel = s.selection + item.path
                    dd.start(s.shown.filter { it.path in sel }, pane, s.source, s.title, origin.value + at)
                },
                onDrag = { change, amount -> change.consume(); dd.move(amount) },
                onDragEnd = { dd.end() },
                onDragCancel = { dd.cancel() },
            )
        }
}

private fun meta(item: FileItem, showParent: Boolean): String {
    val first = if (item.isDir) Fmt.count(item.childCount) else Fmt.size(item.size)
    val parts = mutableListOf(first, Fmt.date(item.modified))
    if (showParent) item.file.parentFile?.name?.let { parts += it }
    return parts.filter { it.isNotEmpty() }.joinToString(" · ")
}

@Composable
private fun GridTile(item: FileItem, selected: Boolean, selectionMode: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, drag: Modifier = Modifier) {
    val k = K.c
    Column(
        Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) k.accentSoft else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .then(drag)
            .padding(6.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            if (item.kind == Kind.IMAGE || item.kind == Kind.VIDEO || item.kind == Kind.APK) {
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(k.surface2), contentAlignment = Alignment.Center) {
                    FileThumb(item, size = 92.dp, radius = 14.dp, iconSize = 30.dp)
                }
            } else {
                Box(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(k.cats[item.kind]?.first ?: k.surface2),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        be.elbejjati.filezz.app.ui.components.kindIcon(item.kind), null,
                        tint = k.cats[item.kind]?.second ?: k.ink2, modifier = Modifier.size(36.dp),
                    )
                }
            }
            if (selectionMode) Box(Modifier.align(Alignment.TopEnd)) { SelectCircle(selected) }
        }
        Spacer(Modifier.height(6.dp))
        Text(item.name, style = KType.small.copy(fontWeight = KType.label.fontWeight), color = k.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(if (item.isDir) Fmt.count(item.childCount) else Fmt.size(item.size), style = KType.meta, color = k.ink3, maxLines = 1)
    }
}

@Composable
private fun EmptyState(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    val k = K.c
    // LazyColumn pour garder le tirer-pour-actualiser actif même quand c'est vide.
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 96.dp)) {
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(72.dp).clip(RoundedCornerShape(24.dp)).background(k.surface2), contentAlignment = Alignment.Center) {
                    Icon(KIcons.Folder, null, tint = k.ink3, modifier = Modifier.size(32.dp))
                }
                Spacer(Modifier.height(16.dp))
                Text(text, style = KType.label, color = k.ink2, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp))
                if (actionLabel != null && onAction != null) {
                    Spacer(Modifier.height(16.dp))
                    Box(
                        Modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).background(k.accentSoft)
                            .clickable(role = Role.Button, onClick = onAction).padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(actionLabel, style = KType.labelStrong, color = k.accentInk) }
                }
            }
        }
    }
}

@Composable
private fun ClipBar(clip: Clip, canPaste: Boolean, onCancel: () -> Unit, onPaste: () -> Unit, modifier: Modifier) {
    val k = K.c
    val n = clip.items.size
    val extracting = clip.extractAll != null || clip.source is Source.Archive
    val title = when {
        clip.extractAll != null -> tr("Archive à extraire")
        extracting -> trn(n, tr("1 élément à extraire"), tr("%1\$s éléments à extraire", n))
        clip.move -> trn(n, tr("1 élément à déplacer"), tr("%1\$s éléments à déplacer", n))
        else -> trn(n, tr("1 élément copié"), tr("%1\$s éléments copiés", n))
    }
    val action = when {
        extracting -> tr("Extraire ici")
        clip.move -> tr("Déplacer ici")
        else -> tr("Coller ici")
    }
    Column(
        modifier
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .fillMaxWidth()
            .shadow(16.dp, RoundedCornerShape(22.dp))
            .clip(RoundedCornerShape(22.dp))
            .background(k.bar)
            .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(if (extracting) KIcons.Archive else if (clip.move) KIcons.Cut else KIcons.Copy, null, tint = k.onBar, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = KType.bodyStrong, color = k.onBar)
                Text(tr("depuis %1\$s · %2\$s", clip.fromName, Fmt.size(clip.totalSize)), style = KType.meta, color = k.onBar2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            KIconButton(KIcons.Close, tr("Annuler"), onCancel, tint = k.onBar, iconSize = 20.dp)
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier
                .padding(end = 6.dp)
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (canPaste) k.accent else k.accent.copy(alpha = 0.4f))
                .clickable(enabled = canPaste, role = Role.Button, onClick = onPaste),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (extracting) KIcons.Extract else KIcons.Paste, null, tint = k.onAccent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                if (!canPaste) tr("Ouvre un dossier pour coller") else action,
                style = KType.bodyStrong, color = k.onAccent,
            )
        }
    }
}

@Composable
private fun OperationBar(op: OpProgress, onCancel: () -> Unit, modifier: Modifier) {
    val k = K.c
    Column(
        modifier
            .padding(12.dp)
            .fillMaxWidth()
            .shadow(16.dp, RoundedCornerShape(22.dp))
            .clip(RoundedCornerShape(22.dp))
            .background(k.bar)
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${op.label} · ${(op.fraction * 100).toInt()} %", style = KType.bodyStrong, color = k.onBar)
                Text(op.current.ifEmpty { tr("Préparation…") }, style = KType.meta, color = k.onBar2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            KIconButton(KIcons.Close, tr("Annuler l’opération"), onCancel, tint = k.onBar, iconSize = 20.dp)
        }
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { op.fraction.coerceIn(0f, 1f) },
            modifier = Modifier.padding(end = 8.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
            color = k.accent,
            trackColor = Color.White.copy(alpha = 0.15f),
            drawStopIndicator = {},
        )
    }
}

/** Action de la barre de sélection. */
private class BarItem(val icon: androidx.compose.ui.graphics.vector.ImageVector, val label: String, val danger: Boolean = false, val onClick: () -> Unit)

/** Entrée du menu « Plus » de la barre de sélection. */
private class MenuAction(val icon: androidx.compose.ui.graphics.vector.ImageVector, val label: String, val enabled: Boolean, val onClick: () -> Unit)

@Composable
private fun SelectionBar(modifier: Modifier, actions: List<BarItem>, more: List<MenuAction>) {
    val k = K.c
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth()) {
        // Volet étroit (double volet sur téléphone) : ce qui ne tient pas passe dans « Plus ».
        val slots = ((maxWidth - 16.dp) / 64.dp).toInt().coerceAtLeast(2)
        val fits = actions.size + (if (more.isNotEmpty()) 1 else 0) <= slots
        val shown = if (fits) actions else actions.take((slots - 1).coerceAtLeast(1))
        val menu = actions.drop(shown.size).map { MenuAction(it.icon, it.label, true, it.onClick) } + more
        Column(Modifier.fillMaxWidth().background(k.surface)) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(k.border))
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceAround,
            ) {
                shown.forEach { a -> BarAction(a.icon, a.label, if (a.danger) k.dangerInk else k.ink, a.onClick) }
                if (menu.isNotEmpty()) {
                    Box {
                        BarAction(KIcons.More, tr("Plus"), k.ink) { open = true }
                        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = k.surface) {
                            menu.forEach { m ->
                                DropdownMenuItem(
                                    text = { Text(m.label, style = KType.label) },
                                    leadingIcon = { Icon(m.icon, null, modifier = Modifier.size(20.dp)) },
                                    enabled = m.enabled,
                                    onClick = { open = false; m.onClick() },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Barre d'une archive ouverte : lecture seule, extraire ici ou ailleurs. */
@Composable
private fun ArchiveBar(onExtractHere: () -> Unit, onExtractTo: () -> Unit, modifier: Modifier) {
    val k = K.c
    Column(
        modifier
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .fillMaxWidth()
            .shadow(16.dp, RoundedCornerShape(22.dp))
            .clip(RoundedCornerShape(22.dp))
            .background(k.bar)
            .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(KIcons.Lock, null, tint = k.onBar, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(tr("Archive en lecture seule"), style = KType.bodyStrong, color = k.onBar)
                Text(tr("Extrais-la pour modifier les fichiers"), style = KType.meta, color = k.onBar2)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.padding(end = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.12f))
                    .clickable(role = Role.Button, onClick = onExtractTo),
                contentAlignment = Alignment.Center,
            ) { Text(tr("Extraire vers…"), style = KType.labelStrong, color = k.onBar) }
            Row(
                Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(14.dp)).background(k.accent)
                    .clickable(role = Role.Button, onClick = onExtractHere),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(KIcons.Extract, null, tint = k.onAccent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr("Extraire ici"), style = KType.labelStrong, color = k.onAccent)
            }
        }
    }
}

@Composable
private fun BarAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Column(
        Modifier
            .size(width = 64.dp, height = 60.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(6.dp))
        Text(label, style = KType.tab, color = color)
    }
}
