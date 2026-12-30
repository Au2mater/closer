package app.closer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import app.closer.notify.EXTRA_PERSON
import app.closer.ui.Closer
import app.closer.ui.CloserTheme
import app.closer.ui.MainViewModel

class MainActivity : ComponentActivity() {
    private val model: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) openFrom(intent)
        setContent { CloserTheme { Closer(model) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    // Home can stay visible across midnight or a change of time zone.
    private val dateChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            model.refreshIfNewDay()
        }
    }

    override fun onResume() {
        super.onResume()
        ContextCompat.registerReceiver(this, dateChanges, IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        model.refresh()
    }

    override fun onPause() {
        unregisterReceiver(dateChanges)
        super.onPause()
    }

    private fun openFrom(intent: Intent) {
        // Zero is the home screen.
        if (intent.hasExtra(EXTRA_PERSON)) model.opened.value = intent.getLongExtra(EXTRA_PERSON, 0)
    }
}
