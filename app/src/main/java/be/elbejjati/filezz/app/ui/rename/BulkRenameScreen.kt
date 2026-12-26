package be.elbejjati.filezz.app.ui.rename

import be.elbejjati.filezz.app.util.tr
import be.elbejjati.filezz.app.util.trn

import androidx.activity.compose.BackHandler
import androidx.compose.ui.semantics.selected as isSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import be.elbejjati.filezz.app.data.BulkRename
import be.elbejjati.filezz.app.data.RenameMode
import be.elbejjati.filezz.app.data.RenamePlan
import be.elbejjati.filezz.app.data.RenameRule
import be.elbejjati.filezz.app.ui.components.KCard
import be.elbejjati.filezz.app.ui.components.KDivider
import be.elbejjati.filezz.app.ui.components.KSwitch
import be.elbejjati.filezz.app.ui.components.PrimaryButton
import be.elbejjati.filezz.app.ui.components.rememberKeyboardOnClick
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.ui.tools.ToolHeader
import be.elbejjati.filezz.app.util.MediaScan
import be.elbejjati.filezz.app.util.TakenDates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Renommage en masse : motif avec jetons ({nom}, {n}, {date}…) ou rechercher-remplacer, aperçu, conflits. */
@Composable
fun BulkRenameScreen(files: List<File>, onBack: () -> Unit, onDone: () -> Unit) {
    val k = K.c
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onBack)

    var mode by rememberSaveable { mutableStateOf(RenameMode.PATTERN) }
    var pattern by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("{nom}-{n}", TextRange(9))) }
    var find by rememberSaveable { mutableStateOf("") }
    var replace by rememberSaveable { mutableStateOf("") }
    var start by rememberSaveable { mutableStateOf("1") }
    var digits by rememberSaveable { mutableStateOf("2") }
    var exif by rememberSaveable { mutableStateOf(true) }
    var plans by remember { mutableStateOf<List<RenamePlan>>(emptyList()) }
    var working by remember { mutableStateOf(false) }
    val takenCache = remember { java.util.concurrent.ConcurrentHashMap<String, Long>() }

    val rule = RenameRule(
        mode = mode, pattern = pattern.text, find = find, replace = replace, ignoreCase = true,
        start = start.toIntOrNull()?.coerceIn(0, 999_999) ?: 1, digits = digits.toIntOrNull()?.coerceIn(1, 9) ?: 2,
    )
    LaunchedEffect(rule, exif) {
        delay(120)
        plans = withContext(Dispatchers.IO) {
            BulkRename.plan(files, rule) { f ->
                if (exif) takenCache.getOrPut(f.absolutePath) { TakenDates.of(f) } else f.lastModified()
            }
        }
    }
    val problems = plans.count { it.problem != null }
    val changes = plans.count { it.changed && it.problem == null }
    val folder = files.firstOrNull()?.parentFile?.name ?: ""
    val noun = if (files.all { be.elbejjati.filezz.app.data.Kinds.of(it.name, it.isDirectory) == be.elbejjati.filezz.app.data.Kind.IMAGE }) tr("photos") else tr("éléments")

    Column(Modifier.fillMaxSize().background(k.bg).statusBarsPadding().imePadding()) {
        ToolHeader(tr("Renommer %1\$s %2\$s", files.size, noun), folder, onBack)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
            item {
                KCard(Modifier.padding(top = 8.dp).fillMaxWidth(), padding = 16.dp) {
                    Segmented(listOf(RenameMode.PATTERN to tr("Motif"), RenameMode.REPLACE to tr("Remplacer")), mode) { mode = it }
                    Spacer(Modifier.height(14.dp))
                    if (mode == RenameMode.PATTERN) {
                        Field(tr("Nouveau nom"), pattern, { pattern = it })
                        Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            BulkRename.TOKENS.forEach { token ->
                                val used = pattern.text.contains(token)
                                Box(
                                    Modifier.height(32.dp).clip(RoundedCornerShape(10.dp)).background(if (used) k.accentSoft else k.surface)
                                        .border(1.dp, if (used) k.accent else k.border, RoundedCornerShape(10.dp))
                                        .clickable(role = Role.Button, onClickLabel = tr("Insérer %1\$s", token)) {
                                            val t = pattern.text
                                            val at = pattern.selection.end.coerceIn(0, t.length)
                                            val next = t.substring(0, at) + token + t.substring(at)
                                            pattern = TextFieldValue(next, TextRange(at + token.length))
                                        }.padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) { Text(token, style = KType.small.copy(fontFamily = KType.mono.fontFamily), color = if (used) k.accentInk else k.ink2) }
                            }
                        }
                        Text(tr("{n} : numéro · {date} : 2026-11-02 · {heure} : 14-15-30 · l’extension est gardée"), style = KType.meta, color = k.ink3, modifier = Modifier.padding(top = 8.dp))
                        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.weight(1f)) { SmallField(tr("Commencer à"), start) { start = it.filter(Char::isDigit).take(6) } }
                            Box(Modifier.weight(1f)) { SmallField(tr("Chiffres"), digits) { digits = it.filter(Char::isDigit).take(1) } }
                        }
                        Row(
                            Modifier.padding(top = 12.dp).fillMaxWidth().toggleable(exif, role = Role.Switch) { exif = it },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(tr("Date de prise de vue"), style = KType.labelStrong, color = k.ink)
                                Text(tr("Lue dans les photos (EXIF), sinon date du fichier"), style = KType.meta, color = k.ink3)
                            }
                            KSwitch(exif, null)
                        }
                    } else {
                        TextField2(tr("Rechercher"), find) { find = it }
                        Spacer(Modifier.height(10.dp))
                        TextField2(tr("Remplacer par"), replace) { replace = it }
                        Text(tr("Sans tenir compte des majuscules · l’extension est gardée"), style = KType.meta, color = k.ink3, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
            item {
                Row(Modifier.padding(top = 18.dp, bottom = 10.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Aperçu"), style = KType.section, color = k.ink, modifier = Modifier.weight(1f))
                    Text(
                        when {
                            problems > 0 -> tr("%1\$s conflit%2\$s", problems, if (problems > 1) "s" else "")
                            changes == 0 -> tr("Aucun changement")
                            else -> tr("Aucun conflit")
                        },
                        style = KType.smallStrong, color = if (problems > 0) k.dangerInk else if (changes == 0) k.ink3 else k.okInk,
                    )
                }
            }
            item {
                KCard(Modifier.fillMaxWidth()) {
                    plans.take(200).forEachIndexed { i, p ->
                        if (i > 0) KDivider()
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Text(
                                p.file.name, style = KType.meta.copy(fontFamily = KType.mono.fontFamily, textDecoration = if (p.changed) TextDecoration.LineThrough else null),
                                color = k.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(p.newName, style = KType.small.copy(fontFamily = KType.mono.fontFamily), color = if (p.problem != null) k.dangerInk else k.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (p.problem != null) Text(p.problem, style = KType.meta, color = k.dangerInk)
                        }
                    }
                    if (plans.size > 200) Text(tr("et %1\$s autres…", plans.size - 200), style = KType.meta, color = k.ink3, modifier = Modifier.padding(16.dp))
                }
            }
        }
        PrimaryButton(
            text = if (working) tr("Renommage…") else if (changes > 0) tr("Renommer %1\$s fichier%2\$s", changes, if (changes > 1) "s" else "") else tr("Renommer"),
            icon = KIcons.Rename,
            enabled = changes > 0 && problems == 0 && !working,
            onClick = {
                working = true
                val todo = plans
                scope.launch {
                    val n = withContext(Dispatchers.IO) {
                        BulkRename.apply(todo).also {
                            MediaScan.scan(context, todo.flatMap { p -> listOf(p.file.absolutePath, File(p.file.parentFile, p.newName).absolutePath) })
                        }
                    }
                    working = false
                    be.elbejjati.filezz.app.util.Intents.toast(context, trn(n, tr("%1\$s fichier renommé", n), tr("%1\$s fichiers renommés", n)))
                    onDone()
                }
            },
            modifier = Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    val k = K.c
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(k.surface2).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(10.dp)).background(if (on) k.surface else androidx.compose.ui.graphics.Color.Transparent)
                    .semantics { isSelected = on }
                    .clickable(role = Role.RadioButton) { onSelect(value) },
                contentAlignment = Alignment.Center,
            ) { Text(label, style = if (on) KType.labelStrong else KType.label, color = if (on) k.ink else k.ink2) }
        }
    }
}

@Composable
private fun Field(label: String, value: TextFieldValue, onChange: (TextFieldValue) -> Unit) {
    val k = K.c
    val kb = rememberKeyboardOnClick()
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true,
        label = { Text(label, style = KType.small) },
        keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
        textStyle = KType.mono.copy(color = k.ink), shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = k.accent, unfocusedBorderColor = k.border, cursorColor = k.accent, focusedLabelColor = k.accentInk),
        readOnly = kb.readOnly, interactionSource = kb.interactionSource,
        modifier = kb.modifier.fillMaxWidth(),
    )
}

@Composable
private fun TextField2(label: String, value: String, onChange: (String) -> Unit) {
    val k = K.c
    val kb = rememberKeyboardOnClick()
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true,
        label = { Text(label, style = KType.small) },
        keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
        textStyle = KType.mono.copy(color = k.ink), shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = k.accent, unfocusedBorderColor = k.border, cursorColor = k.accent, focusedLabelColor = k.accentInk),
        readOnly = kb.readOnly, interactionSource = kb.interactionSource,
        modifier = kb.modifier.fillMaxWidth(),
    )
}

@Composable
private fun SmallField(label: String, value: String, onChange: (String) -> Unit) {
    val k = K.c
    val kb = rememberKeyboardOnClick()
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true,
        label = { Text(label, style = KType.small) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        textStyle = KType.mono.copy(color = k.ink), shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = k.accent, unfocusedBorderColor = k.border, cursorColor = k.accent, focusedLabelColor = k.accentInk),
        readOnly = kb.readOnly, interactionSource = kb.interactionSource,
        modifier = kb.modifier.fillMaxWidth(),
    )
}
