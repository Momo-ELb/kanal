package be.elbejjati.filezz.app.ui.trash

import be.elbejjati.filezz.app.util.tr
import be.elbejjati.filezz.app.util.trn

import android.app.Application
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import be.elbejjati.filezz.app.data.Storage
import be.elbejjati.filezz.app.data.TrashEntry
import be.elbejjati.filezz.app.data.TrashStore
import be.elbejjati.filezz.app.ui.components.KindTile
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.ui.tools.ToolHeader
import be.elbejjati.filezz.app.util.DeviceTrash
import be.elbejjati.filezz.app.util.Fmt
import be.elbejjati.filezz.app.util.MediaScan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class TrashUi(val loading: Boolean = true, val entries: List<TrashEntry> = emptyList(), val message: String? = null) {
    val totalSize: Long get() = entries.sumOf { it.size }
}

class TrashViewModel(app: Application) : AndroidViewModel(app) {
    private val store get() = DeviceTrash.get(getApplication())
    private val _ui = MutableStateFlow(TrashUi())
    val ui: StateFlow<TrashUi> = _ui.asStateFlow()

    fun load() {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { store.purgeExpired(); store.list() }
            _ui.update { it.copy(loading = false, entries = list) }
        }
    }

    private fun run(block: (TrashStore) -> String) {
        viewModelScope.launch {
            val msg = withContext(Dispatchers.IO) { runCatching { block(store) }.getOrElse { tr("Échec : %1\$s", it.message) } }
            val list = withContext(Dispatchers.IO) { store.list() }
            _ui.update { it.copy(entries = list, message = msg) }
        }
    }

    fun restore(entries: List<TrashEntry>) = run { s ->
        val back = s.restore(entries)
        MediaScan.scan(getApplication(), MediaScan.filesUnder(back))
        when {
            back.isEmpty() -> tr("Impossible de restaurer")
            back.size == 1 -> tr("« %1\$s » restauré dans %2\$s", back[0].name, back[0].parentFile?.let { where(it.absolutePath) } ?: tr("son dossier"))
            else -> tr("%1\$s éléments restaurés", back.size)
        }
    }

    fun deleteForever(entries: List<TrashEntry>) = run { s ->
        val n = s.deleteForever(entries)
        trn(n, tr("Supprimé définitivement"), tr("%1\$s éléments supprimés définitivement", n))
    }

    fun empty() = run { s -> val n = s.empty(); if (n > 0) tr("Corbeille vidée · %1\$s", trn(n, tr("1 élément"), tr("%1\$s éléments", n))) else tr("La corbeille était déjà vide") }

    fun consumeMessage() = _ui.update { it.copy(message = null) }

    companion object {
        /** Chemin lisible du dossier d'origine : « Documents/Devis », « Stockage interne ». */
        fun where(parent: String): String {
            val root = Storage.internalRoot.absolutePath
            return if (parent.startsWith(root)) parent.removePrefix(root).trim('/').ifEmpty { tr("Stockage interne") } else parent
        }
    }
}

/** Corbeille Filezz : éléments supprimés depuis l'app, restaurables pendant 30 jours. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrashScreen(onBack: () -> Unit, vm: TrashViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val k = K.c
    val context = LocalContext.current
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<TrashEntry?>(null) }
    BackHandler(onBack = onBack)
    LaunchedEffect(Unit) { vm.load() }
    LaunchedEffect(ui.message) { ui.message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show(); vm.consumeMessage() } }
    val now = System.currentTimeMillis()

    Box(Modifier.fillMaxSize().background(k.surface)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            ToolHeader(
                tr("Corbeille"),
                when {
                    ui.loading -> tr("Chargement…")
                    ui.entries.isEmpty() -> tr("Vide")
                    else -> "${trn(ui.entries.size, tr("1 élément"), tr("%1\$s éléments", ui.entries.size))} · ${Fmt.size(ui.totalSize)}"
                },
                onBack,
            )
            Row(
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(k.surface2).padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(KIcons.Info, null, tint = k.ink2, modifier = Modifier.size(20.dp))
                Text(
                    tr("Ce que tu supprimes dans Filezz arrive ici. Chaque élément est effacé pour de bon 30 jours après, ou quand tu vides la corbeille."),
                    style = KType.small, color = k.ink2,
                )
            }
            when {
                ui.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = k.accent, strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
                }
                ui.entries.isEmpty() -> Column(Modifier.fillMaxWidth().padding(top = 64.dp, start = 32.dp, end = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(64.dp).clip(RoundedCornerShape(22.dp)).background(k.surface2), contentAlignment = Alignment.Center) {
                        Icon(KIcons.Trash, null, tint = k.ink3, modifier = Modifier.size(30.dp))
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(tr("La corbeille est vide"), style = KType.bodyStrong, color = k.ink)
                }
                else -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 110.dp)) {
                    items(ui.entries, key = { it.id }) { e ->
                        var menu by remember { mutableStateOf(false) }
                        val daysLeft = ((e.expiresAt() - now) / (24L * 3600 * 1000)).coerceAtLeast(0)
                        Box {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 72.dp)
                                    .combinedClickable(onClick = { menu = true }, onLongClick = { menu = true }, onClickLabel = tr("Options pour %1\$s", e.name))
                                    .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                KindTile(e.kind)
                                Column(Modifier.weight(1f)) {
                                    Text(e.name, style = KType.body, color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${TrashViewModel.where(e.originalParent)} · ${deletedAgo(e.deletedAt)}", style = KType.meta, color = k.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        if (daysLeft <= 0) tr("Supprimé aujourd’hui") else tr("Supprimé dans %1\$s jour%2\$s", daysLeft, if (daysLeft > 1) "s" else ""),
                                        style = KType.meta, color = if (daysLeft <= 3) k.dangerInk else k.ink3,
                                    )
                                }
                                Pill(KIcons.Restore, tr("Restaurer"), tr("Restaurer %1\$s", e.name)) { vm.restore(listOf(e)) }
                            }
                            DropdownMenu(menu, { menu = false }, containerColor = k.surface) {
                                DropdownMenuItem(text = { Text(tr("Restaurer"), style = KType.label) }, onClick = { menu = false; vm.restore(listOf(e)) })
                                DropdownMenuItem(text = { Text(tr("Supprimer définitivement"), style = KType.label, color = k.dangerInk) }, onClick = { menu = false; confirmDelete = e })
                            }
                        }
                    }
                }
            }
        }
        if (ui.entries.isNotEmpty()) {
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(k.surface).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BarButton(KIcons.Restore, tr("Tout restaurer"), k.surface, k.ink, border = true, Modifier.weight(1f)) { vm.restore(ui.entries) }
                BarButton(KIcons.Trash, tr("Vider"), k.dangerSoft, k.dangerInk, border = false, Modifier.weight(1f)) { confirmEmpty = true }
            }
        }
    }

    if (confirmEmpty) {
        Confirm(
            tr("Vider la corbeille ?"),
            tr("%1\$s (%2\$s) seront effacés pour de bon.", trn(ui.entries.size, tr("1 élément"), tr("%1\$s éléments", ui.entries.size)), Fmt.size(ui.totalSize)),
            tr("Vider"), onDismiss = { confirmEmpty = false }, onConfirm = { confirmEmpty = false; vm.empty() },
        )
    }
    confirmDelete?.let { e ->
        Confirm(
            tr("Supprimer « %1\$s » ?", e.name), tr("Il sera effacé pour de bon, sans retour possible."), tr("Supprimer"),
            onDismiss = { confirmDelete = null }, onConfirm = { confirmDelete = null; vm.deleteForever(listOf(e)) },
        )
    }
}

private fun deletedAgo(ms: Long): String {
    val days = (System.currentTimeMillis() - ms) / (24L * 3600 * 1000)
    return when {
        days < 1 -> tr("supprimé ") + Fmt.ago(ms)
        days == 1L -> tr("supprimé hier")
        else -> tr("supprimé il y a %1\$s jours", days)
    }
}

@Composable
private fun Pill(icon: ImageVector, text: String, label: String, onClick: () -> Unit) {
    val k = K.c
    Row(
        Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(k.accentSoft)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, label, tint = k.accentInk, modifier = Modifier.size(16.dp))
        Text(text, style = KType.smallStrong, color = k.accentInk)
    }
}

@Composable
private fun BarButton(icon: ImageVector, text: String, bg: Color, fg: Color, border: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val k = K.c
    Row(
        modifier.height(56.dp).clip(RoundedCornerShape(18.dp)).background(bg)
            .then(if (border) Modifier.border(1.dp, k.border, RoundedCornerShape(18.dp)) else Modifier)
            .clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(18.dp))
        Spacer(Modifier.size(8.dp))
        Text(text, style = KType.bodyStrong, color = fg, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Confirm(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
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
