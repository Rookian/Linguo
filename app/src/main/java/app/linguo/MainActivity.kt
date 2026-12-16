package app.linguo

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import app.linguo.ui.LinguoNav
import app.linguo.ui.theme.LinguoTheme

class MainActivity : ComponentActivity() {
    /** Text shared or selected in another app, to look up. */
    private val incoming = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        incoming.value = textFrom(intent)
        val app = application as LinguoApp
        setContent {
            LinguoTheme {
                LinguoNav(app, incoming.value) { incoming.value = null }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        textFrom(intent)?.let { incoming.value = it }
    }

    private fun textFrom(intent: Intent?): String? {
        val text = when (intent?.action) {
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            else -> null
        }
        return text?.trim()?.take(80)?.takeIf { it.isNotEmpty() }
    }
}
