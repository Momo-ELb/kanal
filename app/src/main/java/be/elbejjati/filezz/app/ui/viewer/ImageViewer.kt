package be.elbejjati.filezz.app.ui.viewer

import be.elbejjati.filezz.app.util.tr

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import be.elbejjati.filezz.app.data.FileItem
import be.elbejjati.filezz.app.ui.explorer.DetailsDialog
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.util.DeviceTrash
import be.elbejjati.filezz.app.util.Fmt
import be.elbejjati.filezz.app.util.Intents
import be.elbejjati.filezz.app.util.MediaScan
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val Scrim = Color(0x8C000000)
private val OnDark2 = Color(0xFFC3C8D2)

/** Visionneuse d'images : balayer d'une photo à l'autre, pincer ou toucher deux fois pour zoomer, diaporama. */
@Composable
fun ImageViewer(images: List<File>, start: File, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val list = remember(images) { mutableStateListOf<File>().apply { addAll(images) } }
    val pager = rememberPagerState(initialPage = images.indexOf(start).coerceAtLeast(0)) { list.size }
    var chrome by remember { mutableStateOf(true) }
    var slideshow by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf<FileItem?>(null) }
    BackHandler(onBack = onBack)

    LaunchedEffect(slideshow) {
        if (slideshow) chrome = false
        while (slideshow && list.size > 1) {
            delay(3_000)
            pager.animateScrollToPage((pager.currentPage + 1) % list.size)
        }
    }

    val current = list.getOrNull(pager.currentPage)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), key = { list.getOrNull(it)?.path ?: it }) { page ->
            val f = list.getOrNull(page) ?: return@HorizontalPager
            ZoomableImage(f, onTap = { chrome = !chrome; if (slideshow) slideshow = false })
        }

        AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            Row(
                Modifier.fillMaxWidth().background(Scrim).statusBarsPadding().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DarkIconButton(KIcons.Back, tr("Retour"), onBack)
                Column(Modifier.weight(1f)) {
                    Text(current?.name ?: "", style = KType.bodyStrong, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (current != null) {
                        Text(
                            tr("%1\$s sur %2\$s · %3\$s · %4\$s", pager.currentPage + 1, list.size, Fmt.size(current.length()), Fmt.date(current.lastModified())),
                            style = KType.meta, color = OnDark2, maxLines = 1,
                        )
                    }
                }
                if (list.size > 1) DarkIconButton(KIcons.Slides, if (slideshow) tr("Arrêter le diaporama") else tr("Diaporama"), { slideshow = !slideshow })
            }
        }

        AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            Row(
                Modifier.fillMaxWidth().background(Scrim).navigationBarsPadding().padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceAround,
            ) {
                BottomAction(KIcons.Share, tr("Partager")) { current?.let { Intents.share(context, listOf(it)) } }
                BottomAction(KIcons.External, tr("Ouvrir avec")) { current?.let { Intents.open(context, it, chooser = true) } }
                BottomAction(KIcons.Info, tr("Détails")) { current?.let { details = FileItem.of(it) } }
                BottomAction(KIcons.Trash, tr("Supprimer")) {
                    val f = current ?: return@BottomAction
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            DeviceTrash.get(context).moveToTrash(listOf(f)).isNotEmpty().also { MediaScan.scan(context, listOf(f.absolutePath)) }
                        }
                        if (ok) {
                            Intents.toast(context, tr("« %1\$s » mis à la corbeille", f.name))
                            list.remove(f)
                            if (list.isEmpty()) onBack()
                        } else {
                            Intents.toast(context, tr("Impossible de supprimer « %1\$s »", f.name))
                        }
                    }
                }
            }
        }
    }
    details?.let { DetailsDialog(it, onDismiss = { details = null }) }
}

@Composable
private fun ZoomableImage(file: File, onTap: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    fun clamp(o: Offset, s: Float): Offset {
        val maxX = size.width * (s - 1) / 2
        val maxY = size.height * (s - 1) / 2
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            .pointerInput(file) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { tap ->
                        if (scale > 1f) { scale = 1f; offset = Offset.Zero }
                        else {
                            scale = 2.5f
                            val center = Offset(size.width / 2f, size.height / 2f)
                            offset = clamp((center - tap) * 1.5f, 2.5f)
                        }
                    },
                )
            }
            .pointerInput(file) {
                // Pincer pour zoomer ; glisser pour se déplacer quand l'image est zoomée.
                // À l'échelle 1, un glissement à un doigt est laissé au pager (photo suivante).
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.size > 1 || scale > 1f) {
                            val newScale = (scale * event.calculateZoom()).coerceIn(1f, 5f)
                            offset = if (newScale <= 1f) Offset.Zero else clamp(offset + event.calculatePan(), newScale)
                            scale = newScale
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        AsyncImage(
            model = file,
            contentDescription = file.name,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        )
    }
}

@Composable
private fun DarkIconButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(androidx.compose.foundation.shape.CircleShape).clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = Color.White, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun BottomAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier.width(76.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
        Text(label, style = KType.meta, color = Color.White, modifier = Modifier.height(18.dp).padding(top = 2.dp))
    }
}
