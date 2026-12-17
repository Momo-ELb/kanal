package be.elbejjati.filezz.app.ui.components

import be.elbejjati.filezz.app.util.tr

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** QR code (ZXing) dessiné en carrés noirs sur fond blanc, quel que soit le thème, pour rester lisible. */
@Composable
fun QrCode(text: String, modifier: Modifier = Modifier, description: String = tr("QR code de l’adresse")) {
    val matrix = remember(text) {
        runCatching {
            QRCodeWriter().encode(
                text, BarcodeFormat.QR_CODE, 0, 0,
                mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
            )
        }.getOrNull()
    }
    Canvas(modifier.background(Color.White).semantics { contentDescription = description }) {
        val m = matrix ?: return@Canvas
        val n = m.width
        val cell = size.minDimension / n
        val ink = Color(0xFF0F1218)
        for (y in 0 until n) {
            for (x in 0 until n) {
                if (m.get(x, y)) drawRect(ink, Offset(x * cell, y * cell), Size(cell + 0.6f, cell + 0.6f))
            }
        }
    }
}
