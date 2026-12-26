package be.elbejjati.filezz.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import be.elbejjati.filezz.app.R
import be.elbejjati.filezz.app.data.Kind

/** Couleurs de Filezz, reprises du canvas Claude Design. */
@Immutable
data class KColors(
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val border: Color,
    val ink: Color,
    val ink2: Color,
    val ink3: Color,
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val accentInk: Color,
    val ok: Color,
    val okSoft: Color,
    val okInk: Color,
    val danger: Color,
    val dangerSoft: Color,
    val dangerInk: Color,
    val off: Color,
    val bar: Color,
    val onBar: Color,
    val onBar2: Color,
    val logoBg: Color,
    val logoBack: Color,
    val logoFront: Color,
    val isDark: Boolean,
    val cats: Map<Kind, Pair<Color, Color>>,
    /** Tuile « Sauvegarde » (bleu ciel). */
    val sky: Pair<Color, Color>,
)

private fun c(hex: Long) = Color(hex or 0xFF000000)

val LightK = KColors(
    bg = c(0xF3F4F7), surface = c(0xFFFFFF), surface2 = c(0xECEEF2), border = c(0xE3E6EC),
    ink = c(0x0F1218), ink2 = c(0x4F5665), ink3 = c(0x646B7A),
    accent = c(0x2B59FF), onAccent = c(0xFFFFFF), accentSoft = c(0xE7EDFF), accentInk = c(0x1D3FD1),
    ok = c(0x0E9F6E), okSoft = c(0xE2F5EC), okInk = c(0x087150),
    danger = c(0xD93036), dangerSoft = c(0xFDECEC), dangerInk = c(0xB4232A),
    off = c(0xC9CED8), bar = c(0x0F1218), onBar = c(0xFFFFFF), onBar2 = c(0xC3C8D2),
    logoBg = c(0xE7EDFF), logoBack = c(0x2B59FF), logoFront = c(0xF26B1D),
    isDark = false,
    cats = mapOf(
        Kind.IMAGE to (c(0xE7EDFF) to c(0x2B59FF)),
        Kind.VIDEO to (c(0xFFEDE2) to c(0xD9520B)),
        Kind.AUDIO to (c(0xF0E8FF) to c(0x7038D8)),
        Kind.DOC to (c(0xDFF4EF) to c(0x0A8268)),
        Kind.APK to (c(0xE6F5DE) to c(0x3A8419)),
        Kind.ARCHIVE to (c(0xFFF3D1) to c(0xA86A0C)),
        Kind.OTHER to (c(0xECEEF2) to c(0x3A4150)),
        Kind.DIR to (c(0xE7EDFF) to c(0x2B59FF)),
    ),
    sky = c(0xE0F2FB) to c(0x0B6E99),
)

val DarkK = KColors(
    bg = c(0x0D0F13), surface = c(0x161920), surface2 = c(0x1F232C), border = c(0x272C36),
    ink = c(0xF1F3F7), ink2 = c(0xB3BAC7), ink3 = c(0x8E96A5),
    accent = c(0x7C95FF), onAccent = c(0x0D0F13), accentSoft = c(0x1E2547), accentInk = c(0xAFC0FF),
    ok = c(0x3DD39A), okSoft = c(0x12302A), okInk = c(0x7BE3BB),
    danger = c(0xFF6B6F), dangerSoft = c(0x3A1A1C), dangerInk = c(0xFFA3A6),
    off = c(0x3A404C), bar = c(0x262B36), onBar = c(0xF1F3F7), onBar2 = c(0xB3BAC7),
    logoBg = c(0x1E2547), logoBack = c(0x6F8BFF), logoFront = c(0xFF7A33),
    isDark = true,
    cats = mapOf(
        Kind.IMAGE to (c(0x1E2547) to c(0x8EA6FF)),
        Kind.VIDEO to (c(0x3A2418) to c(0xFF9A5C)),
        Kind.AUDIO to (c(0x2A2142) to c(0xB48CFF)),
        Kind.DOC to (c(0x12302A) to c(0x4FD1B3)),
        Kind.APK to (c(0x1C2E17) to c(0x86D35E)),
        Kind.ARCHIVE to (c(0x33290F) to c(0xF2C14E)),
        Kind.OTHER to (c(0x232731) to c(0xB3BAC7)),
        Kind.DIR to (c(0x1E2547) to c(0x7C95FF)),
    ),
    sky = c(0x0F2C3A) to c(0x5CC3EE),
)

val LocalK = staticCompositionLocalOf { LightK }

object KFonts {
    val Inter = FontFamily(
        Font(R.font.inter_regular, FontWeight.Normal),
        Font(R.font.inter_medium, FontWeight.Medium),
        Font(R.font.inter_semibold, FontWeight.SemiBold),
        Font(R.font.inter_bold, FontWeight.Bold),
    )
    val Grotesk = FontFamily(
        Font(R.font.spacegrotesk_medium, FontWeight.Medium),
        Font(R.font.spacegrotesk_semibold, FontWeight.SemiBold),
        Font(R.font.spacegrotesk_bold, FontWeight.Bold),
    )
    val Mono = FontFamily(Font(R.font.jetbrainsmono_medium, FontWeight.Medium))
}

/** Styles de texte du canvas. */
object KType {
    val display = TextStyle(fontFamily = KFonts.Grotesk, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.02).em)
    val title = TextStyle(fontFamily = KFonts.Grotesk, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.01).em)
    val big = TextStyle(fontFamily = KFonts.Grotesk, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 32.sp, letterSpacing = (-0.02).em)
    val section = TextStyle(fontFamily = KFonts.Grotesk, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp)
    val sheetTitle = TextStyle(fontFamily = KFonts.Grotesk, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp)
    val body = TextStyle(fontFamily = KFonts.Inter, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp)
    val bodyStrong = TextStyle(fontFamily = KFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp)
    val text = TextStyle(fontFamily = KFonts.Inter, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp)
    val label = TextStyle(fontFamily = KFonts.Inter, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp)
    val labelStrong = TextStyle(fontFamily = KFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp)
    val small = TextStyle(fontFamily = KFonts.Inter, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp)
    val smallStrong = TextStyle(fontFamily = KFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp)
    val meta = TextStyle(fontFamily = KFonts.Inter, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp)
    val tab = TextStyle(fontFamily = KFonts.Inter, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp)
    val overline = TextStyle(fontFamily = KFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.04.em)
    val mono = TextStyle(fontFamily = KFonts.Mono, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp)
}

@Composable
fun FilezzTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val k = if (dark) DarkK else LightK
    val scheme = if (dark) {
        darkColorScheme(
            primary = k.accent, onPrimary = k.onAccent, primaryContainer = k.accentSoft, onPrimaryContainer = k.accentInk,
            background = k.bg, onBackground = k.ink, surface = k.surface, onSurface = k.ink,
            surfaceVariant = k.surface2, onSurfaceVariant = k.ink2, outline = k.border, outlineVariant = k.border,
            error = k.danger, surfaceContainer = k.surface, surfaceContainerHigh = k.surface,
            surfaceContainerHighest = k.surface2, surfaceContainerLow = k.surface,
        )
    } else {
        lightColorScheme(
            primary = k.accent, onPrimary = k.onAccent, primaryContainer = k.accentSoft, onPrimaryContainer = k.accentInk,
            background = k.bg, onBackground = k.ink, surface = k.surface, onSurface = k.ink,
            surfaceVariant = k.surface2, onSurfaceVariant = k.ink2, outline = k.border, outlineVariant = k.border,
            error = k.danger, surfaceContainer = k.surface, surfaceContainerHigh = k.surface,
            surfaceContainerHighest = k.surface2, surfaceContainerLow = k.surface,
        )
    }
    val base = Typography()
    val typo = Typography(
        bodyLarge = base.bodyLarge.copy(fontFamily = KFonts.Inter),
        bodyMedium = base.bodyMedium.copy(fontFamily = KFonts.Inter),
        bodySmall = base.bodySmall.copy(fontFamily = KFonts.Inter),
        labelLarge = base.labelLarge.copy(fontFamily = KFonts.Inter),
        labelMedium = base.labelMedium.copy(fontFamily = KFonts.Inter),
        labelSmall = base.labelSmall.copy(fontFamily = KFonts.Inter),
        titleLarge = base.titleLarge.copy(fontFamily = KFonts.Grotesk, fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontFamily = KFonts.Inter, fontWeight = FontWeight.SemiBold),
        titleSmall = base.titleSmall.copy(fontFamily = KFonts.Inter),
        headlineSmall = base.headlineSmall.copy(fontFamily = KFonts.Grotesk, fontWeight = FontWeight.SemiBold),
    )
    CompositionLocalProvider(LocalK provides k) {
        MaterialTheme(colorScheme = scheme, typography = typo) {
            // Ondulation + anneau d'accent au focus (TV, clavier) pour tous les éléments cliquables.
            val ring = androidx.compose.runtime.remember(k.accent) { be.elbejjati.filezz.app.ui.components.FocusRingIndication(k.accent) }
            CompositionLocalProvider(androidx.compose.foundation.LocalIndication provides ring) {
                be.elbejjati.filezz.app.ui.components.TvScroll(content)
            }
        }
    }
}

/** Raccourci : `K.c.accent`. */
object K {
    val c: KColors
        @Composable get() = LocalK.current
}
