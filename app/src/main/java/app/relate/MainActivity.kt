package app.relate

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.relate.notify.EXTRA_PERSON
import app.relate.ui.Relate
import app.relate.ui.RelateTheme
import app.relate.ui.MainViewModel

class MainActivity : ComponentActivity() {
    private val model: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) openFrom(intent)
        setContent { RelateTheme { Relate(model) } }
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
        val id = intent.getLongExtra(EXTRA_PERSON, 0)
        if (id != 0L) model.opened.value = id
    }
}
