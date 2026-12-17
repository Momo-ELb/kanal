package be.elbejjati.filezz.app.ui.viewer

import be.elbejjati.filezz.app.util.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import be.elbejjati.filezz.app.data.Kind
import be.elbejjati.filezz.app.data.Kinds
import be.elbejjati.filezz.app.data.TextDocs
import be.elbejjati.filezz.app.ui.components.KIconButton
import be.elbejjati.filezz.app.ui.components.PrimaryButton
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.util.Intents
import java.io.File
import java.util.Locale

enum class ViewerKind { IMAGE, TEXT, PDF, MEDIA }

object Viewers {
    /** La visionneuse intégrée qui sait ouvrir [file], ou null (le fichier part dans une autre app). */
    fun kindOf(file: File): ViewerKind? {
        if (file.isDirectory) return null
        val ext = file.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when {
            ext == "pdf" -> ViewerKind.PDF
            ext in setOf("svg") -> null
            Kinds.of(file.name, false) == Kind.IMAGE -> ViewerKind.IMAGE
            Kinds.of(file.name, false) == Kind.VIDEO || Kinds.of(file.name, false) == Kind.AUDIO -> ViewerKind.MEDIA
            TextDocs.isText(file.name) && ext !in setOf("rtf", "html", "htm") -> ViewerKind.TEXT
            else -> null
        }
    }
}

/** Ouvre [files] (une image parmi d'autres, ou un seul fichier) dans la bonne visionneuse. */
@Composable
fun ViewerScreen(files: List<File>, index: Int, onBack: () -> Unit) {
    val file = files.getOrNull(index) ?: files.firstOrNull()
    if (file == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    when (Viewers.kindOf(file)) {
        ViewerKind.IMAGE -> ImageViewer(files.filter { Viewers.kindOf(it) == ViewerKind.IMAGE }.ifEmpty { listOf(file) }, file, onBack)
        ViewerKind.TEXT -> TextEditorScreen(file, onBack)
        ViewerKind.PDF -> PdfViewerScreen(file, onBack)
        ViewerKind.MEDIA -> MediaPlayerScreen(file, onBack)
        null -> {
            val context = LocalContext.current
            LaunchedEffect(file) {
                Intents.open(context, file)
                onBack()
            }
        }
    }
}

/** En-tête commun des visionneuses claires (texte, PDF, lecteur). */
@Composable
internal fun ViewerHeader(title: String, subtitle: String?, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    val k = K.c
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp, end = 8.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        KIconButton(KIcons.Back, tr("Retour"), onBack, tint = k.ink)
        Column(Modifier.weight(1f)) {
            Text(title, style = KType.title.copy(fontSize = KType.title.fontSize * 0.9f), color = k.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = KType.meta, color = k.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

/** Message quand un fichier ne peut pas être affiché ici, avec « Ouvrir avec une autre app ». */
@Composable
internal fun CannotShow(icon: ImageVector, title: String, text: String, file: File) {
    val k = K.c
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(64.dp).clip(RoundedCornerShape(22.dp)).background(k.surface2), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = k.ink2, modifier = Modifier.size(30.dp))
            }
            Spacer(Modifier.height(16.dp))
            Text(title, style = KType.bodyStrong, color = k.ink, textAlign = TextAlign.Center)
            Text(text, style = KType.small, color = k.ink3, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(20.dp))
            PrimaryButton(tr("Ouvrir avec une autre app"), { Intents.open(context, file, chooser = true) }, modifier = Modifier.width(280.dp), icon = KIcons.External, height = 48.dp)
        }
    }
}
