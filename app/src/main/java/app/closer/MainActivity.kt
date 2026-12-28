package app.closer

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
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

    override fun onResume() {
        super.onResume()
        model.refresh()
    }

    private fun openFrom(intent: Intent) {
        // Zero is the home screen.
        if (intent.hasExtra(EXTRA_PERSON)) model.opened.value = intent.getLongExtra(EXTRA_PERSON, 0)
    }
}
