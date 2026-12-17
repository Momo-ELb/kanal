@file:OptIn(ExperimentalMaterial3Api::class)

package be.elbejjati.filezz.app.ui.home

import android.app.Application
import android.os.Environment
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.Lifecycle
import be.elbejjati.filezz.app.BuildConfig
import be.elbejjati.filezz.app.data.Categories
import be.elbejjati.filezz.app.data.Category
import be.elbejjati.filezz.app.data.CategoryStat
import be.elbejjati.filezz.app.data.Kind
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.data.Storage
import be.elbejjati.filezz.app.data.Volume
import be.elbejjati.filezz.app.ui.components.KCard
import be.elbejjati.filezz.app.ui.components.KChip
import be.elbejjati.filezz.app.ui.components.KDivider
import be.elbejjati.filezz.app.ui.components.KIconButton
import be.elbejjati.filezz.app.ui.components.FilezzTile
import be.elbejjati.filezz.app.ui.components.KindTile
import be.elbejjati.filezz.app.ui.components.SettingRow
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.ui.tools.ToolTile
import be.elbejjati.filezz.app.ui.tools.ToolsCache
import be.elbejjati.filezz.app.util.DeviceTrash
import be.elbejjati.filezz.app.util.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Outils de l'accueil (écrans plein écran ouverts par FilezzRoot). */
enum class Tool(val label: String) {
    ANALYSIS("Analyse"), DUPLICATES("Doublons"), CLEANER("Nettoyage"), NETWORK("Connexions"), TRASH("Corbeille"), APPS("Apps"),
    VAULT("Coffre"), BACKUP("Sauvegarde")
}

/** Dossier épinglé sur l'accueil. */
data class Favorite(val dir: File, val count: Int)

data class HomeUi(
    val smbServers: Int = 0,
    val favorites: List<Favorite> = emptyList(),
    val trashCount: Int? = null,
    val trashSize: Long = 0,
    val userApps: Int? = null,
    val vault: String? = null,
    val backup: String? = null,
    val volumes: List<Volume> = emptyList(),
    val stats: Map<Category, CategoryStat> = emptyMap(),
)

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val _ui = MutableStateFlow(HomeUi())
    val ui: StateFlow<HomeUi> = _ui.asStateFlow()

    private val prefs = Prefs(app)

    fun refresh() {
        _ui.update { it.copy(smbServers = prefs.connections().size, backup = be.elbejjati.filezz.app.backup.Backups.summary(getApplication())) }
        viewModelScope.launch {
            val favs = withContext(Dispatchers.IO) {
                prefs.favorites.map { File(it) }.filter { it.isDirectory }.map { Favorite(it, it.list()?.count { n -> !n.startsWith(".") } ?: 0) }
            }
            _ui.update { it.copy(favorites = favs) }
            val v = withContext(Dispatchers.IO) { Storage.volumes(getApplication()) }
            _ui.update { it.copy(volumes = v) }
            val trash = withContext(Dispatchers.IO) { runCatching { DeviceTrash.get(getApplication()).list() }.getOrDefault(emptyList()) }
            _ui.update { it.copy(trashCount = trash.size, trashSize = trash.sumOf { e -> e.size }) }
            val vault = withContext(Dispatchers.IO) {
                val open = be.elbejjati.filezz.app.data.VaultSession.store.value
                when {
                    open != null -> open.entries().size.let { n -> "Ouvert · ${if (n > 1) "$n fichiers" else "$n fichier"}" }
                    be.elbejjati.filezz.app.data.VaultSession.exists() -> "Verrouillé"
                    else -> "Protège tes papiers"
                }
            }
            _ui.update { it.copy(vault = vault) }
            val apps = withContext(Dispatchers.IO) {
                runCatching {
                    @Suppress("DEPRECATION")
                    getApplication<Application>().packageManager.getInstalledApplications(0)
                        .count { a -> (a.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0 || (a.flags and android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0 }
                }.getOrNull()
            }
            _ui.update { it.copy(userApps = apps) }
            val s = withContext(Dispatchers.IO) { Categories.stats(getApplication()) }
            _ui.update { it.copy(stats = s) }
        }
    }

    fun removeFavorite(dir: File) {
        prefs.removeFavorite(dir.absolutePath)
        _ui.update { it.copy(favorites = it.favorites.filterNot { f -> f.dir == dir }) }
    }
}

private data class Shortcut(val label: String, val icon: ImageVector, val dir: File)

@Composable
fun HomeScreen(
    vm: HomeViewModel,
    showHidden: Boolean,
    foldersFirst: Boolean,
    onShowHidden: (Boolean) -> Unit,
    onFoldersFirst: (Boolean) -> Unit,
    dualPane: be.elbejjati.filezz.app.data.DualPaneMode = be.elbejjati.filezz.app.data.DualPaneMode.AUTO,
    onDualPane: (be.elbejjati.filezz.app.data.DualPaneMode) -> Unit = {},
    onOpenDir: (File) -> Unit,
    onOpenCategory: (Category) -> Unit,
    onSearch: () -> Unit,
    onTool: (Tool) -> Unit,
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val k = K.c
    var settings by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }

    val root = Storage.internalRoot
    val shortcuts = remember {
        listOf(
            Shortcut("Téléchargements", KIcons.Download, File(root, Environment.DIRECTORY_DOWNLOADS)),
            Shortcut("Appareil photo", KIcons.Image, File(root, "${Environment.DIRECTORY_DCIM}/Camera")),
            Shortcut("Documents", KIcons.Doc, File(root, Environment.DIRECTORY_DOCUMENTS)),
            Shortcut("Musique", KIcons.Music, File(root, Environment.DIRECTORY_MUSIC)),
            Shortcut("Images", KIcons.Image, File(root, Environment.DIRECTORY_PICTURES)),
        ).filter { it.dir.isDirectory }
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
            .padding(top = 20.dp, bottom = 24.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(44.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilezzTile(34.dp, 11.dp)
            Spacer(Modifier.width(10.dp))
            be.elbejjati.filezz.app.ui.components.FilezzWordmark(KType.display, Modifier.weight(1f))
            KIconButton(KIcons.Search, "Rechercher", onSearch)
            KIconButton(KIcons.Settings, "Réglages", { settings = true })
        }

        // Stockage
        val internal = ui.volumes.firstOrNull()
        KCard(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp).fillMaxWidth(), radius = 24.dp, padding = 20.dp) {
            if (internal == null) {
                Text("Lecture du stockage…", style = KType.small, color = k.ink3)
            } else {
                VolumeHeader(internal, KIcons.Phone, primary = true) { onOpenDir(internal.root) }
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(Fmt.size(internal.used), style = KType.big, color = k.ink)
                    Spacer(Modifier.width(8.dp))
                    Text("utilisés sur ${Fmt.size(internal.total)}", style = KType.label.copy(fontWeight = KType.text.fontWeight), color = k.ink2)
                }
                Spacer(Modifier.height(10.dp))
                UsageBar(internal.usedFraction, k.accent, 8.dp, Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Row {
                    Text("${(internal.usedFraction * 100).toInt()} % utilisé", style = KType.meta, color = k.ink3, modifier = Modifier.weight(1f))
                    Text("${Fmt.size(internal.free)} libres", style = KType.meta, color = k.ink3)
                }
                ui.volumes.drop(1).forEach { v ->
                    KDivider(Modifier.padding(vertical = 16.dp))
                    VolumeHeader(v, KIcons.Sd, primary = false) { onOpenDir(v.root) }
                }
            }
        }

        // Favoris (dossiers épinglés depuis l'explorateur)
        if (ui.favorites.isNotEmpty()) {
            Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Favoris", style = KType.section, color = k.ink, modifier = Modifier.weight(1f))
                Icon(KIcons.Pin, null, tint = k.ink3, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Épinglés depuis l’explorateur", style = KType.meta, color = k.ink3)
            }
            KCard(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp).fillMaxWidth()) {
                ui.favorites.forEachIndexed { i, fav ->
                    if (i > 0) KDivider(Modifier.padding(horizontal = 16.dp))
                    FavoriteRow(fav, onOpen = { onOpenDir(fav.dir) }, onRemove = { vm.removeFavorite(fav.dir) })
                }
            }
        }

        // Outils
        Text("Outils", style = KType.section, color = k.ink, modifier = Modifier.padding(start = 20.dp, top = 24.dp))
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val wasted = ToolsCache.duplicatesWasted
            val junk = ToolsCache.junkBytes
            val tiles = listOf(
                Triple(Tool.ANALYSIS, KIcons.Pie, internal?.let { "${Fmt.size(it.used)} utilisés" } ?: "Espace utilisé"),
                Triple(Tool.DUPLICATES, KIcons.Layers, wasted?.let { if (it > 0) "${Fmt.size(it)} à récupérer" else "Aucun doublon" } ?: "Fichiers en double"),
                Triple(Tool.CLEANER, KIcons.Sparkle, junk?.let { if (it > 0) "${Fmt.size(it)} à libérer" else "Tout est propre" } ?: "Fichiers inutiles"),
                Triple(
                    Tool.NETWORK, KIcons.Network,
                    if (ui.smbServers > 0) "${ui.smbServers} serveur${if (ui.smbServers > 1) "s" else ""}" else "SMB, FTP, SFTP, WebDAV",
                ),
                Triple(
                    Tool.TRASH, KIcons.Trash,
                    ui.trashCount?.let { n -> if (n == 0) "Vide" else "${if (n > 1) "$n éléments" else "1 élément"} · ${Fmt.size(ui.trashSize)}" } ?: "30 jours pour restaurer",
                ),
                Triple(Tool.APPS, KIcons.Apps, ui.userApps?.let { "$it apps installées" } ?: "Extraire, partager"),
                Triple(Tool.VAULT, KIcons.Lock, ui.vault ?: "Fichiers chiffrés"),
                Triple(Tool.BACKUP, KIcons.Backup, ui.backup ?: "Photos vers ton NAS ou PC"),
            )
            tiles.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (tool, icon, sub) ->
                        val tint = when (tool) {
                            Tool.ANALYSIS -> k.accentSoft to k.accentInk
                            Tool.DUPLICATES -> k.cats.getValue(Kind.VIDEO)
                            Tool.CLEANER -> k.okSoft to k.okInk
                            Tool.NETWORK -> k.cats.getValue(Kind.AUDIO)
                            Tool.TRASH -> k.dangerSoft to k.dangerInk
                            Tool.APPS -> k.cats.getValue(Kind.APK)
                            Tool.VAULT -> k.cats.getValue(Kind.ARCHIVE)
                            Tool.BACKUP -> k.sky
                        }
                        ToolTile(icon, tool.label, sub, tint, Modifier.weight(1f)) { onTool(tool) }
                    }
                }
            }
        }

        // Catégories
        Text("Catégories", style = KType.section, color = k.ink, modifier = Modifier.padding(start = 20.dp, top = 24.dp))
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Category.entries.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { cat ->
                        val stat = ui.stats[cat]
                        CategoryTile(cat, stat, Modifier.weight(1f)) { onOpenCategory(cat) }
                    }
                }
            }
        }

        // Accès rapide
        if (shortcuts.isNotEmpty()) {
            Text("Accès rapide", style = KType.section, color = k.ink, modifier = Modifier.padding(start = 20.dp, top = 24.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 12.dp),
            ) {
                items(shortcuts) { s -> KChip(s.label, s.icon, { onOpenDir(s.dir) }) }
            }
        }
    }

    if (settings) {
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { settings = false }, sheetState = state, containerColor = k.surface) {
            Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
                Text("Réglages", style = KType.title, color = k.ink, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                SettingRow("Fichiers cachés", "Afficher les fichiers et dossiers qui commencent par un point", showHidden, onShowHidden)
                SettingRow("Dossiers en premier", "Les dossiers restent en tête de liste, quel que soit le tri", foldersFirst, onFoldersFirst)
                Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    Text("Double volet", style = KType.bodyStrong, color = k.ink)
                    Text("Deux dossiers côte à côte, glisser-déposer de l’un à l’autre", style = KType.small, color = k.ink3)
                    Row(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(k.surface2).padding(4.dp)) {
                        be.elbejjati.filezz.app.data.DualPaneMode.entries.forEach { m ->
                            val on = m == dualPane
                            Box(
                                Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(11.dp))
                                    .background(if (on) k.surface else k.surface2)
                                    .clickable(role = Role.RadioButton, onClickLabel = "Double volet : ${m.label}") { onDualPane(m) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(m.label, style = if (on) KType.labelStrong else KType.label, color = if (on) k.ink else k.ink2)
                            }
                        }
                    }
                    Text(
                        "Automatique : sur tablette, en paysage et sur TV.",
                        style = KType.meta, color = k.ink3, modifier = Modifier.padding(top = 6.dp),
                    )
                }
                KDivider(Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text("Filezz ${BuildConfig.VERSION_NAME}", style = KType.bodyStrong, color = k.ink)
                    Text("Aucune publicité, aucun traceur. Tes fichiers ne quittent le téléphone que si tu lances le serveur Wi-Fi.", style = KType.small, color = k.ink3)
                }
            }
        }
    }
}

@Composable
private fun VolumeHeader(v: Volume, icon: ImageVector, primary: Boolean, onClick: () -> Unit) {
    val k = K.c
    Row(
        Modifier.fillMaxWidth().height(40.dp).clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(if (primary) k.accentSoft else k.surface2),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = if (primary) k.accent else k.ink2, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(v.label, style = KType.bodyStrong, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (primary) v.root.absolutePath else "${Fmt.size(v.free)} libres sur ${Fmt.size(v.total)}",
                style = KType.meta, color = k.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (!primary) UsageBar(v.usedFraction, k.ink2, 6.dp, Modifier.width(56.dp))
        Icon(KIcons.Chevron, null, tint = k.ink3, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun UsageBar(fraction: Float, color: androidx.compose.ui.graphics.Color, height: androidx.compose.ui.unit.Dp, modifier: Modifier) {
    val k = K.c
    Box(
        modifier
            .height(height)
            .clip(RoundedCornerShape(height / 2))
            .background(k.surface2)
            .semantics { contentDescription = "${(fraction * 100).toInt()} % utilisé" },
    ) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).clip(RoundedCornerShape(height / 2)).background(color))
    }
}

@Composable
private fun CategoryTile(cat: Category, stat: CategoryStat?, modifier: Modifier, onClick: () -> Unit) {
    val k = K.c
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(k.surface)
            .border(1.dp, k.border, RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(14.dp),
    ) {
        KindTile(cat.kind, size = 40.dp, radius = 12.dp, iconSize = 20.dp)
        Spacer(Modifier.height(12.dp))
        Text(cat.label, style = KType.labelStrong, color = k.ink, maxLines = 1)
        Text(
            when {
                stat == null -> "…"
                stat.count == 0 -> "Vide"
                else -> Fmt.size(stat.bytes)
            },
            style = KType.meta, color = k.ink3, maxLines = 1,
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun FavoriteRow(fav: Favorite, onOpen: () -> Unit, onRemove: () -> Unit) {
    val k = K.c
    var menu by remember { mutableStateOf(false) }
    val root = Storage.internalRoot.absolutePath
    val rel = fav.dir.absolutePath.removePrefix(root).trim('/').ifEmpty { "Stockage interne" }
    Box {
        Row(
            Modifier.fillMaxWidth().height(60.dp)
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true }, onLongClickLabel = "Options du favori")
                .padding(start = 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            KindTile(Kind.DIR, 40.dp, 12.dp, 20.dp)
            Column(Modifier.weight(1f)) {
                Text(fav.dir.name, style = KType.bodyStrong, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(rel, style = KType.meta.copy(fontFamily = KType.mono.fontFamily), color = k.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(Fmt.count(fav.count), style = KType.meta, color = k.ink3)
            Icon(KIcons.Chevron, null, tint = k.ink3, modifier = Modifier.size(20.dp))
        }
        DropdownMenu(menu, { menu = false }, containerColor = k.surface) {
            DropdownMenuItem(text = { Text("Retirer des favoris", style = KType.label) }, onClick = { menu = false; onRemove() })
        }
    }
}
