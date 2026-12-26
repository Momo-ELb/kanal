package be.elbejjati.filezz.app.ui.viewer

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import be.elbejjati.filezz.app.util.tr

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import be.elbejjati.filezz.app.data.BinaryFileException
import be.elbejjati.filezz.app.data.TextDoc
import be.elbejjati.filezz.app.data.TextDocs
import be.elbejjati.filezz.app.data.TooLargeForEditorException
import be.elbejjati.filezz.app.ui.components.KIconButton
import be.elbejjati.filezz.app.ui.components.rememberKeyboardOnClick
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.util.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private sealed interface Load {
    data object Loading : Load
    data class Ready(val doc: TextDoc) : Load
    data class Failed(val error: Throwable) : Load
}

/** Lecture et modification d'un fichier texte, enregistré dans son encodage d'origine. */
@Composable
fun TextEditorScreen(file: File, onBack: () -> Unit) {
    val k = K.c
    val load by produceState<Load>(Load.Loading, file) {
        value = withContext(Dispatchers.IO) { runCatching { Load.Ready(TextDocs.read(file)) }.getOrElse { Load.Failed(it) } }
    }
    when (val l = load) {
        Load.Loading -> {
            BackHandler(onBack = onBack)
            Column(Modifier.fillMaxSize().background(k.surface).statusBarsPadding()) {
                ViewerHeader(file.name, tr("Ouverture…"), onBack)
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = k.accent, strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
                }
            }
        }
        is Load.Failed -> {
            BackHandler(onBack = onBack)
            Column(Modifier.fillMaxSize().background(k.surface).statusBarsPadding()) {
                ViewerHeader(file.name, null, onBack)
                when (val e = l.error) {
                    is TooLargeForEditorException -> CannotShow(KIcons.Doc, tr("Fichier trop grand pour l’éditeur"), tr("%1\$s : au-delà de %2\$s, ouvre-le dans une autre app.", Fmt.size(e.size), Fmt.size(TextDocs.MAX_BYTES)), file)
                    is BinaryFileException -> CannotShow(KIcons.Doc, tr("Ce fichier n’est pas du texte"), tr("Il contient des données binaires."), file)
                    else -> CannotShow(KIcons.Doc, tr("Lecture impossible"), e.message ?: e.javaClass.simpleName, file)
                }
            }
        }
        is Load.Ready -> Editor(file, l.doc, onBack)
    }
}

@Composable
private fun Editor(file: File, doc: TextDoc, onBack: () -> Unit) {
    val k = K.c
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var value by rememberSaveable(file.path, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(doc.text)) }
    var saved by rememberSaveable(file.path) { mutableStateOf(doc.text) }
    var wrap by rememberSaveable { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var askSave by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val undo = remember(file.path) { ArrayDeque<TextFieldValue>() }
    val redo = remember(file.path) { ArrayDeque<TextFieldValue>() }
    var lastPush by remember { mutableLongStateOf(0L) }
    var historyTick by remember { mutableIntStateOf(0) } // force la mise à jour des boutons annuler / rétablir
    val dirty = value.text != saved

    fun change(next: TextFieldValue) {
        if (next.text != value.text) {
            val now = System.currentTimeMillis()
            if (undo.isEmpty() || now - lastPush > 800) {
                undo.addLast(value)
                if (undo.size > 200) undo.removeFirst()
                lastPush = now
            }
            redo.clear()
            historyTick++
        }
        value = next
    }

    fun save(then: () -> Unit = {}) {
        if (saving) return
        saving = true
        val text = value.text
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { TextDocs.write(file, doc, text) } }
            saving = false
            r.onSuccess {
                saved = text
                be.elbejjati.filezz.app.util.Intents.toast(context, tr("Enregistré"))
                then()
            }.onFailure {
                be.elbejjati.filezz.app.util.Intents.toast(context, tr("Enregistrement impossible : %1\$s", it.message), long = true)
            }
        }
    }

    fun findNext() {
        if (query.isEmpty()) return
        val from = value.selection.max
        val idx = value.text.indexOf(query, from, ignoreCase = true).takeIf { it >= 0 } ?: value.text.indexOf(query, 0, ignoreCase = true)
        if (idx < 0) Toast.makeText(context, tr("« %1\$s » introuvable", query), Toast.LENGTH_SHORT).show()
        else value = value.copy(selection = TextRange(idx, idx + query.length))
    }

    BackHandler {
        when {
            searching -> searching = false
            dirty -> askSave = true
            else -> onBack()
        }
    }

    val caret = value.selection.start.coerceIn(0, value.text.length)
    val line = value.text.take(caret).count { it == '\n' } + 1
    val col = caret - (value.text.lastIndexOf('\n', caret - 1) + 1) + 1

    Column(Modifier.fillMaxSize().background(k.surface).statusBarsPadding().imePadding()) {
        ViewerHeader(
            file.name,
            (if (dirty) tr("Modifié · ") else "") + tr("%1\$s caractères", value.text.length),
            onBack = { if (dirty) askSave = true else onBack() },
        ) {
            Row(
                Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(if (dirty) k.accent else k.surface2)
                    .clickable(enabled = dirty && !saving, role = Role.Button) { save() }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(KIcons.Check, null, tint = if (dirty) k.onAccent else k.ink3, modifier = Modifier.size(18.dp))
                Text(if (saving) tr("Enregistrement…") else tr("Enregistrer"), style = KType.labelStrong, color = if (dirty) k.onAccent else k.ink3)
            }
        }
        if (searching) {
            val focus = remember { FocusRequester() }
            val kb = rememberKeyboardOnClick()
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().height(44.dp).clip(RoundedCornerShape(14.dp)).background(k.surface2).padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text(tr("Rechercher dans le texte"), style = KType.label, color = k.ink3)
                    BasicTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        textStyle = KType.label.copy(color = k.ink), cursorBrush = SolidColor(k.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { findNext() }),
                        readOnly = kb.readOnly, interactionSource = kb.interactionSource,
                        modifier = kb.modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = tr("Texte à rechercher") },
                    )
                }
                KIconButton(KIcons.Chevron, tr("Occurrence suivante"), { findNext() }, tint = k.ink2, iconSize = 20.dp)
                KIconButton(KIcons.Close, tr("Fermer la recherche"), { searching = false }, tint = k.ink2, iconSize = 20.dp)
            }
        }
        val h = rememberScrollState()
        val kb = rememberKeyboardOnClick()
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp).then(if (wrap) Modifier else Modifier.horizontalScroll(h)),
        ) {
            BasicTextField(
                value = value,
                onValueChange = ::change,
                textStyle = KType.mono.copy(color = k.ink, fontSize = KType.mono.fontSize * 0.93f, lineHeight = KType.mono.lineHeight * 1.1f),
                cursorBrush = SolidColor(k.accent),
                readOnly = kb.readOnly, interactionSource = kb.interactionSource,
                // Sans retour à la ligne, le champ est dans un défilement horizontal (largeur non bornée).
                modifier = (if (wrap) kb.modifier.fillMaxSize() else kb.modifier.widthIn(min = 360.dp).fillMaxSize())
                    .padding(top = 8.dp, bottom = 8.dp)
                    .semantics { contentDescription = tr("Contenu de %1\$s", file.name) },
            )
        }
        val tick = historyTick // relu ici pour que les boutons suivent l'historique
        Row(
            Modifier.fillMaxWidth().background(k.surface).navigationBarsPadding().height(56.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KIconButton(KIcons.Undo, tr("Annuler la modification"), {
                undo.removeLastOrNull()?.let { prev -> redo.addLast(value); value = prev; historyTick++ }
            }, enabled = tick >= 0 && undo.isNotEmpty())
            KIconButton(KIcons.Redo, tr("Rétablir"), {
                redo.removeLastOrNull()?.let { next -> undo.addLast(value); value = next; historyTick++ }
            }, enabled = tick >= 0 && redo.isNotEmpty())
            KIconButton(KIcons.Search, tr("Rechercher dans le texte"), { searching = !searching }, tint = if (searching) k.accentInk else k.ink2)
            KIconButton(KIcons.Wrap, if (wrap) tr("Ne plus revenir à la ligne") else tr("Revenir à la ligne"), { wrap = !wrap }, tint = if (wrap) k.accentInk else k.ink2)
            Spacer(Modifier.weight(1f))
            Text("${doc.encodingLabel} · L$line, C$col", style = KType.meta.copy(fontFamily = KType.mono.fontFamily), color = k.ink3, modifier = Modifier.padding(end = 8.dp))
        }
    }

    if (askSave) {
        AlertDialog(
            onDismissRequest = { askSave = false },
            containerColor = k.surface,
            shape = RoundedCornerShape(24.dp),
            title = { Text(tr("Enregistrer les modifications ?"), style = KType.title, color = k.ink) },
            text = { Text(tr("« %1\$s » a été modifié.", file.name), style = KType.text, color = k.ink2) },
            confirmButton = {
                TextButton(onClick = { askSave = false; save(then = onBack) }) { Text(tr("Enregistrer"), style = KType.labelStrong, color = k.accentInk) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { askSave = false; onBack() }) { Text(tr("Ne pas enregistrer"), style = KType.label, color = k.dangerInk) }
                    TextButton(onClick = { askSave = false }) { Text(tr("Annuler"), style = KType.label, color = k.ink2) }
                }
            },
        )
    }
}
