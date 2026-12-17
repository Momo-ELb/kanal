package be.elbejjati.filezz.app.ui.viewer

import be.elbejjati.filezz.app.util.tr

import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import be.elbejjati.filezz.app.data.Kind
import be.elbejjati.filezz.app.data.Kinds
import be.elbejjati.filezz.app.ui.components.KIconButton
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KIcons
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.util.Fmt
import be.elbejjati.filezz.app.util.Intents
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

private val SPEEDS = listOf(1f, 1.25f, 1.5f, 2f, 0.75f)

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec) else String.format(Locale.ROOT, "%d:%02d", m, sec)
}

private fun speedLabel(v: Float) = (if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString().replace('.', ',')) + "×"

/** Lecteur audio et vidéo (Media3 ExoPlayer) : lecture, pause, ±10 s, barre de progression, vitesse. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun MediaPlayerScreen(file: File, onBack: () -> Unit) {
    val k = K.c
    val context = LocalContext.current
    val video = Kinds.of(file.name, false) == Kind.VIDEO
    val player = remember(file) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            prepare()
            playWhenReady = true
        }
    }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var speed by remember { mutableFloatStateOf(1f) }
    var error by remember { mutableStateOf<String?>(null) }
    var seeking by remember { mutableStateOf<Float?>(null) }
    var aspect by remember { mutableFloatStateOf(16f / 9f) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlayerError(e: PlaybackException) { error = e.errorCodeName.lowercase(Locale.ROOT).replace('_', ' ') }
            override fun onPlaybackStateChanged(state: Int) {
                if (player.duration > 0) duration = player.duration
                if (state == Player.STATE_ENDED) { player.pause(); player.seekTo(0) }
            }
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width > 0 && size.height > 0) aspect = size.width * size.pixelWidthHeightRatio / size.height
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            if (player.duration > 0) duration = player.duration
            delay(250)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    BackHandler(onBack = onBack)

    Column(Modifier.fillMaxSize().background(if (video) Color.Black else k.bg).statusBarsPadding().navigationBarsPadding()) {
        Box(Modifier.background(if (video) Color.Black else k.bg)) {
            if (video) {
                Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    KIconButton(KIcons.Back, tr("Retour"), onBack, tint = Color.White)
                    Text(file.name, style = KType.bodyStrong, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    KIconButton(KIcons.Share, tr("Partager"), { Intents.share(context, listOf(file)) }, tint = Color.White)
                }
            } else {
                ViewerHeader(tr("Lecture"), file.parentFile?.name, onBack) {
                    KIconButton(KIcons.Share, tr("Partager"), { Intents.share(context, listOf(file)) })
                }
            }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (video) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            this.player = player
                        }
                    },
                    modifier = Modifier.fillMaxWidth().aspectRatio(aspect.coerceIn(0.3f, 3f)).semantics { contentDescription = tr("Vidéo %1\$s", file.name) },
                )
            } else {
                Box(Modifier.size(220.dp).clip(RoundedCornerShape(40.dp)).background(k.cats[Kind.AUDIO]?.first ?: k.surface2), contentAlignment = Alignment.Center) {
                    Icon(KIcons.Music, null, tint = k.cats[Kind.AUDIO]?.second ?: k.ink2, modifier = Modifier.size(96.dp))
                }
                Spacer(Modifier.height(28.dp))
                Text(file.name, style = KType.title, color = k.ink, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${file.extension.uppercase(Locale.ROOT)} · ${Fmt.size(file.length())}" + if (duration > 0) " · ${clock(duration)}" else "",
                    style = KType.small, color = k.ink3, modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (error != null) {
                Text(tr("Lecture impossible : %1\$s", error), style = KType.small, color = if (video) Color(0xFFFFA3A6) else k.dangerInk, modifier = Modifier.padding(top = 12.dp), textAlign = TextAlign.Center)
            }
        }
        val fg = if (video) Color.White else k.ink
        val fg3 = if (video) Color(0xFFC3C8D2) else k.ink3
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val shown = seeking ?: if (duration > 0) position.toFloat() / duration else 0f
            Slider(
                value = shown.coerceIn(0f, 1f),
                onValueChange = { seeking = it },
                onValueChangeFinished = { seeking?.let { player.seekTo((it * duration).toLong()) }; seeking = null },
                colors = SliderDefaults.colors(thumbColor = k.accent, activeTrackColor = k.accent, inactiveTrackColor = if (video) Color(0x55FFFFFF) else k.off),
                modifier = Modifier.semantics { contentDescription = tr("Position de lecture") },
            )
            Row(Modifier.fillMaxWidth()) {
                Text(clock(seeking?.let { (it * duration).toLong() } ?: position), style = KType.meta.copy(fontFamily = KType.mono.fontFamily), color = fg3, modifier = Modifier.weight(1f))
                Text(if (duration > 0) clock(duration) else "--:--", style = KType.meta.copy(fontFamily = KType.mono.fontFamily), color = fg3)
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                RoundButton(KIcons.Back10, tr("Reculer de 10 secondes"), 52, if (video) Color(0x33FFFFFF) else k.surface, fg) { player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0)) }
                RoundButton(if (playing) KIcons.Pause else KIcons.Play, if (playing) tr("Pause") else tr("Lecture"), 76, k.accent, k.onAccent) {
                    if (player.isPlaying) player.pause() else {
                        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                        player.play()
                    }
                }
                RoundButton(KIcons.Fwd10, tr("Avancer de 10 secondes"), 52, if (video) Color(0x33FFFFFF) else k.surface, fg) {
                    val d = player.duration
                    player.seekTo(if (d > 0) (player.currentPosition + 10_000).coerceAtMost(d) else player.currentPosition + 10_000)
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, if (video) Color(0x55FFFFFF) else k.border, RoundedCornerShape(18.dp))
                    .clickable(role = Role.Button) {
                        speed = SPEEDS[(SPEEDS.indexOf(speed) + 1) % SPEEDS.size]
                        player.playbackParameters = PlaybackParameters(speed)
                    }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(KIcons.Speed, null, tint = fg3, modifier = Modifier.size(16.dp))
                Text(tr("Vitesse %1\$s", speedLabel(speed)), style = KType.smallStrong, color = fg3)
            }
        }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, size: Int, bg: Color, fg: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(bg).clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size((size * 0.42f).dp))
    }
}
