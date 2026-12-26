@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)

package be.elbejjati.filezz.app.ui.vault

import be.elbejjati.filezz.app.util.tr
import be.elbejjati.filezz.app.util.trn

import android.app.Application
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import be.elbejjati.filezz.app.data.Kinds
import be.elbejjati.filezz.app.data.Kind
import be.elbejjati.filezz.app.data.Storage
import be.elbejjati.filezz.app.data.VaultBiometric
import be.elbejjati.filezz.app.data.VaultEntry
import be.elbejjati.filezz.app.data.VaultListing
import be.elbejjati.filezz.app.data.VaultSession
import be.elbejjati.filezz.app.data.VaultStore
import be.elbejjati.filezz.app.data.WrongPasswordException
import be.elbejjati.filezz.app.ui.components.KCard
import be.elbejjati.filezz.app.ui.components.KIconButton
import be.elbejjati.filezz.app.ui.components.KindTile
import be.elbejjati.filezz.app.ui.components.PrimaryButton
import be.elbejjati.filezz.app.ui.components.SettingRow
import be.elbejjati.filezz.app.ui.components.rememberKeyboardOnClick
import be.elbejjati.filezz.app.ui.explorer.NameDialog
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.ui.tools.ToolHeader
import be.elbejjati.filezz.app.util.Fmt
import be.elbejjati.filezz.app.util.Intents
import be.elbejjati.filezz.app.util.MediaScan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream

/** Chiffrement ou déchiffrement en cours. */
data class VaultOp(val title: String, val name: String, val done: Long, val total: Long)

data class VaultUi(
    val exists: Boolean = false,
    val open: Boolean = false,
    val folder: String = "",
    val listing: VaultListing = VaultListing(emptyList(), emptyList()),
    val fileCount: Int = 0,
    val totalSize: Long = 0,
    val working: Boolean = false,
    val wrongPassword: Boolean = false,
    val op: VaultOp? = null,
    val message: String? = null,
    val pending: List<String> = emptyList(),
    val bioAvailable: Boolean = false,
    val bioEnabled: Boolean = false,
    val bioReason: String? = null,
    /** Copie déchiffrée à afficher (visionneuse ou autre app), puis remise à null. */
    val show: File? = null,
)

class VaultViewModel(app: Application) : AndroidViewModel(app) {
    private val _ui = MutableStateFlow(VaultUi())
    val ui: StateFlow<VaultUi> = _ui.asStateFlow()
    private val ctx get() = getApplication<Application>()

    /** Copies déchiffrées ouvertes : si l'éditeur les modifie, elles sont rechiffrées au retour. */
    private val opened = HashMap<String, Pair<File, Long>>()

    init {
        viewModelScope.launch { VaultSession.store.collect { refresh() } }
    }

    fun refresh() {
        viewModelScope.launch {
            val exists = withContext(Dispatchers.IO) { VaultSession.exists() }
            val s = VaultSession.store.value
            val folder = _ui.value.folder
            _ui.update {
                it.copy(
                    exists = exists,
                    open = s != null,
                    listing = s?.list(folder) ?: VaultListing(emptyList(), emptyList()),
                    fileCount = s?.entries()?.size ?: 0,
                    totalSize = s?.totalSize() ?: 0,
                    bioAvailable = VaultBiometric.available(ctx),
                    bioEnabled = VaultBiometric.enabled(ctx),
                    bioReason = VaultBiometric.unavailableReason(ctx),
                )
            }
        }
    }

    fun setPending(paths: List<String>) {
        if (paths.isEmpty()) return
        _ui.update { it.copy(pending = paths) }
        if (VaultSession.isOpen) runPending()
    }

    fun consumeMessage() = _ui.update { it.copy(message = null) }
    /** En quittant l'écran sans ouvrir le coffre : la demande « Mettre au coffre » est abandonnée. */
    fun clearPending() = _ui.update { it.copy(pending = emptyList()) }
    fun consumeShow() = _ui.update { it.copy(show = null) }
    private fun say(msg: String) = _ui.update { it.copy(message = msg) }

    fun create(password: String) {
        _ui.update { it.copy(working = true) }
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { VaultSession.create(ctx, password) } }
            _ui.update { it.copy(working = false) }
            r.onFailure { say(tr("Création impossible : %1\$s", it.message)) }
            r.onSuccess { say(tr("Coffre créé")); runPending() }
            refresh()
        }
    }

    fun unlock(password: String) {
        _ui.update { it.copy(working = true, wrongPassword = false) }
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { VaultSession.unlock(ctx, password) } }
            _ui.update { it.copy(working = false, wrongPassword = r.exceptionOrNull() is WrongPasswordException) }
            r.exceptionOrNull()?.takeIf { it !is WrongPasswordException }?.let { say(tr("Ouverture impossible : %1\$s", it.message)) }
            if (r.isSuccess) runPending()
            refresh()
        }
    }

    fun unlockWithKey(key: ByteArray) {
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { VaultSession.unlockWithKey(ctx, key) } }
            key.fill(0)
            r.onFailure { say(tr("Ouverture impossible : %1\$s", it.message)) }
            if (r.isSuccess) runPending()
            refresh()
        }
    }

    fun lock() {
        viewModelScope.launch {
            VaultSession.lockNow(ctx)
            opened.clear()
            _ui.update { it.copy(folder = "") }
            refresh()
        }
    }

    fun openFolder(name: String) {
        _ui.update { it.copy(folder = listOf(it.folder, name).filter { f -> f.isNotEmpty() }.joinToString("/")) }
        refresh()
    }

    /** Remonte d'un dossier ; faux si on est déjà à la racine du coffre. */
    fun up(): Boolean {
        val f = _ui.value.folder
        if (f.isEmpty()) return false
        _ui.update { it.copy(folder = f.substringBeforeLast('/', "")) }
        refresh()
        return true
    }

    private fun progress(title: String, total: Long): (Long, String) -> Unit {
        var done = 0L
        return { n, name ->
            done += n
            _ui.update { it.copy(op = VaultOp(title, name, done, total)) }
        }
    }

    /** Fichiers choisis dans l'explorateur : chiffrés, vérifiés, puis supprimés de leur emplacement. */
    private fun runPending() {
        val paths = _ui.value.pending
        if (paths.isEmpty() || !VaultSession.isOpen) return
        _ui.update { it.copy(pending = emptyList()) }
        viewModelScope.launch {
            val files = paths.map { File(it) }.filter { it.exists() }
            val total = withContext(Dispatchers.IO) { files.sumOf { f -> if (f.isDirectory) f.walkTopDown().filter { it.isFile }.sumOf { it.length() } else f.length() } }
            val onBytes = progress(tr("Chiffrement"), total)
            _ui.update { it.copy(op = VaultOp(tr("Chiffrement"), files.firstOrNull()?.name ?: "", 0, total)) }
            var moved = 0
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    VaultSession.withStore { s ->
                        for (f in files) {
                            val gone = MediaScan.filesUnder(listOf(f))
                            val added = s.add(f, "", onBytes)
                            // Relecture complète avant de supprimer l'original : rien n'est perdu si le chiffrement a raté.
                            for (e in added) {
                                val n = CountingSink().also { s.read(e, it) }.count
                                if (n != e.size) throw java.io.IOException(tr("vérification de %1\$s ratée", e.name))
                            }
                            if (f.deleteRecursively()) moved++
                            MediaScan.scan(ctx, gone)
                        }
                    }
                }
            }
            _ui.update { it.copy(op = null) }
            result.onFailure { say(tr("Échec : %1\$s. Les fichiers pas encore chiffrés sont restés à leur place.", it.message)) }
            result.onSuccess { say(trn(moved, tr("1 élément mis au coffre"), tr("%1\$s éléments mis au coffre", moved))) }
            refresh()
        }
    }

    private suspend fun decrypt(e: VaultEntry): File? {
        val dir = File(VaultSession.openCache(ctx), e.id)
        val target = File(dir, e.name)
        if (target.isFile && target.length() == e.size && opened[e.id] != null) return target
        val onBytes = progress(tr("Déchiffrement"), e.size)
        val r = withContext(Dispatchers.IO) {
            runCatching {
                dir.deleteRecursively()
                dir.mkdirs()
                VaultSession.withStore { s -> target.outputStream().buffered().use { out -> s.read(e, out) { n -> onBytes(n, e.name) } } }
                if (e.modified > 0) target.setLastModified(e.modified)
                target
            }
        }
        _ui.update { it.copy(op = null) }
        r.onFailure { say(tr("Ouverture impossible : %1\$s", it.message)) }
        return r.getOrNull()?.also { opened[e.id] = it to it.lastModified() }
    }

    fun open(e: VaultEntry) {
        viewModelScope.launch { decrypt(e)?.let { f -> _ui.update { it.copy(show = f) } } }
    }

    fun share(e: VaultEntry) {
        viewModelScope.launch { decrypt(e)?.let { Intents.share(ctx, listOf(it)) } }
    }

    /** Au retour d'une visionneuse : les copies modifiées (éditeur de texte) sont rechiffrées dans le coffre. */
    fun syncBack() {
        if (opened.isEmpty() || !VaultSession.isOpen) return
        viewModelScope.launch {
            val changed = opened.filter { (_, v) -> v.first.isFile && v.first.lastModified() != v.second }
            if (changed.isEmpty()) return@launch
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    VaultSession.withStore { s ->
                        changed.forEach { (id, v) ->
                            val e = s.entries().firstOrNull { it.id == id } ?: return@forEach
                            val fresh = s.replace(e, v.first)
                            opened.remove(id)
                            opened[fresh.id] = v.first to v.first.lastModified()
                        }
                    }
                }
            }
            r.onSuccess { say(trn(changed.size, tr("Modification enregistrée dans le coffre"), tr("Modifications enregistrées dans le coffre"))) }
            r.onFailure { say(tr("Enregistrement impossible : %1\$s", it.message)) }
            refresh()
        }
    }

    /** Déchiffre le fichier à son emplacement d'origine (ou dans Download) et le retire du coffre. */
    fun takeOut(e: VaultEntry) {
        viewModelScope.launch {
            val dest = e.origin.takeIf { it.isNotBlank() }?.let { File(it) }
                ?: File(Storage.internalRoot, Environment.DIRECTORY_DOWNLOADS)
            val onBytes = progress(tr("Déchiffrement"), e.size)
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    VaultSession.withStore { s ->
                        val out = s.exportTo(e, dest) { n -> onBytes(n, e.name) }
                        s.delete(e)
                        out
                    }
                }
            }
            _ui.update { it.copy(op = null) }
            r.onSuccess { f ->
                MediaScan.scan(ctx, listOf(f.absolutePath))
                say(tr("« %1\$s » remis dans %2\$s", f.name, where(f.parentFile)))
            }
            r.onFailure { say(tr("Impossible de sortir le fichier : %1\$s", it.message)) }
            refresh()
        }
    }

    fun rename(e: VaultEntry, name: String) = act { s -> s.rename(e, name); tr("Renommé en « %1\$s »", name) }

    fun delete(e: VaultEntry) = act { s -> s.delete(e); File(VaultSession.openCache(ctx), e.id).deleteRecursively(); tr("« %1\$s » supprimé du coffre", e.name) }

    fun deleteFolder(name: String) = act { s ->
        val path = listOf(_ui.value.folder, name).filter { it.isNotEmpty() }.joinToString("/")
        val n = s.deleteFolder(path)
        tr("« %1\$s » supprimé du coffre (%2\$s)", name, trn(n, tr("1 fichier"), tr("%1\$s fichiers", n)))
    }

    fun changePassword(old: String, new: String, done: (Boolean) -> Unit) {
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    VaultStore.unlock(VaultSession.dir, old).lock() // vérifie l'ancien mot de passe
                    VaultSession.withStore { s -> s.changePassword(new) }
                }
            }
            done(r.isSuccess)
            if (r.isSuccess) say(tr("Mot de passe changé"))
            else if (r.exceptionOrNull() !is WrongPasswordException) say(tr("Échec : %1\$s", r.exceptionOrNull()?.message))
        }
    }

    private fun act(block: suspend (VaultStore) -> String) {
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { VaultSession.withStore(block) } }
            say(r.getOrElse { tr("Échec : %1\$s", it.message) })
            refresh()
        }
    }

    companion object {
        fun where(dir: File?): String {
            val root = Storage.internalRoot.absolutePath
            val p = dir?.absolutePath ?: return tr("son dossier")
            return if (p.startsWith(root)) p.removePrefix(root).trim('/').ifEmpty { tr("Stockage interne") } else p
        }
    }
}

private class CountingSink : OutputStream() {
    var count = 0L
    override fun write(b: Int) { count++ }
    override fun write(b: ByteArray, off: Int, len: Int) { count += len }
}

/**
 * Coffre chiffré : création (mot de passe), ouverture (mot de passe ou empreinte), contenu.
 * [pending] : chemins choisis dans l'explorateur (« Mettre au coffre »), chiffrés dès que le coffre est ouvert.
 */
@Composable
fun VaultScreen(
    pending: List<String>,
    onPendingTaken: () -> Unit,
    onBack: () -> Unit,
    onView: (File) -> Unit,
    vm: VaultViewModel = viewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val k = K.c
    val context = LocalContext.current
    LaunchedEffect(pending) {
        if (pending.isNotEmpty()) {
            vm.setPending(pending)
            onPendingTaken()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh(); vm.syncBack() }
    DisposableEffect(Unit) { onDispose { vm.clearPending() } }
    LaunchedEffect(ui.message) { ui.message?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show(); vm.consumeMessage() } }
    LaunchedEffect(ui.show) {
        ui.show?.let { f ->
            if (be.elbejjati.filezz.app.ui.viewer.Viewers.kindOf(f) != null) onView(f) else Intents.open(context, f)
            vm.consumeShow()
        }
    }
    BackHandler { if (!vm.up()) onBack() }

    Box(Modifier.fillMaxSize().background(k.surface)) {
        when {
            !ui.exists -> SetupView(ui, onBack, vm::create)
            !ui.open -> LockedView(ui, onBack, vm::unlock, vm::unlockWithKey)
            else -> OpenView(ui, vm, onBack)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Création
// ---------------------------------------------------------------------------------------------

@Composable
private fun SetupView(ui: VaultUi, onBack: () -> Unit, onCreate: (String) -> Unit) {
    val k = K.c
    var p1 by rememberSaveable { mutableStateOf("") }
    var p2 by rememberSaveable { mutableStateOf("") }
    val tooShort = p1.isNotEmpty() && p1.length < VaultStore.MIN_PASSWORD
    val mismatch = p2.isNotEmpty() && p1 != p2
    val valid = p1.length >= VaultStore.MIN_PASSWORD && p1 == p2 && !ui.working
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        ToolHeader(tr("Coffre"), tr("Pas encore créé"), onBack)
        Column(
            Modifier.weight(1f).fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 560.dp)
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                SafeTile(64)
                Text(tr("Crée ton coffre"), style = KType.display, color = k.ink)
            }
            if (ui.pending.isNotEmpty()) {
                Note(
                    tr("Crée-le pour y mettre %1\$s.", trn(ui.pending.size, tr("l’élément choisi"), tr("les %1\$s éléments choisis", ui.pending.size))),
                    KIcons.Info, k.accentSoft, k.accentInk,
                )
            }
            Point(KIcons.Lock, tr("Fichiers et noms chiffrés en AES-256 : sans le mot de passe, ils sont illisibles, même branchés sur un PC."))
            Point(KIcons.Fingerprint, tr("Ouverture avec ton empreinte, une fois le coffre créé."))
            Point(KIcons.Eye, tr("Rien n’apparaît dans la galerie ni dans les autres apps."))
            PasswordField(tr("Mot de passe du coffre"), p1, { p1 = it }, error = if (tooShort) tr("%1\$s caractères au moins", VaultStore.MIN_PASSWORD) else null,
                hint = tr("%1\$s caractères au moins", VaultStore.MIN_PASSWORD), imeAction = ImeAction.Next)
            PasswordField(tr("Confirme le mot de passe"), p2, { p2 = it }, error = if (mismatch) tr("Les deux mots de passe ne sont pas les mêmes") else null,
                imeAction = ImeAction.Done, onDone = { if (valid) onCreate(p1) })
            Note(
                tr("Si tu oublies ce mot de passe, personne ne pourra rouvrir le coffre, pas même Filezz. Note-le dans un endroit sûr."),
                KIcons.Shield, k.dangerSoft, k.dangerInk,
            )
        }
        Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 16.dp)) {
            PrimaryButton(if (ui.working) tr("Création…") else tr("Créer le coffre"), { onCreate(p1) }, icon = KIcons.Lock, enabled = valid)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Verrouillé
// ---------------------------------------------------------------------------------------------

@Composable
private fun LockedView(ui: VaultUi, onBack: () -> Unit, onUnlock: (String) -> Unit, onKey: (ByteArray) -> Unit) {
    val k = K.c
    val context = LocalContext.current
    var pw by rememberSaveable { mutableStateOf("") }
    var bioError by remember { mutableStateOf<String?>(null) }
    val activity = context as? FragmentActivity
    val canBio = ui.bioEnabled && ui.bioAvailable && activity != null
    fun bio() {
        if (activity == null) return
        VaultBiometric.unlock(activity, onKey = onKey, onError = { e -> bioError = e })
    }
    // Empreinte activée : la demande s'ouvre tout de suite (le mot de passe reste possible).
    LaunchedEffect(canBio) { if (canBio) bio() }
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        ToolHeader(tr("Coffre"), tr("Verrouillé"), onBack)
        Column(
            Modifier.weight(1f).fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 520.dp)
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(32.dp))
            SafeTile(96)
            Spacer(Modifier.height(14.dp))
            Text(tr("Coffre verrouillé"), style = KType.display, color = k.ink)
            Spacer(Modifier.height(6.dp))
            Text(
                if (ui.pending.isNotEmpty()) tr("Ouvre-le pour y mettre %1\$s.", trn(ui.pending.size, tr("l’élément choisi"), tr("les %1\$s éléments choisis", ui.pending.size)))
                else tr("Il se referme tout seul une minute après que tu quittes Filezz."),
                style = KType.text, color = k.ink2, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            PasswordField(
                tr("Mot de passe du coffre"), pw, { pw = it },
                error = if (ui.wrongPassword) tr("Mot de passe incorrect") else null,
                imeAction = ImeAction.Done, onDone = { if (pw.isNotEmpty() && !ui.working) onUnlock(pw) },
                autoFocus = !canBio,
            )
            Spacer(Modifier.height(14.dp))
            PrimaryButton(if (ui.working) tr("Ouverture…") else tr("Ouvrir"), { onUnlock(pw) }, icon = KIcons.Unlock, enabled = pw.isNotEmpty() && !ui.working)
            if (canBio) {
                Spacer(Modifier.height(10.dp))
                PrimaryButton(tr("Utiliser l’empreinte"), { bioError = null; bio() }, icon = KIcons.Fingerprint, container = k.surface2, content = k.accentInk)
            }
            bioError?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, style = KType.small, color = k.dangerInk, textAlign = TextAlign.Center)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Ouvert
// ---------------------------------------------------------------------------------------------

@Composable
private fun OpenView(ui: VaultUi, vm: VaultViewModel, onBack: () -> Unit) {
    val k = K.c
    var settings by remember { mutableStateOf(false) }
    var renameFor by remember { mutableStateOf<VaultEntry?>(null) }
    var deleteFor by remember { mutableStateOf<VaultEntry?>(null) }
    var deleteFolderFor by remember { mutableStateOf<String?>(null) }
    val title = if (ui.folder.isEmpty()) tr("Coffre") else ui.folder.substringAfterLast('/')
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ToolHeader(
            title,
            tr("%1\$s · %2\$s · chiffré", trn(ui.fileCount, tr("%1\$s fichier", ui.fileCount), tr("%1\$s fichiers", ui.fileCount)), Fmt.size(ui.totalSize)),
            { if (!vm.up()) onBack() },
            action = {
                Row {
                    KIconButton(KIcons.Lock, tr("Verrouiller"), vm::lock, enabled = ui.op == null)
                    KIconButton(KIcons.Settings, tr("Réglages du coffre"), { settings = true })
                }
            },
        )
        ui.op?.let { op -> OpCard(op) }
        val empty = ui.listing.folders.isEmpty() && ui.listing.files.isEmpty()
        if (empty && ui.op == null) {
            Column(Modifier.fillMaxWidth().padding(top = 48.dp, start = 32.dp, end = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                SafeTile(64)
                Spacer(Modifier.height(16.dp))
                Text(tr("Le coffre est vide"), style = KType.bodyStrong, color = k.ink)
                Spacer(Modifier.height(6.dp))
                Text(
                    tr("Pour ajouter : sélectionne des fichiers dans l’explorateur, puis Plus › Mettre au coffre."),
                    style = KType.small, color = k.ink3, textAlign = TextAlign.Center,
                )
            }
        } else {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 32.dp)) {
                if (ui.folder.isEmpty()) item {
                    Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp)) {
                        Note(tr("Pour ajouter : sélectionne des fichiers dans l’explorateur, puis Plus › Mettre au coffre."), KIcons.Info)
                    }
                }
                items(ui.listing.folders, key = { "d:" + it.first }) { (name, count) ->
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        EntryRow(Kind.DIR, name, trn(count, tr("1 fichier"), tr("%1\$s fichiers", count)), onClick = { vm.openFolder(name) }, onMore = { menu = true })
                        DropdownMenu(menu, { menu = false }, containerColor = k.surface) {
                            MenuItem(KIcons.Folder, tr("Ouvrir")) { menu = false; vm.openFolder(name) }
                            MenuItem(KIcons.Trash, tr("Supprimer"), k.dangerInk) { menu = false; deleteFolderFor = name }
                        }
                    }
                }
                items(ui.listing.files, key = { it.id }) { e ->
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        EntryRow(
                            Kinds.of(e.name, false), e.name, tr("%1\$s · ajouté %2\$s", Fmt.size(e.size), Fmt.date(e.added)),
                            onClick = { if (ui.op == null) vm.open(e) }, onMore = { menu = true },
                        )
                        DropdownMenu(menu, { menu = false }, containerColor = k.surface) {
                            MenuItem(KIcons.External, tr("Ouvrir")) { menu = false; vm.open(e) }
                            MenuItem(KIcons.Share, tr("Partager")) { menu = false; vm.share(e) }
                            MenuItem(KIcons.Unlock, tr("Sortir du coffre")) { menu = false; vm.takeOut(e) }
                            MenuItem(KIcons.Edit, tr("Renommer")) { menu = false; renameFor = e }
                            MenuItem(KIcons.Trash, tr("Supprimer"), k.dangerInk) { menu = false; deleteFor = e }
                        }
                    }
                }
            }
        }
    }

    if (settings) VaultSettingsSheet(ui, vm, onDismiss = { settings = false })
    renameFor?.let { e ->
        NameDialog(tr("Renommer"), e.name, tr("Renommer"), selectBaseName = true, onDismiss = { renameFor = null }, onConfirm = { vm.rename(e, it); renameFor = null })
    }
    deleteFor?.let { e ->
        ConfirmDialog(
            tr("Supprimer « %1\$s » ?", e.name), tr("Il est effacé du coffre pour de bon : il ne passe pas par la corbeille."), tr("Supprimer"),
            onDismiss = { deleteFor = null }, onConfirm = { vm.delete(e); deleteFor = null },
        )
    }
    deleteFolderFor?.let { name ->
        ConfirmDialog(
            tr("Supprimer le dossier « %1\$s » ?", name), tr("Tous ses fichiers sont effacés du coffre pour de bon."), tr("Supprimer"),
            onDismiss = { deleteFolderFor = null }, onConfirm = { vm.deleteFolder(name); deleteFolderFor = null },
        )
    }
}

@Composable
private fun VaultSettingsSheet(ui: VaultUi, vm: VaultViewModel, onDismiss: () -> Unit) {
    val k = K.c
    val context = LocalContext.current
    var change by remember { mutableStateOf(false) }
    var bioOn by remember { mutableStateOf(ui.bioEnabled) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = k.surface, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(tr("Réglages du coffre"), style = KType.sheetTitle, color = k.ink, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            SettingRow(
                tr("Ouvrir avec l’empreinte"),
                ui.bioReason ?: tr("Le mot de passe reste possible à tout moment"),
                bioOn,
                { on ->
                    val activity = context as? FragmentActivity ?: return@SettingRow
                    if (on) {
                        val key = VaultSession.store.value?.masterKey() ?: return@SettingRow
                        VaultBiometric.enable(activity, key) { err ->
                            key.fill(0)
                            bioOn = err == null
                            if (err != null) Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                            vm.refresh()
                        }
                    } else {
                        VaultBiometric.disable(context)
                        bioOn = false
                        vm.refresh()
                    }
                },
                enabled = ui.bioAvailable,
            )
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).combinedClickable(onClick = { change = true }).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(KIcons.Key, null, tint = k.ink2, modifier = Modifier.size(22.dp))
                Text(tr("Changer le mot de passe"), style = KType.bodyStrong, color = k.ink, modifier = Modifier.weight(1f))
                Icon(KIcons.Chevron, null, tint = k.ink3, modifier = Modifier.size(20.dp))
            }
            Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Note(tr("Le coffre se verrouille une minute après que tu quittes Filezz. Les copies ouvertes pour l’affichage sont alors effacées."), KIcons.Info)
            }
        }
    }
    if (change) ChangePasswordDialog(vm, onDismiss = { change = false })
}

@Composable
private fun ChangePasswordDialog(vm: VaultViewModel, onDismiss: () -> Unit) {
    val k = K.c
    var old by remember { mutableStateOf("") }
    var p1 by remember { mutableStateOf("") }
    var p2 by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    val valid = old.isNotEmpty() && p1.length >= VaultStore.MIN_PASSWORD && p1 == p2 && !working
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = k.surface,
        shape = RoundedCornerShape(24.dp),
        title = { Text(tr("Changer le mot de passe"), style = KType.title, color = k.ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PasswordField(tr("Mot de passe actuel"), old, { old = it; wrong = false }, error = if (wrong) tr("Mot de passe incorrect") else null, imeAction = ImeAction.Next, autoFocus = true)
                PasswordField(tr("Nouveau mot de passe"), p1, { p1 = it }, hint = tr("%1\$s caractères au moins", VaultStore.MIN_PASSWORD), imeAction = ImeAction.Next)
                PasswordField(tr("Confirme le nouveau"), p2, { p2 = it }, error = if (p2.isNotEmpty() && p1 != p2) tr("Les deux mots de passe ne sont pas les mêmes") else null)
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                working = true
                vm.changePassword(old, p1) { ok -> working = false; if (ok) onDismiss() else wrong = true }
            }) { Text(tr("Changer"), style = KType.labelStrong, color = if (valid) k.accentInk else k.ink3) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler"), style = KType.label, color = k.ink2) } },
    )
}

// ---------------------------------------------------------------------------------------------
// Éléments
// ---------------------------------------------------------------------------------------------

@Composable
private fun OpCard(op: VaultOp) {
    val k = K.c
    KCard(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth(), padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator(color = k.accent, strokeWidth = 2.5.dp, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f)) {
                Text(tr("%1\$s de %2\$s", op.title, op.name), style = KType.bodyStrong, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(tr("%1\$s sur %2\$s", Fmt.size(op.done), Fmt.size(op.total)), style = KType.small, color = k.ink3)
            }
        }
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { if (op.total > 0) (op.done.toFloat() / op.total).coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
            color = k.accent, trackColor = k.surface2, drawStopIndicator = {},
        )
    }
}

@Composable
private fun EntryRow(kind: Kind, name: String, meta: String, onClick: () -> Unit, onMore: () -> Unit) {
    val k = K.c
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp)
            .combinedClickable(onClick = onClick, onLongClick = onMore, onClickLabel = tr("Ouvrir %1\$s", name))
            .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        KindTile(kind)
        Column(Modifier.weight(1f)) {
            Text(name, style = KType.body, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(meta, style = KType.meta, color = k.ink3, maxLines = 1)
        }
        KIconButton(KIcons.More, tr("Options pour %1\$s", name), onMore, tint = k.ink3)
    }
}

@Composable
private fun MenuItem(icon: ImageVector, label: String, color: Color = K.c.ink, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, style = KType.label, color = color) },
        leadingIcon = { Icon(icon, null, tint = color, modifier = Modifier.size(20.dp)) },
        onClick = onClick,
    )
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

@Composable
fun SafeTile(size: Int) {
    val k = K.c
    val (bg, fg) = k.cats.getValue(Kind.ARCHIVE)
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size / 3).dp)).background(bg), contentAlignment = Alignment.Center) {
        Icon(KIcons.Lock, null, tint = fg, modifier = Modifier.size((size / 2).dp))
    }
}

@Composable
private fun Point(icon: ImageVector, text: String) {
    val k = K.c
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, tint = k.accent, modifier = Modifier.size(20.dp))
        Text(text, style = KType.text, color = k.ink2, modifier = Modifier.weight(1f))
    }
}

@Composable
fun Note(text: String, icon: ImageVector, bg: Color = K.c.surface2, fg: Color = K.c.ink2) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(bg).padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(18.dp))
        Text(text, style = KType.small, color = fg, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun PasswordField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    error: String? = null,
    hint: String? = null,
    imeAction: ImeAction = ImeAction.Done,
    onDone: () -> Unit = {},
    autoFocus: Boolean = false,
) {
    val k = K.c
    var visible by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val kb = rememberKeyboardOnClick()
    LaunchedEffect(autoFocus) { if (autoFocus) runCatching { focus.requestFocus() } }
    val support = error ?: hint
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        label = { Text(label) },
        isError = error != null,
        supportingText = if (support != null) ({ Text(support) }) else null,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            KIconButton(if (visible) KIcons.EyeOff else KIcons.Eye, if (visible) tr("Masquer le mot de passe") else tr("Afficher le mot de passe"), { visible = !visible }, tint = k.ink3)
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        textStyle = KType.mono.copy(color = k.ink),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = k.accent, unfocusedBorderColor = k.border, cursorColor = k.accent),
        readOnly = kb.readOnly, interactionSource = kb.interactionSource,
        modifier = kb.modifier.fillMaxWidth().focusRequester(focus),
    )
}
