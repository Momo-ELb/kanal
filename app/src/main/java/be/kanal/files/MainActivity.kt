package be.kanal.files

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import be.kanal.files.server.LinkHub
import be.kanal.files.ui.KanalRoot
import be.kanal.files.ui.theme.KanalTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    /** Onglet ou dossier demandé (notification, télécommande), consommé par l'interface. */
    val requestedTab = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestedTab.value = intent?.getStringExtra(EXTRA_TAB)
        setContent {
            KanalTheme {
                KanalRoot(requestedTab)
            }
        }
        // Télécommande depuis un appareil appairé : seulement quand Kanal est à l'écran.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                LinkHub.keys.collect { remoteKey(it) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_TAB)?.let { requestedTab.value = it }
    }

    /** Une touche de la télécommande, comme si elle venait du D-pad de la TV. */
    private fun remoteKey(key: String) {
        val code = when (key) {
            "up" -> KeyEvent.KEYCODE_DPAD_UP
            "down" -> KeyEvent.KEYCODE_DPAD_DOWN
            "left" -> KeyEvent.KEYCODE_DPAD_LEFT
            "right" -> KeyEvent.KEYCODE_DPAD_RIGHT
            "ok" -> KeyEvent.KEYCODE_DPAD_CENTER
            "back" -> { onBackPressedDispatcher.onBackPressed(); return }
            "home" -> { requestedTab.value = TAB_HOME; return }
            "files" -> { requestedTab.value = TAB_FILES; return }
            "transfer" -> { requestedTab.value = TAB_TRANSFER; return }
            else -> return
        }
        val now = SystemClock.uptimeMillis()
        dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        dispatchKeyEvent(KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0))
    }

    companion object {
        const val EXTRA_TAB = "tab"
        const val TAB_HOME = "home"
        const val TAB_FILES = "files"
        const val TAB_TRANSFER = "transfer"
        /** « open:/storage/emulated/0/Download/Kanal » : ouvrir ce dossier dans l'explorateur. */
        const val OPEN_PREFIX = "open:"
    }
}
