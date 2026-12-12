package com.voicereader

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import com.voicereader.ui.AppNav

class MainActivity : ComponentActivity() {

    /**
     * Book URI handed over by another app ("Open with" / ACTION_VIEW).
     * It is Compose state so AppNav's LaunchedEffect observes arrivals from
     * onNewIntent as well as the cold-start intent; the effect consumes it
     * after the file has been imported.
     */
    val pendingOpenUri: MutableState<String?> = mutableStateOf(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        pendingOpenUri.value = viewTarget(intent)
        val app = application as VoiceReaderApp
        setContent {
            AppNav(app = app, pendingOpenUri = pendingOpenUri)
        }
    }

    /** A file opened while the app was already running lands here. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent) // getIntent() reflects the newest request
        viewTarget(intent)?.let { pendingOpenUri.value = it }
    }

    companion object {
        /**
         * The book URI of an ACTION_VIEW intent, or null for anything else
         * (launcher MAIN, SEND, …). content:// URIs often arrive with only
         * a TEMPORARY FLAG_GRANT_READ_URI_PERMISSION grant — that is enough:
         * the import copies the bytes while the grant is live and never
         * calls takePersistableUriPermission (providers reject persistable
         * requests for shared reads, which used to fail the open).
         */
        private fun viewTarget(intent: Intent?): String? {
            if (intent?.action != Intent.ACTION_VIEW) return null
            val uri = intent.data ?: return null
            return when (uri.scheme?.lowercase()) {
                "content", "file" -> uri.toString()
                else -> null
            }
        }
    }
}
