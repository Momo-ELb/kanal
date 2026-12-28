package be.elbejjati.filezz.app

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.fragment.app.FragmentActivity
import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import be.elbejjati.filezz.app.server.LinkHub
import be.elbejjati.filezz.app.ui.FilezzRoot
import be.elbejjati.filezz.app.ui.theme.FilezzTheme
import kotlinx.coroutines.launch

/** [FragmentActivity] : nécessaire à la demande d'empreinte (BiometricPrompt) du coffre. */
class MainActivity : FragmentActivity() {

    /** Onglet ou dossier demandé (notification, télécommande), consommé par l'interface. */
    val requestedTab = mutableStateOf<String?>(null)

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(be.elbejjati.filezz.app.util.AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestedTab.value = intent?.getStringExtra(EXTRA_TAB)
        setContent {
            FilezzTheme {
                FilezzRoot(requestedTab)
            }
        }
        // Coffre ouvert : pas de capture d'écran, et l'aperçu des apps récentes reste masqué.
        lifecycleScope.launch {
            be.elbejjati.filezz.app.data.VaultSession.store.collect { open ->
                if (open != null) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
        // Télécommande depuis un appareil appairé : seulement quand Filezz est à l'écran.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                LinkHub.keys.collect { remoteKey(it) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        be.elbejjati.filezz.app.data.VaultSession.onForeground()
        LinkHub.visible = true
    }

    override fun onStop() {
        super.onStop()
        LinkHub.visible = false
        // Le coffre se referme une minute après que Filezz passe en arrière-plan (pas lors d'une rotation).
        if (!isChangingConfigurations) be.elbejjati.filezz.app.data.VaultSession.onBackground(this)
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
        /** « open:/storage/emulated/0/Download/Filezz » : ouvrir ce dossier dans l'explorateur. */
        const val OPEN_PREFIX = "open:"
    }
}
