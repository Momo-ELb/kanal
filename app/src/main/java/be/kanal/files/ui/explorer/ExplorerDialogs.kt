@file:OptIn(ExperimentalMaterial3Api::class)

package be.kanal.files.ui.explorer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import be.kanal.files.data.FileItem
import be.kanal.files.data.FileOps
import be.kanal.files.data.Kinds
import be.kanal.files.ui.components.FileThumb
import be.kanal.files.ui.theme.K
import be.kanal.files.ui.theme.KIcons
import be.kanal.files.ui.theme.KType
import be.kanal.files.util.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun FileActionsSheet(
    item: FileItem,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onOpenWith: () -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onRename: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit,
    onOpenFolder: (() -> Unit)?,
) {
    val k = K.c
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    fun act(action: () -> Unit) {
        scope.launch { state.hide() }.invokeOnCompletion {
            onDismiss()
            action()
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = k.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Row(
                Modifier.padding(horizontal = 20.dp).padding(bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                FileThumb(item, size = 48.dp, radius = 14.dp, iconSize = 24.dp)
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = KType.sheetTitle, color = k.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val meta = if (item.isDir) "Dossier · ${Fmt.count(item.childCount)}"
                    else "${Kinds.label(item.kind, item.extension)} · ${Fmt.size(item.size)} · modifié ${Fmt.date(item.modified)}"
                    Text(meta, style = KType.small, color = k.ink3)
                }
            }
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!item.isDir) QuickAction(KIcons.External, "Ouvrir", Modifier.weight(1f)) { act(onOpen) }
                if (!item.isDir) QuickAction(KIcons.Share, "Partager", Modifier.weight(1f)) { act(onShare) }
                QuickAction(KIcons.Copy, "Copier", Modifier.weight(1f)) { act(onCopy) }
                QuickAction(KIcons.Cut, "Déplacer", Modifier.weight(1f)) { act(onMove) }
            }
            Spacer(Modifier.height(8.dp))
            if (onOpenFolder != null) SheetRow(KIcons.Folder, "Ouvrir le dossier", k.ink) { act(onOpenFolder) }
            SheetRow(KIcons.Edit, "Renommer", k.ink) { act(onRename) }
            if (!item.isDir) SheetRow(KIcons.Phone, "Ouvrir avec…", k.ink) { act(onOpenWith) }
            SheetRow(KIcons.Info, "Détails", k.ink) { act(onDetails) }
            SheetRow(KIcons.Trash, "Supprimer", k.dangerInk) { act(onDelete) }
        }
    }
}

@Composable
private fun QuickAction(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val k = K.c
    Column(
        modifier
            .height(76.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(k.surface2)
            .clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = k.ink, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(8.dp))
        Text(label, style = KType.small.copy(fontWeight = KType.label.fontWeight), color = k.ink)
    }
}

@Composable
private fun SheetRow(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, style = KType.body, color = color)
    }
}

/** Saisie d'un nom (renommer, nouveau dossier). */
@Composable
fun NameDialog(
    title: String,
    initial: String,
    confirm: String,
    selectBaseName: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val k = K.c
    val end = if (selectBaseName && initial.lastIndexOf('.') > 0) initial.lastIndexOf('.') else initial.length
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, end))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val valid = value.text.isNotBlank() && !value.text.contains('/')
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = k.surface,
        shape = RoundedCornerShape(24.dp),
        title = { Text(title, style = KType.title, color = k.ink) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                isError = value.text.contains('/'),
                supportingText = if (value.text.contains('/')) ({ Text("Le caractère / n’est pas autorisé") }) else null,
                textStyle = KType.body.copy(color = k.ink),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = k.accent,
                    unfocusedBorderColor = k.border,
                    cursorColor = k.accent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (valid) onConfirm(value.text.trim()) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value.text.trim()) }, enabled = valid) {
                Text(confirm, style = KType.labelStrong, color = if (valid) k.accentInk else k.ink3)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annuler", style = KType.label, color = k.ink2) }
        },
    )
}

@Composable
fun DeleteDialog(items: List<FileItem>, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val k = K.c
    val what = if (items.size == 1) "« ${items[0].name} »" else "${items.size} éléments"
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = k.surface,
        shape = RoundedCornerShape(24.dp),
        icon = {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(k.dangerSoft), contentAlignment = Alignment.Center) {
                Icon(KIcons.Trash, null, tint = k.dangerInk, modifier = Modifier.size(24.dp))
            }
        },
        title = { Text("Supprimer $what ?", style = KType.title, color = k.ink) },
        text = {
            Text(
                "La suppression est définitive : Android n’a pas de corbeille pour ces fichiers." +
                    if (items.any { it.isDir }) " Le contenu des dossiers sera supprimé aussi." else "",
                style = KType.text, color = k.ink2,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Supprimer", style = KType.labelStrong, color = k.dangerInk) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annuler", style = KType.label, color = k.ink2) }
        },
    )
}

@Composable
fun DetailsDialog(item: FileItem, onDismiss: () -> Unit) {
    val k = K.c
    val size by produceState(if (item.isDir) -1L else item.size, item.path) {
        if (item.isDir) value = withContext(Dispatchers.IO) { FileOps.totalSize(listOf(item.file)) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = k.surface,
        shape = RoundedCornerShape(24.dp),
        title = { Text(item.name, style = KType.title, color = k.ink, maxLines = 3, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Detail("Type", Kinds.label(item.kind, item.extension))
                Detail("Taille", if (size < 0) "Calcul…" else "${Fmt.size(size)} (${"%,d".format(size).replace(',', ' ')} octets)")
                if (item.isDir) Detail("Contenu", Fmt.count(item.childCount))
                Detail("Modifié", Fmt.dateTime(item.modified))
                Detail("Emplacement", item.file.parent ?: "/")
                if (!item.isDir) Detail("Type MIME", Kinds.mime(item.file))
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Fermer", style = KType.labelStrong, color = k.accentInk) }
        },
    )
}

@Composable
private fun Detail(label: String, value: String) {
    val k = K.c
    Column {
        Text(label, style = KType.meta, color = k.ink3)
        Text(value, style = KType.label, color = k.ink)
    }
}
