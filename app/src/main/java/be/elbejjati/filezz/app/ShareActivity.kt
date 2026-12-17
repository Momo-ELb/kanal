package be.elbejjati.filezz.app

import be.elbejjati.filezz.app.util.tr
import be.elbejjati.filezz.app.util.trn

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

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(be.elbejjati.filezz.app.util.AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val items = uris(intent)
        if (items.isEmpty()) {
            Toast.makeText(this, tr("Rien à envoyer"), Toast.LENGTH_SHORT).show()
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
                    ToolHeader(getString(R.string.share_to_filezz), trn(items.size, tr("1 fichier"), tr("%1\$s fichiers", items.size)), onBack = { send.job?.cancel(); finish() })
                    Column(Modifier.padding(top = 8.dp)) {
                        if (target == null) {
                            DeviceChooser(trn(items.size, tr("ce fichier"), tr("%1\$s fichiers", items.size)), devices) { conn ->
                                target = conn.label
                                send.job = scope.launch {
                                    val r = withContext(Dispatchers.IO) { runCatching { LinkSender.sendUris(this@ShareActivity, conn, items) { send.progress = it } } }
                                    send.progress = null
                                    r.onSuccess { n ->
                                        be.elbejjati.filezz.app.util.Intents.toast(this@ShareActivity, tr("%1\$s à « %2\$s »", trn(n, tr("1 fichier envoyé"), tr("%1\$s fichiers envoyés", n)), conn.label))
                                        finish()
                                    }.onFailure { e ->
                                        if (e !is kotlinx.coroutines.CancellationException) { send.error = Remotes.describe(e); target = null }
                                    }
                                }
                            }
                        } else {
                            Column(Modifier.padding(horizontal = 20.dp)) {
                                Text(tr("Envoi vers « %1\$s »…", target), style = KType.title, color = k.ink)
                                SendProgress(send) { send.job?.cancel(); finish() }
                            }
                        }
                        send.error?.let { Text(tr("Envoi impossible : %1\$s", it), style = KType.label, color = k.dangerInk, modifier = Modifier.padding(20.dp)) }
                    }
                }
            }
        }
    }
}
