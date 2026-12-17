package be.elbejjati.filezz.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import be.elbejjati.filezz.app.data.LinkSender
import be.elbejjati.filezz.app.data.Prefs
import be.elbejjati.filezz.app.data.Remotes
import be.elbejjati.filezz.app.ui.link.DeviceChooser
import be.elbejjati.filezz.app.ui.link.SendProgress
import be.elbejjati.filezz.app.ui.link.SendState
import be.elbejjati.filezz.app.ui.theme.K
import be.elbejjati.filezz.app.ui.theme.KType
import be.elbejjati.filezz.app.ui.theme.FilezzTheme
import be.elbejjati.filezz.app.ui.tools.ToolHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** « Partager › Envoyer avec Filezz » depuis une autre app : choisir un appareil Filezz appairé et envoyer. */
class ShareActivity : ComponentActivity() {

    @Suppress("DEPRECATION")
    private fun uris(i: Intent): List<Uri> = when (i.action) {
        Intent.ACTION_SEND -> listOfNotNull(
            if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra(Intent.EXTRA_STREAM),
        )
        Intent.ACTION_SEND_MULTIPLE ->
            (if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableArrayListExtra(Intent.EXTRA_STREAM))
                .orEmpty()
        else -> emptyList()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val items = uris(intent)
        if (items.isEmpty()) {
            Toast.makeText(this, "Rien à envoyer", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        setContent {
            FilezzTheme {
                val k = K.c
                val scope = rememberCoroutineScope()
                val send = remember { SendState() }
                val devices = remember { Prefs(this).linkedDevices() }
                var target by remember { mutableStateOf<String?>(null) }
                Column(Modifier.fillMaxSize().background(k.bg).statusBarsPadding()) {
                    ToolHeader(getString(R.string.share_to_filezz), if (items.size > 1) "${items.size} fichiers" else "1 fichier", onBack = { send.job?.cancel(); finish() })
                    Column(Modifier.padding(top = 8.dp)) {
                        if (target == null) {
                            DeviceChooser(if (items.size > 1) "${items.size} fichiers" else "ce fichier", devices) { conn ->
                                target = conn.label
                                send.job = scope.launch {
                                    val r = withContext(Dispatchers.IO) { runCatching { LinkSender.sendUris(this@ShareActivity, conn, items) { send.progress = it } } }
                                    send.progress = null
                                    r.onSuccess { n ->
                                        be.elbejjati.filezz.app.util.Intents.toast(this@ShareActivity, "${if (n > 1) "$n fichiers envoyés" else "1 fichier envoyé"} à « ${conn.label} »")
                                        finish()
                                    }.onFailure { e ->
                                        if (e !is kotlinx.coroutines.CancellationException) { send.error = Remotes.describe(e); target = null }
                                    }
                                }
                            }
                        } else {
                            Column(Modifier.padding(horizontal = 20.dp)) {
                                Text("Envoi vers « $target »…", style = KType.title, color = k.ink)
                                SendProgress(send) { send.job?.cancel(); finish() }
                            }
                        }
                        send.error?.let { Text("Envoi impossible : $it", style = KType.label, color = k.dangerInk, modifier = Modifier.padding(20.dp)) }
                    }
                }
            }
        }
    }
}
