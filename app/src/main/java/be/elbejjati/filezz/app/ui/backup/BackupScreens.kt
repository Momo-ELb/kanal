package be.elbejjati.filezz.app.ui.backup

import be.elbejjati.filezz.app.util.tr
import be.elbejjati.filezz.app.util.trn

import android.app.Application
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import be.elbejjati.filezz.app.backup.Backups
import be.elbejjati.filezz.app.data.BackupConfig
import be.elbejjati.filezz.app.data.BackupOutcome
import be.elbejjati.filezz.app.data.BackupRun
import be.elbejjati.filezz.app.data.ConnRef
import be.elbejjati.filezz.app.data.ConnType
import be.elbejjati.filezz.app.data.Kind
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.data.RemoteEntry
import be.elbejjati.filezz.app.data.RemotePaths
import be.elbejjati.filezz.app.data.Remotes
import be.elbejjati.filezz.app.data.Storage
import be.elbejjati.filezz.app.server.LinkHub
import be.elbejjati.filezz.app.ui.components.KCard
import be.elbejjati.filezz.app.ui.components.KChip
import be.elbejjati.filezz.app.ui.components.KDivider
import be.elbejjati.filezz.app.ui.components.KSwitch
import be.elbejjati.filezz.app.ui.components.KindTile
import be.elbejjati.filezz.app.ui.components.PrimaryButton
import be.elbejjati.filezz.app.ui.components.SectionTitle
import be.elbejjati.filezz.app.ui.components.SettingRow
import be.elbejjati.filezz.app.ui.explorer.NameDialog
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.ui.tools.ToolHeader
import be.elbejjati.filezz.app.ui.vault.Note
import be.elbejjati.filezz.app.util.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class SourceRow(val dir: File, val label: String, val path: String, val count: Int?, val on: Boolean)

data class BackupUi(
    val cfg: BackupConfig = BackupConfig(),
    val dest: ConnRef? = null,
    val sources: List<SourceRow> = emptyList(),
    val history: List<BackupRun> = emptyList(),
    val message: String? = null,
)

class BackupViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    private val prefs = Prefs(app)
    private val _ui = MutableStateFlow(BackupUi())
    val ui: StateFlow<BackupUi> = _ui.asStateFlow()
    private val counts = HashMap<String, Int>()

    init {
        viewModelScope.launch { Backups.state.collect { load() } }
    }

    fun load() {
        val cfg = prefs.backup
        val dest = prefs.connections().firstOrNull { it.id == cfg.connId }
        val dirs = Backups.suggestions(cfg)
        fun rows() = dirs.map { d ->
            SourceRow(d, Backups.label(d), Backups.remoteSub(ctx, d), counts[d.absolutePath], d.absolutePath in cfg.sources)
        }
        _ui.update { it.copy(cfg = cfg, dest = dest, sources = rows(), history = Backups.index(ctx).history().take(6)) }
        val missing = dirs.filter { it.absolutePath !in counts }
        if (missing.isNotEmpty()) viewModelScope.launch {
            withContext(Dispatchers.IO) {
                missing.forEach { d ->
                    counts[d.absolutePath] = d.walkTopDown().onEnter { it == d || !it.name.startsWith(".") }
                        .count { it.isFile && !it.name.startsWith(".") }
                }
            }
            _ui.update { it.copy(sources = rows()) }
        }
    }

    private fun save(cfg: BackupConfig) {
        Backups.save(ctx, cfg)
        load()
    }

    fun setEnabled(on: Boolean) {
        val cfg = prefs.backup
        if (on && !cfg.configured) {
            _ui.update { it.copy(message = if (cfg.connId.isEmpty()) tr("Choisis d’abord une destination") else tr("Choisis au moins un dossier")) }
            return
        }
        save(cfg.copy(enabled = on))
        if (on) Backups.runNow(ctx)
    }

    fun toggle(dir: File) {
        val cfg = prefs.backup
        val p = dir.absolutePath
        val list = if (p in cfg.sources) cfg.sources - p else cfg.sources + p
        save(cfg.copy(sources = list, enabled = cfg.enabled && list.isNotEmpty()))
    }

    /** Ajoute un dossier (menu de l'explorateur « Sauvegarder automatiquement »). */
    fun addSource(path: String) {
        val cfg = prefs.backup
        if (path in cfg.sources) return
        save(cfg.copy(sources = cfg.sources + path))
        _ui.update { it.copy(message = tr("« %1\$s » ajouté à la sauvegarde", File(path).name)) }
    }

    fun setWifiOnly(on: Boolean) = save(prefs.backup.copy(wifiOnly = on))
    fun setCharging(on: Boolean) = save(prefs.backup.copy(chargingOnly = on))

    fun setDestination(connId: String, remoteDir: String) {
        val cfg = prefs.backup
        save(cfg.copy(connId = connId, remoteDir = remoteDir))
    }

    fun runNow() {
        if (!prefs.backup.configured) return
        Backups.runNow(ctx)
    }

    fun consumeMessage() = _ui.update { it.copy(message = null) }
}

/** Sauvegarde automatique : état, destination, dossiers, conditions, historique. */
@Composable
fun BackupScreen(
    addPath: String?,
    onPathTaken: () -> Unit,
    onBack: () -> Unit,
    onChooseFolder: () -> Unit,
    vm: BackupViewModel = viewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val state by Backups.state.collectAsStateWithLifecycle()
    val k = K.c
    val context = LocalContext.current
    BackHandler(onBack = onBack)
    LaunchedEffect(Unit) { vm.load() }
    LaunchedEffect(addPath) { if (addPath != null) { vm.addSource(addPath); onPathTaken() } }
    LaunchedEffect(ui.message) { ui.message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show(); vm.consumeMessage() } }
    val cfg = ui.cfg

    Column(Modifier.fillMaxSize().background(k.bg).statusBarsPadding()) {
        ToolHeader(tr("Sauvegarde automatique"), tr("Photos et dossiers vers un serveur"), onBack) {
            KSwitch(cfg.enabled, vm::setEnabled, modifier = Modifier.padding(end = 4.dp).semantics { contentDescription = tr("Sauvegarde automatique") })
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 640.dp)
                .verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp),
        ) {
            StatusCard(cfg, ui.dest, state, onRunNow = vm::runNow)

            SectionTitle(tr("Destination"), Modifier.padding(top = 24.dp, bottom = 12.dp))
            KCard(Modifier.fillMaxWidth(), padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconTile(if (ui.dest != null) be.elbejjati.filezz.app.ui.network.connIcon(ui.dest!!.type, ui.dest!!.kind) else KIcons.Server)
                    Column(Modifier.weight(1f)) {
                        Text(ui.dest?.let { "${it.label} · ${it.type.label}" } ?: tr("Pas encore choisie"), style = KType.bodyStrong, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (ui.dest != null) cfg.remoteDir.ifEmpty { tr("Dossier de départ") } else tr("NAS, PC, WebDAV ou appareil Filezz enregistré"),
                            style = if (ui.dest != null) KType.mono.copy(fontSize = KType.meta.fontSize) else KType.meta, color = k.ink3, maxLines = 2,
                        )
                    }
                    SmallButton(if (ui.dest != null) tr("Changer") else tr("Choisir"), onChooseFolder)
                }
            }

            SectionTitle(tr("Dossiers à sauvegarder"), Modifier.padding(top = 24.dp, bottom = 12.dp)) {
                Text(tr("%1\$s sur %2\$s", ui.sources.count { it.on }, ui.sources.size), style = KType.meta, color = k.ink3)
            }
            KCard(Modifier.fillMaxWidth()) {
                if (ui.sources.isEmpty()) {
                    Text(tr("Aucun dossier photo trouvé."), style = KType.small, color = k.ink3, modifier = Modifier.padding(16.dp))
                }
                ui.sources.forEachIndexed { i, s ->
                    if (i > 0) KDivider()
                    SourceItem(s) { vm.toggle(s.dir) }
                }
            }
            Text(
                tr("Autre dossier : dans l’explorateur, menu du dossier › Sauvegarder automatiquement."),
                style = KType.meta, color = k.ink3, modifier = Modifier.padding(top = 8.dp),
            )

            SectionTitle(tr("Quand"), Modifier.padding(top = 24.dp, bottom = 12.dp))
            KCard(Modifier.fillMaxWidth()) {
                SettingRow(tr("Seulement en Wi-Fi"), tr("Jamais sur les données mobiles"), cfg.wifiOnly, vm::setWifiOnly)
                KDivider()
                SettingRow(tr("Seulement en charge"), tr("Attend que l’appareil soit branché"), cfg.chargingOnly, vm::setCharging)
            }
            Spacer(Modifier.height(12.dp))
            Note(
                tr("Toutes les 15 minutes, dès que la destination répond, les nouveaux fichiers partent. Rien n’est jamais supprimé, ni ici ni sur la destination."),
                KIcons.Info,
            )

            if (ui.history.isNotEmpty()) {
                SectionTitle(tr("Dernières sauvegardes"), Modifier.padding(top = 24.dp, bottom = 12.dp))
                KCard(Modifier.fillMaxWidth()) {
                    ui.history.forEachIndexed { i, r ->
                        if (i > 0) KDivider()
                        HistoryRow(r)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusCard(cfg: BackupConfig, dest: ConnRef?, state: Backups.State, onRunNow: () -> Unit) {
    val k = K.c
    val last = state.last
    val p = state.progress
    KCard(Modifier.fillMaxWidth(), padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            val (icon, tint) = when {
                state.active -> KIcons.Backup to (k.accentSoft to k.accent)
                !cfg.configured -> KIcons.Backup to k.sky
                last?.outcome == BackupOutcome.OK -> KIcons.Check to (k.okSoft to k.okInk)
                last?.outcome == BackupOutcome.ERROR -> KIcons.Info to (k.dangerSoft to k.dangerInk)
                else -> KIcons.Backup to (k.surface2 to k.ink2)
            }
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(tint.first), contentAlignment = Alignment.Center) {
                if (state.active) CircularProgressIndicator(color = tint.second, strokeWidth = 2.5.dp, modifier = Modifier.size(24.dp))
                else Icon(icon, null, tint = tint.second, modifier = Modifier.size(24.dp))
            }
            Column(Modifier.weight(1f)) {
                val (title, sub) = when {
                    state.active && p != null -> tr("Envoi en cours") to tr("%1\$s · %2\$s sur %3\$s", p.name, p.index, p.total)
                    state.active -> tr("Sauvegarde en cours") to tr("Recherche des nouveaux fichiers…")
                    !cfg.configured -> tr("Pas encore prête") to tr("Choisis une destination et au moins un dossier.")
                    last == null -> tr("En attente") to tr("Première sauvegarde dès que %1\$s répond.", dest?.label ?: tr("la destination"))
                    else -> when (last.outcome) {
                        BackupOutcome.OK -> tr("À jour") to buildString {
                            append(tr("Dernière sauvegarde %1\$s", ago(last.at)))
                            append(if (last.sent > 0) " · ${files(last.sent)}, ${Fmt.size(last.bytes)}" else tr(" · rien de nouveau"))
                        }
                        BackupOutcome.UNREACHABLE -> tr("En attente de la destination") to
                            tr("%1\$s ne répond pas (%2\$s). Nouvel essai automatique.", dest?.label ?: tr("La destination"), ago(last.at))
                        BackupOutcome.CANCELLED -> tr("Interrompue") to tr("Elle reprendra à la prochaine passe.")
                        BackupOutcome.ERROR -> tr("Erreur") to last.message.ifEmpty { tr("Sauvegarde impossible") }
                    }
                }
                Text(title, style = KType.title, color = k.ink)
                Text(sub, style = KType.small, color = k.ink2, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        if (state.active && p != null && p.totalBytes > 0) {
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { (p.bytes.toFloat() / p.totalBytes).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = k.accent, trackColor = k.surface2, drawStopIndicator = {},
            )
            Text(tr("%1\$s sur %2\$s", Fmt.size(p.bytes), Fmt.size(p.totalBytes)), style = KType.meta, color = k.ink3, modifier = Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.height(14.dp))
        PrimaryButton(
            tr("Sauvegarder maintenant"), onRunNow, icon = KIcons.Backup, enabled = cfg.configured && !state.active,
            container = k.surface2, content = k.accentInk, height = 52.dp,
        )
    }
}

@Composable
private fun SourceItem(s: SourceRow, onToggle: () -> Unit) {
    val k = K.c
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp)
            .toggleable(value = s.on, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        KindTile(Kind.IMAGE, size = 40.dp, radius = 12.dp, iconSize = 20.dp)
        Column(Modifier.weight(1f)) {
            Text(s.label, style = KType.bodyStrong, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                s.path + (s.count?.let { " · ${files(it)}" } ?: ""),
                style = KType.mono.copy(fontSize = KType.meta.fontSize), color = k.ink3, maxLines = 2,
            )
        }
        Box(
            Modifier.size(24.dp).clip(RoundedCornerShape(8.dp))
                .background(if (s.on) k.accent else Color.Transparent)
                .then(if (s.on) Modifier else Modifier.border(2.dp, k.border, RoundedCornerShape(8.dp))),
            contentAlignment = Alignment.Center,
        ) {
            if (s.on) Icon(KIcons.Check, null, tint = k.onAccent, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun HistoryRow(r: BackupRun) {
    val k = K.c
    val (text, color) = when (r.outcome) {
        BackupOutcome.OK -> (if (r.sent > 0) tr("%1\$s envoyé%2\$s · %3\$s", files(r.sent), if (r.sent > 1) "s" else "", Fmt.size(r.bytes)) else tr("Rien de nouveau")) to k.ink2
        BackupOutcome.UNREACHABLE -> tr("Destination injoignable") to k.ink3
        BackupOutcome.CANCELLED -> tr("Interrompue après %1\$s", files(r.sent)) to k.ink3
        BackupOutcome.ERROR -> (r.message.ifEmpty { tr("Erreur") }) to k.dangerInk
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(Fmt.dateTime(r.at), style = KType.small, color = k.ink3, modifier = Modifier.widthIn(min = 120.dp).padding(end = 12.dp))
        Text(text, style = KType.small, color = color, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun IconTile(icon: ImageVector) {
    val k = K.c
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(k.accentSoft), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = k.accent, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun SmallButton(text: String, onClick: () -> Unit) {
    val k = K.c
    Box(
        Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(k.surface2)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = KType.labelStrong, color = k.ink)
    }
}

private fun files(n: Int) = trn(n, tr("%1\$s fichier", n), tr("%1\$s fichiers", n))

/** « à l'instant », « il y a 4 min », « il y a 2 h », sinon la date. */
fun ago(ms: Long): String {
    val d = System.currentTimeMillis() - ms
    return when {
        d < 60_000 -> tr("à l’instant")
        d < 3_600_000 -> tr("il y a %1\$s min", d / 60_000)
        d < 86_400_000 -> tr("il y a %1\$s h", d / 3_600_000)
        else -> tr("le %1\$s", Fmt.date(ms))
    }
}

// =============================================================================================
// Choisir la destination : une connexion enregistrée, puis un dossier
// =============================================================================================

data class FolderPickUi(
    val conns: List<ConnRef> = emptyList(),
    val conn: ConnRef? = null,
    val path: String = "",
    val dirs: List<RemoteEntry> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

class BackupFolderViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)
    private val _ui = MutableStateFlow(FolderPickUi())
    val ui: StateFlow<FolderPickUi> = _ui.asStateFlow()

    init {
        val conns = prefs.connections()
        val cfg = prefs.backup
        val current = conns.firstOrNull { it.id == cfg.connId }
        // Le dossier choisi la dernière fois, sans le nom de l'appareil ajouté par Filezz.
        val start = if (current != null) cfg.remoteDir.substringBeforeLast('/', "") else ""
        _ui.value = FolderPickUi(conns = conns)
        (current ?: conns.firstOrNull())?.let { select(it, if (current != null) start else "") }
    }

    fun select(c: ConnRef, path: String = "") {
        _ui.update { it.copy(conn = c, path = path) }
        load()
    }

    fun open(path: String) {
        _ui.update { it.copy(path = path) }
        load()
    }

    fun load() {
        val c = _ui.value.conn ?: return
        val path = _ui.value.path
        _ui.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching { (prefs.remoteFs(c.id) ?: error(tr("Connexion introuvable"))).list(path).filter { it.isDir }.sortedBy { it.name.lowercase() } }
            }
            if (_ui.value.conn?.id != c.id || _ui.value.path != path) return@launch
            _ui.update { it.copy(loading = false, dirs = r.getOrDefault(emptyList()), error = r.exceptionOrNull()?.let { e -> Remotes.describe(e) }) }
        }
    }

    fun mkdir(name: String) {
        val c = _ui.value.conn ?: return
        val target = RemotePaths.join(_ui.value.path, name)
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { prefs.remoteFs(c.id)!!.mkdir(target) } }
            if (r.isSuccess) open(target) else _ui.update { it.copy(error = Remotes.describe(r.exceptionOrNull()!!)) }
        }
    }

    /** SMB : il faut entrer dans un partage (la racine liste les partages). */
    val canChoose: Boolean get() = _ui.value.conn != null && !(_ui.value.conn?.type == ConnType.SMB && _ui.value.path.isEmpty())
}

@Composable
fun BackupFolderScreen(
    onBack: () -> Unit,
    onChosen: (connId: String, remoteDir: String) -> Unit,
    onOpenNetwork: () -> Unit,
    vm: BackupFolderViewModel = viewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val k = K.c
    val context = LocalContext.current
    var newFolder by remember { mutableStateOf(false) }
    val device = remember { LinkHub.deviceName(context).replace('/', '-').trim() }
    BackHandler {
        if (ui.path.isNotEmpty()) vm.open(RemotePaths.parent(ui.path)) else onBack()
    }
    val folderName = ui.path.substringAfterLast('/').ifEmpty { ui.conn?.label ?: "" }

    Column(Modifier.fillMaxSize().background(k.bg).statusBarsPadding()) {
        ToolHeader(tr("Où sauvegarder ?"), tr("Choisis la connexion et le dossier"), onBack)
        if (ui.conns.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(top = 48.dp, start = 32.dp, end = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                IconTile(KIcons.Server)
                Spacer(Modifier.height(16.dp))
                Text(tr("Aucune connexion enregistrée"), style = KType.bodyStrong, color = k.ink)
                Spacer(Modifier.height(6.dp))
                Text(tr("Ajoute ton NAS, ton PC (SFTP), un WebDAV ou appaire un appareil Filezz."), style = KType.small, color = k.ink3, textAlign = TextAlign.Center)
                Spacer(Modifier.height(20.dp))
                PrimaryButton(tr("Ajouter une connexion"), onOpenNetwork, icon = KIcons.Plus)
            }
            return@Column
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            items(ui.conns, key = { it.id }) { c ->
                KChip(c.label, be.elbejjati.filezz.app.ui.network.connIcon(c.type, c.kind), { vm.select(c) }, selected = c.id == ui.conn?.id)
            }
        }
        val crumbs = listOf("" to (ui.conn?.label ?: "")) + ui.path.split('/').filter { it.isNotEmpty() }
            .runningReduce { a, b -> "$a/$b" }.map { it to it.substringAfterLast('/') }
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 12.dp)) {
            itemsIndexed(crumbs) { i, (path, label) ->
                val last = i == crumbs.lastIndex
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (i > 0) Icon(KIcons.Chevron, null, tint = k.ink3, modifier = Modifier.padding(end = 4.dp).size(16.dp))
                    Box(
                        Modifier.height(32.dp).clip(RoundedCornerShape(16.dp)).background(if (last) k.accentSoft else k.surface2)
                            .clickable(enabled = !last, role = Role.Button) { vm.open(path) }.padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, style = KType.smallStrong, color = if (last) k.accentInk else k.ink2, maxLines = 1)
                    }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                ui.loading -> CircularProgressIndicator(color = k.accent, strokeWidth = 3.dp, modifier = Modifier.align(Alignment.Center).size(32.dp))
                ui.error != null -> Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tr("Connexion impossible : %1\$s", ui.error), style = KType.text, color = k.ink2, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    SmallButton(tr("Réessayer"), vm::load)
                }
                else -> LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp)) {
                    item {
                        KCard(Modifier.fillMaxWidth()) {
                            if (ui.dirs.isEmpty()) Text(tr("Aucun sous-dossier"), style = KType.small, color = k.ink3, modifier = Modifier.padding(16.dp))
                            ui.dirs.forEachIndexed { i, d ->
                                if (i > 0) KDivider()
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = Role.Button) { vm.open(d.path) }.padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    KindTile(Kind.DIR, size = 40.dp, radius = 12.dp, iconSize = 20.dp)
                                    Text(d.name, style = KType.body, color = k.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Icon(KIcons.Chevron, null, tint = k.ink3, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                    if (vm.canChoose) item {
                        Row(
                            Modifier.padding(top = 12.dp).height(44.dp).clip(RoundedCornerShape(22.dp)).clickable(role = Role.Button) { newFolder = true }.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(KIcons.FolderPlus, null, tint = k.accentInk, modifier = Modifier.size(20.dp))
                            Text(tr("Nouveau dossier"), style = KType.labelStrong, color = k.accentInk)
                        }
                    }
                    item {
                        Box(Modifier.padding(top = 12.dp)) {
                            Note(
                                if (vm.canChoose) tr("Filezz range tes fichiers dans « %1\$s/DCIM/Camera »… : un sous-dossier pour cet appareil, puis le chemin de chaque dossier sauvegardé.", RemotePaths.join(ui.path, device).ifEmpty { device })
                                else tr("Ouvre d’abord un partage du serveur."),
                                KIcons.Folder,
                            )
                        }
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().background(k.surface).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
            PrimaryButton(
                tr("Sauvegarder dans « %1\$s »", folderName),
                { ui.conn?.let { c -> onChosen(c.id, RemotePaths.join(ui.path, device)) } },
                icon = KIcons.Check,
                enabled = vm.canChoose && !ui.loading && ui.error == null,
            )
        }
    }
    if (newFolder) {
        NameDialog(tr("Nouveau dossier"), "", tr("Créer"), selectBaseName = false, onDismiss = { newFolder = false }, onConfirm = { vm.mkdir(it); newFolder = false })
    }
}
