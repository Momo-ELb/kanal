package be.elbejjati.filezz.app.ui.components

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.text.withStyle
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import be.elbejjati.filezz.app.data.FileItem
import be.elbejjati.filezz.app.data.Kind
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun kindIcon(kind: Kind): ImageVector = when (kind) {
    Kind.DIR -> KIcons.FolderFilled
    Kind.IMAGE -> KIcons.Image
    Kind.VIDEO -> KIcons.Video
    Kind.AUDIO -> KIcons.Music
    Kind.DOC -> KIcons.Doc
    Kind.APK -> KIcons.Apk
    Kind.ARCHIVE -> KIcons.Archive
    Kind.OTHER -> KIcons.File
}

/** Bouton icône rond de 44 dp. */
@Composable
fun KIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color = K.c.ink2,
    iconSize: Dp = 22.dp,
    enabled: Boolean = true,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = if (enabled) tint else tint.copy(alpha = 0.4f), modifier = Modifier.size(iconSize))
    }
}

/** Carré teinté avec l'icône d'une catégorie. */
@Composable
fun KindTile(kind: Kind, size: Dp = 44.dp, radius: Dp = 14.dp, iconSize: Dp = 22.dp) {
    val k = K.c
    val (bg, fg) = k.cats[kind] ?: (k.surface2 to k.ink2)
    Box(
        Modifier.size(size).clip(RoundedCornerShape(radius)).background(bg),
        contentAlignment = Alignment.Center,
    ) {
        val s = if (kind == Kind.DIR) iconSize + 2.dp else iconSize
        Icon(kindIcon(kind), null, tint = fg, modifier = Modifier.size(s))
    }
}

private val apkIcons = LruCache<String, ImageBitmap>(64)

/** Miniature d'un élément : photo, image de vidéo, icône d'APK, ou carré de catégorie. */
@Composable
fun FileThumb(item: FileItem, size: Dp = 44.dp, radius: Dp = 14.dp, iconSize: Dp = 22.dp) {
    val k = K.c
    // Archives et partages réseau : pas de miniature (il faudrait extraire ou télécharger le fichier).
    if (item.origin != be.elbejjati.filezz.app.data.Origin.LOCAL) {
        KindTile(item.kind, size, radius, iconSize)
        return
    }
    when (item.kind) {
        Kind.IMAGE, Kind.VIDEO -> Box(Modifier.size(size).clip(RoundedCornerShape(radius)).background(k.cats[item.kind]!!.first)) {
            Icon(
                kindIcon(item.kind), null, tint = k.cats[item.kind]!!.second,
                modifier = Modifier.size(iconSize).align(Alignment.Center),
            )
            AsyncImage(
                model = item.file,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size),
            )
        }
        Kind.APK -> {
            val context = LocalContext.current
            var icon by remember(item.path) { mutableStateOf<ImageBitmap?>(apkIcons.get(item.path)) }
            LaunchedEffect(item.path) {
                if (icon == null) {
                    icon = withContext(Dispatchers.IO) {
                        runCatching {
                            val pm = context.packageManager
                            val info = pm.getPackageArchiveInfo(item.path, 0)
                            val app = info?.applicationInfo ?: return@runCatching null
                            app.sourceDir = item.path
                            app.publicSourceDir = item.path
                            val d: Drawable = app.loadIcon(pm)
                            d.toBitmap(96, 96).asImageBitmap()
                        }.getOrNull()
                    }
                    icon?.let { apkIcons.put(item.path, it) }
                }
            }
            val bmp = icon
            if (bmp != null) {
                Box(Modifier.size(size).clip(RoundedCornerShape(radius)).background(k.surface2), contentAlignment = Alignment.Center) {
                    Image(bmp, null, modifier = Modifier.size(size - 8.dp))
                }
            } else {
                KindTile(Kind.APK, size, radius, iconSize)
            }
        }
        else -> KindTile(item.kind, size, radius, iconSize)
    }
}

/** Pastille de sélection (rond vide ou coché). */
@Composable
fun SelectCircle(selected: Boolean) {
    val k = K.c
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        if (selected) {
            Box(Modifier.size(24.dp).clip(CircleShape).background(k.accent), contentAlignment = Alignment.Center) {
                Icon(KIcons.Check, null, tint = k.onAccent, modifier = Modifier.size(16.dp))
            }
        } else {
            Box(Modifier.size(22.dp).clip(CircleShape).border(2.dp, k.off, CircleShape))
        }
    }
}

/** Carte blanche bordée, rayon 20–24 dp. */
@Composable
fun KCard(
    modifier: Modifier = Modifier,
    radius: Dp = 20.dp,
    padding: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val k = K.c
    Column(
        modifier
            .clip(RoundedCornerShape(radius))
            .background(k.surface)
            .border(1.dp, k.border, RoundedCornerShape(radius))
            .padding(padding),
        content = content,
    )
}

/**
 * Interrupteur. Dans une ligne qui bascule d'un appui (`Modifier.toggleable`), passer [onCheckedChange] = null : le lecteur
 * d'écran annonce alors la ligne entière, avec son nom et son état, au lieu d'un interrupteur sans nom.
 */
@Composable
fun KSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, enabled: Boolean = true, modifier: Modifier = Modifier) {
    val k = K.c
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedThumbColor = k.onAccent,
            checkedTrackColor = k.accent,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = Color.White,
            uncheckedTrackColor = k.off,
            uncheckedBorderColor = Color.Transparent,
        ),
    )
}

@Composable
fun KDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(K.c.border))
}

/** Ligne de réglage : titre, description, interrupteur. */
@Composable
fun SettingRow(title: String, description: String?, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    val k = K.c
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = KType.bodyStrong, color = k.ink)
            if (description != null) Text(description, style = KType.small, color = k.ink3)
        }
        KSwitch(checked, null, enabled)
    }
}

/** Logo de Filezz (icône E) : dossier bleu derrière, dossier orange devant avec les flèches. */
@Composable
fun FilezzGlyph(size: Dp, ring: Color = K.c.logoBg) {
    val k = K.c
    val u = size / 24f
    Box(Modifier.size(size)) {
        Icon(KIcons.FolderFilled, null, tint = k.logoBack, modifier = Modifier.size(size).offset(x = u * -2.2f, y = u * -2.6f))
        Box(Modifier.size(size).offset(x = u * 1.6f, y = u * 1.4f)) {
            Icon(KIcons.FolderFilled, null, tint = k.logoFront, modifier = Modifier.size(size))
            Icon(KIcons.FolderRing, null, tint = ring, modifier = Modifier.size(size))
            Icon(KIcons.GlyphArrows, null, tint = Color.White, modifier = Modifier.size(size))
        }
    }
}

/** Nom de l'app : « File » à l'encre, « zz » en orange (couleur du dossier de devant du logo). */
@Composable
fun FilezzWordmark(style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier) {
    val k = K.c
    Text(
        androidx.compose.ui.text.buildAnnotatedString {
            append("File")
            withStyle(androidx.compose.ui.text.SpanStyle(color = k.logoFront)) { append("zz") }
        },
        style = style, color = k.ink, modifier = modifier,
    )
}

/** Icône de l'app : le logo sur sa tuile bleu clair. */
@Composable
fun FilezzTile(size: Dp, radius: Dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(radius)).background(K.c.logoBg),
        contentAlignment = Alignment.Center,
    ) {
        FilezzGlyph(size * 0.62f)
    }
}

/** Bouton principal pleine largeur (56 dp). */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    container: Color = K.c.accent,
    content: Color = K.c.onAccent,
    height: Dp = 56.dp,
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(18.dp))
            .background(if (enabled) container else container.copy(alpha = 0.4f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = content, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(text, style = KType.bodyStrong.copy(fontSize = KType.bodyStrong.fontSize * 1.05f), color = content)
    }
}

/** Pastille cliquable (chip) avec icône. */
@Composable
fun KChip(text: String, icon: ImageVector?, onClick: () -> Unit, selected: Boolean = false) {
    val k = K.c
    Row(
        Modifier
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) k.accentSoft else k.surface)
            .border(1.dp, if (selected) k.accentSoft else k.border, RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = if (icon != null) 10.dp else 14.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = k.accent, modifier = Modifier.size(18.dp))
        Text(text, style = KType.label, color = if (selected) k.accentInk else k.ink, maxLines = 1)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = KType.section, color = K.c.ink, modifier = Modifier.weight(1f))
        trailing()
    }
}
