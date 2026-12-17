package be.elbejjati.filezz.app.ui.viewer

import be.elbejjati.filezz.app.util.tr

import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import be.elbejjati.filezz.app.ui.components.KIconButton
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.util.Fmt
import be.elbejjati.filezz.app.util.Intents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Un PDF ouvert : PdfRenderer n'ouvre qu'une page à la fois, d'où le verrou. */
private class PdfDoc(file: File) {
    private val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(fd)
    private val lock = Mutex()
    val pageCount: Int = renderer.pageCount
    /** Rapport largeur / hauteur de chaque page (points PDF). */
    val ratios: List<Float> = (0 until pageCount).map { i -> renderer.openPage(i).use { it.width.toFloat() / it.height.coerceAtLeast(1) } }

    suspend fun render(index: Int, widthPx: Int): Bitmap = lock.withLock {
        renderer.openPage(index).use { page ->
            val w = widthPx.coerceIn(200, 2400)
            val h = (w * page.height.toFloat() / page.width.coerceAtLeast(1)).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(AColor.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bmp
        }
    }

    /** Fermé sur le même fil que le rendu, après la page en cours. */
    fun closeLater() {
        CoroutineScope(pdfDispatcher).launch {
            lock.withLock {
                runCatching { renderer.close() }
                runCatching { fd.close() }
            }
        }
    }
}

private sealed interface PdfLoad {
    data object Loading : PdfLoad
    data class Ready(val doc: PdfDoc) : PdfLoad
    data class Failed(val message: String) : PdfLoad
}

@OptIn(ExperimentalCoroutinesApi::class)
private val pdfDispatcher = Dispatchers.IO.limitedParallelism(1)

private val ZOOMS = listOf(1f, 1.5f, 2f, 3f)

/** Lecteur PDF : pages les unes sous les autres, zoom par paliers, numéro de page. */
@Composable
fun PdfViewerScreen(file: File, onBack: () -> Unit) {
    val k = K.c
    val context = LocalContext.current
    BackHandler(onBack = onBack)
    val load by produceState<PdfLoad>(PdfLoad.Loading, file) {
        value = withContext(pdfDispatcher) {
            runCatching { PdfLoad.Ready(PdfDoc(file)) }.getOrElse { e ->
                PdfLoad.Failed(if (e is SecurityException) tr("Ce PDF est protégé par un mot de passe") else tr("PDF illisible ou abîmé"))
            }
        }
    }
    DisposableEffect(load) {
        val l = load
        onDispose { if (l is PdfLoad.Ready) l.doc.closeLater() }
    }
    var zoom by remember { mutableFloatStateOf(1f) }
    val list = rememberLazyListState()
    val pageNow by remember { derivedStateOf { list.firstVisibleItemIndex + 1 } }

    Box(Modifier.fillMaxSize().background(k.surface2)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.background(k.surface).statusBarsPadding()) {
                ViewerHeader(
                    file.name,
                    (load as? PdfLoad.Ready)?.let { tr("PDF · %1\$s page%2\$s · %3\$s", it.doc.pageCount, if (it.doc.pageCount > 1) "s" else "", Fmt.size(file.length())) },
                    onBack,
                ) {
                    KIconButton(KIcons.Share, tr("Partager"), { Intents.share(context, listOf(file)) })
                }
            }
            when (val l = load) {
                PdfLoad.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = k.accent, strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
                }
                is PdfLoad.Failed -> CannotShow(KIcons.Doc, l.message, tr("Tu peux l’ouvrir dans une autre app."), file)
                is PdfLoad.Ready -> BoxWithConstraints(Modifier.fillMaxSize()) {
                    val pageWidth = maxWidth * zoom
                    val density = LocalDensity.current
                    val px = with(density) { (pageWidth - 32.dp).roundToPx() }
                    Box(Modifier.fillMaxSize().then(if (zoom > 1f) Modifier.horizontalScroll(rememberScrollState()) else Modifier)) {
                        LazyColumn(
                            state = list,
                            modifier = Modifier.width(pageWidth).fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(l.doc.pageCount) { i -> PdfPage(l.doc, i, px) }
                        }
                    }
                }
            }
        }
        val ready = load as? PdfLoad.Ready
        if (ready != null) {
            Row(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 20.dp)
                    .shadow(12.dp, RoundedCornerShape(26.dp)).clip(RoundedCornerShape(26.dp)).background(k.bar)
                    .height(52.dp).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KIconButton(KIcons.ZoomOut, tr("Dézoomer"), { zoom = ZOOMS.lastOrNull { it < zoom } ?: zoom }, tint = k.onBar, enabled = zoom > ZOOMS.first())
                Text(tr("Page %1\$s sur %2\$s", pageNow, ready.doc.pageCount), style = KType.labelStrong, color = k.onBar, modifier = Modifier.padding(horizontal = 6.dp))
                KIconButton(KIcons.ZoomIn, tr("Zoomer"), { zoom = ZOOMS.firstOrNull { it > zoom } ?: zoom }, tint = k.onBar, enabled = zoom < ZOOMS.last())
            }
        }
    }
}

@Composable
private fun PdfPage(doc: PdfDoc, index: Int, widthPx: Int) {
    val bmp by produceState<Bitmap?>(null, doc, index, widthPx) {
        value = runCatching { withContext(pdfDispatcher) { doc.render(index, widthPx) } }.getOrNull()
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(doc.ratios.getOrElse(index) { 0.707f }.coerceIn(0.2f, 5f))
            .shadow(2.dp, RoundedCornerShape(4.dp)).background(Color.White)
            .semantics { contentDescription = tr("Page %1\$s", index + 1) },
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxSize())
        else CircularProgressIndicator(color = K.c.accent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
    }
}
