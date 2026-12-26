@file:OptIn(ExperimentalMaterial3Api::class)

package be.elbejjati.filezz.app.ui.explorer

import be.elbejjati.filezz.app.util.ltr
import be.elbejjati.filezz.app.util.tr
import be.elbejjati.filezz.app.util.trn

import androidx.compose.ui.semantics.selected as isSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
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
import be.elbejjati.filezz.app.data.ArchiveFormat
import be.elbejjati.filezz.app.data.Compression
import be.elbejjati.filezz.app.data.FileItem
import be.elbejjati.filezz.app.data.FileOps
import be.elbejjati.filezz.app.data.Kinds
import be.elbejjati.filezz.app.ui.components.FileThumb
import be.elbejjati.filezz.app.ui.components.rememberKeyboardOnClick
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.util.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun FileActionsSheet(
    item: FileItem,
    onDismiss: () -> Unit,
    onOpen: (() -> Unit)?,
    onOpenWith: (() -> Unit)?,
    onShare: (() -> Unit)?,
    onCopy: () -> Unit,
    copyLabel: String,
    onMove: (() -> Unit)?,
    onRename: (() -> Unit)?,
    onDetails: () -> Unit,
    onDelete: (() -> Unit)?,
    onOpenFolder: (() -> Unit)?,
    onExtractHere: (() -> Unit)?,
    onCompress: (() -> Unit)?,
    onPin: (() -> Unit)? = null,
    pinned: Boolean = false,
    onVault: (() -> Unit)? = null,
    onBackup: (() -> Unit)? = null,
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
                    val meta = if (item.isDir) tr("Dossier") + (if (item.childCount > 0) " · ${Fmt.count(item.childCount)}" else "")
                    else "${Kinds.label(item.kind, item.extension)} · ${Fmt.size(item.size)}" + (if (item.modified > 0) tr(" · modifié %1\$s", Fmt.date(item.modified)) else "")
                    Text(meta, style = KType.small, color = k.ink3)
                }
            }
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onOpen != null) QuickAction(KIcons.External, if (onExtractHere != null) tr("Parcourir") else tr("Ouvrir"), Modifier.weight(1f)) { act(onOpen) }
                if (onShare != null) QuickAction(KIcons.Share, tr("Partager"), Modifier.weight(1f)) { act(onShare) }
                QuickAction(if (copyLabel == "Extraire") KIcons.Extract else KIcons.Copy, copyLabel, Modifier.weight(1f)) { act(onCopy) }
                if (onMove != null) QuickAction(KIcons.Cut, tr("Déplacer"), Modifier.weight(1f)) { act(onMove) }
            }
            Spacer(Modifier.height(8.dp))
            if (onPin != null) SheetRow(KIcons.Pin, if (pinned) tr("Retirer des favoris") else tr("Épingler sur l’accueil"), k.ink) { act(onPin) }
            if (onBackup != null) SheetRow(KIcons.Backup, tr("Sauvegarder automatiquement"), k.ink) { act(onBackup) }
            if (onVault != null) SheetRow(KIcons.Lock, tr("Mettre au coffre"), k.ink) { act(onVault) }
            if (onExtractHere != null) SheetRow(KIcons.Extract, tr("Extraire ici"), k.ink) { act(onExtractHere) }
            if (onOpenFolder != null) SheetRow(KIcons.Folder, tr("Ouvrir le dossier"), k.ink) { act(onOpenFolder) }
            if (onRename != null) SheetRow(KIcons.Edit, tr("Renommer"), k.ink) { act(onRename) }
            if (onCompress != null) SheetRow(KIcons.Archive, tr("Compresser"), k.ink) { act(onCompress) }
            if (onOpenWith != null) SheetRow(KIcons.Phone, tr("Ouvrir avec…"), k.ink) { act(onOpenWith) }
            SheetRow(KIcons.Info, tr("Détails"), k.ink) { act(onDetails) }
            if (onDelete != null) SheetRow(KIcons.Trash, tr("Supprimer"), k.dangerInk) { act(onDelete) }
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
    val kb = rememberKeyboardOnClick()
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
                supportingText = if (value.text.contains('/')) ({ Text(tr("Le caractère / n’est pas autorisé")) }) else null,
                textStyle = KType.body.copy(color = k.ink),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = k.accent,
                    unfocusedBorderColor = k.border,
                    cursorColor = k.accent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (valid) onConfirm(value.text.trim()) }),
                readOnly = kb.readOnly, interactionSource = kb.interactionSource,
                modifier = kb.modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value.text.trim()) }, enabled = valid) {
                Text(confirm, style = KType.labelStrong, color = if (valid) k.accentInk else k.ink3)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("Annuler"), style = KType.label, color = k.ink2) }
        },
    )
}

/**
 * Confirmation de suppression. [canTrash] : les éléments peuvent aller à la corbeille (fichiers du téléphone) ;
 * l'interrupteur « Supprimer définitivement » permet de passer outre.
 */
@Composable
fun DeleteDialog(items: List<FileItem>, remote: Boolean = false, canTrash: Boolean = !remote, onDismiss: () -> Unit, onConfirm: (permanent: Boolean) -> Unit) {
    val k = K.c
    var permanent by remember { mutableStateOf(false) }
    val toTrash = canTrash && !permanent
    val what = if (items.size == 1) "« ${items[0].name} »" else tr("%1\$s éléments", items.size)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = k.surface,
        shape = RoundedCornerShape(24.dp),
        icon = {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(k.dangerSoft), contentAlignment = Alignment.Center) {
                Icon(KIcons.Trash, null, tint = k.dangerInk, modifier = Modifier.size(24.dp))
            }
        },
        title = { Text(if (toTrash) tr("Mettre %1\$s à la corbeille ?", what) else tr("Supprimer %1\$s ?", what), style = KType.title, color = k.ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    when {
                        toTrash -> tr("Tu peux les restaurer pendant 30 jours depuis Accueil › Corbeille.")
                        remote -> tr("Les fichiers seront supprimés du serveur, sans corbeille.")
                        else -> tr("La suppression est définitive.")
                    } + if (!toTrash && items.any { it.isDir }) tr(" Le contenu des dossiers sera supprimé aussi.") else "",
                    style = KType.text, color = k.ink2,
                )
                if (canTrash) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(k.surface2)
                            .toggleable(permanent, role = Role.Switch) { permanent = it }.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(tr("Supprimer définitivement"), style = KType.labelStrong, color = k.ink)
                            Text(tr("Sans passer par la corbeille"), style = KType.meta, color = k.ink3)
                        }
                        be.elbejjati.filezz.app.ui.components.KSwitch(permanent, null)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(!toTrash) }) {
                Text(if (toTrash) tr("Mettre à la corbeille") else tr("Supprimer"), style = KType.labelStrong, color = k.dangerInk)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("Annuler"), style = KType.label, color = k.ink2) }
        },
    )
}

@Composable
fun DetailsDialog(item: FileItem, onDismiss: () -> Unit) {
    val k = K.c
    val size by produceState(if (item.isDir) -1L else item.size, item.path) {
        if (item.isDir && item.origin == be.elbejjati.filezz.app.data.Origin.LOCAL) value = withContext(Dispatchers.IO) { FileOps.totalSize(listOf(item.file)) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = k.surface,
        shape = RoundedCornerShape(24.dp),
        title = { Text(item.name, style = KType.title, color = k.ink, maxLines = 3, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Detail(tr("Type"), Kinds.label(item.kind, item.extension))
                Detail(tr("Taille"), if (size < 0 && item.origin != be.elbejjati.filezz.app.data.Origin.LOCAL) "—" else if (size < 0) tr("Calcul…") else tr("%1\$s (%2\$s octets)", Fmt.size(size), "%,d".format(size).replace(',', ' ')))
                if (item.isDir) Detail(tr("Contenu"), Fmt.count(item.childCount))
                if (item.modified > 0) Detail(tr("Modifié"), Fmt.dateTime(item.modified))
                Detail(tr("Emplacement"), when (item.origin) {
                    be.elbejjati.filezz.app.data.Origin.LOCAL -> ltr(item.file.parent ?: "/")
                    be.elbejjati.filezz.app.data.Origin.ARCHIVE -> tr("Dans l’archive : /") + item.ref.substringBeforeLast('/', "")
                    be.elbejjati.filezz.app.data.Origin.REMOTE -> tr("Sur le serveur : /") + item.ref.substringBeforeLast('/', "")
                })
                if (!item.isDir) Detail(tr("Type MIME"), Kinds.mime(item.file))
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(tr("Fermer"), style = KType.labelStrong, color = k.accentInk) }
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

/** Fenêtre « Compresser » : nom, format, niveau, mot de passe. */
@Composable
fun CompressSheet(
    items: List<FileItem>,
    destName: String,
    onDismiss: () -> Unit,
    onConfirm: (String, ArchiveFormat, Compression, String?) -> Unit,
) {
    val k = K.c
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val defaultName = if (items.size == 1) items[0].name.substringBeforeLast('.', items[0].name) else destName.ifBlank { "archive" }
    var name by remember { mutableStateOf(defaultName) }
    var format by remember { mutableStateOf(ArchiveFormat.ZIP) }
    var level by remember { mutableStateOf(Compression.NORMAL) }
    var protect by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    val total = items.sumOf { it.size }
    val nameKb = rememberKeyboardOnClick()
    val passwordKb = rememberKeyboardOnClick()
    val passwordOk = !protect || !format.canEncrypt || password.length >= 4
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = k.surface, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Column(
            Modifier.navigationBarsPadding().imePadding().padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column {
                Text(trn(items.size, tr("Compresser « %1\$s »", items[0].name), tr("Compresser %1\$s éléments", items.size)), style = KType.sheetTitle.copy(fontSize = KType.title.fontSize * 0.9f), color = k.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(tr("%1\$s · enregistré dans %2\$s", Fmt.size(total), destName), style = KType.small, color = k.ink3)
            }
            OutlinedTextField(
                value = name, onValueChange = { name = it.replace("/", "") }, singleLine = true,
                label = { Text(tr("Nom de l’archive")) },
                suffix = { Text(".${format.extension}", style = KType.mono, color = k.ink3) },
                textStyle = KType.mono.copy(color = k.ink), shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = k.accent, unfocusedBorderColor = k.border, cursorColor = k.accent),
                readOnly = nameKb.readOnly, interactionSource = nameKb.interactionSource,
                modifier = nameKb.modifier.fillMaxWidth(),
            )
            Choice(tr("Format"), ArchiveFormat.entries.filter { it.canCreate }, format, { it.label }) { format = it }
            Choice(tr("Compression"), Compression.entries, level, { it.label }) { level = it }
            Row(
                Modifier.toggleable(protect && format.canEncrypt, enabled = format.canEncrypt, role = Role.Switch) { protect = it },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Protéger par mot de passe"), style = KType.bodyStrong, color = if (format.canEncrypt) k.ink else k.ink3)
                    Text(if (format.canEncrypt) tr("Chiffrement AES-256") else tr("Pas de mot de passe en %1\$s", format.label), style = KType.small, color = k.ink3)
                }
                be.elbejjati.filezz.app.ui.components.KSwitch(protect && format.canEncrypt, null, enabled = format.canEncrypt)
            }
            if (protect && format.canEncrypt) {
                OutlinedTextField(
                    value = password, onValueChange = { password = it }, singleLine = true,
                    label = { Text(tr("Mot de passe de l’archive")) },
                    isError = password.isNotEmpty() && password.length < 4,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                    textStyle = KType.mono.copy(color = k.ink), shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = k.accent, unfocusedBorderColor = k.border, cursorColor = k.accent),
                    readOnly = passwordKb.readOnly, interactionSource = passwordKb.interactionSource,
                    modifier = passwordKb.modifier.fillMaxWidth(),
                )
            }
            be.elbejjati.filezz.app.ui.components.PrimaryButton(
                text = tr("Compresser"),
                icon = KIcons.Archive,
                enabled = name.isNotBlank() && passwordOk,
                onClick = { onConfirm(name.trim(), format, level, if (protect && format.canEncrypt) password else null) },
            )
        }
    }
}

@Composable
private fun <T> Choice(label: String, options: List<T>, selected: T, text: (T) -> String, onSelect: (T) -> Unit) {
    val k = K.c
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = KType.small.copy(fontWeight = KType.label.fontWeight), color = k.ink2)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(k.surface2).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            options.forEach { o ->
                val on = o == selected
                Box(
                    Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (on) k.surface else Color.Transparent)
                        .semantics { isSelected = on }
                        .clickable(role = Role.RadioButton) { onSelect(o) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text(o), style = if (on) KType.labelStrong else KType.label, color = if (on) k.ink else k.ink2)
                }
            }
        }
    }
}

@Composable
fun PasswordDialog(archiveName: String, wrong: Boolean, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    val k = K.c
    val kb = rememberKeyboardOnClick()
    var value by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = k.surface,
        shape = RoundedCornerShape(24.dp),
        icon = {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(k.accentSoft), contentAlignment = Alignment.Center) {
                Icon(KIcons.Lock, null, tint = k.accentInk, modifier = Modifier.size(24.dp))
            }
        },
        title = { Text(tr("Archive protégée"), style = KType.title, color = k.ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("« %1\$s » demande un mot de passe.", archiveName), style = KType.text, color = k.ink2)
                OutlinedTextField(
                    value = value, onValueChange = { value = it }, singleLine = true,
                    label = { Text(tr("Mot de passe")) },
                    isError = wrong,
                    supportingText = if (wrong) ({ Text(tr("Mot de passe incorrect, réessaie.")) }) else null,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (value.isNotEmpty()) onConfirm(value) }),
                    textStyle = KType.mono.copy(color = k.ink), shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = k.accent, unfocusedBorderColor = k.border, cursorColor = k.accent),
                    readOnly = kb.readOnly, interactionSource = kb.interactionSource,
                    modifier = kb.modifier.fillMaxWidth().focusRequester(focus),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value) }, enabled = value.isNotEmpty()) {
                Text(tr("Déverrouiller"), style = KType.labelStrong, color = if (value.isNotEmpty()) k.accentInk else k.ink3)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler"), style = KType.label, color = k.ink2) } },
    )
}

/** « Mettre au coffre » : les éléments sont chiffrés dans le coffre, puis supprimés d'ici (sans corbeille). */
@Composable
fun VaultMoveDialog(items: List<FileItem>, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val k = K.c
    val what = if (items.size == 1) "« ${items[0].name} »" else tr("%1\$s éléments", items.size)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = k.surface,
        shape = RoundedCornerShape(24.dp),
        icon = {
            val (bg, fg) = k.cats.getValue(be.elbejjati.filezz.app.data.Kind.ARCHIVE)
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(bg), contentAlignment = Alignment.Center) {
                Icon(KIcons.Lock, null, tint = fg, modifier = Modifier.size(24.dp))
            }
        },
        title = { Text(tr("Mettre %1\$s au coffre ?", what), style = KType.title, color = k.ink) },
        text = {
            Text(
                if (items.size == 1) tr("Il est chiffré dans le coffre, puis supprimé d’ici. Il ne passe pas par la corbeille.")
                else tr("Ils sont chiffrés dans le coffre, puis supprimés d’ici. Ils ne passent pas par la corbeille."),
                style = KType.text, color = k.ink2,
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(tr("Mettre au coffre"), style = KType.labelStrong, color = k.accentInk) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler"), style = KType.label, color = k.ink2) } },
    )
}
