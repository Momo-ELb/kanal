package be.kanal.files

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import be.kanal.files.ui.KanalRoot
import be.kanal.files.ui.theme.KanalTheme

class MainActivity : ComponentActivity() {

    /** Onglet demandé par une notification (ex. « Transfert »), consommé par l'interface. */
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
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_TAB)?.let { requestedTab.value = it }
    }

    companion object {
        const val EXTRA_TAB = "tab"
        const val TAB_TRANSFER = "transfer"
    }
}
