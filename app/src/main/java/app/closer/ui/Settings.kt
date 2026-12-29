package app.closer.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsContent(hour: Int, onHour: (Int) -> Unit, onExport: (Uri) -> Unit, onImport: (Uri) -> Unit, onSetup: () -> Unit, onBack: () -> Unit, onHolidays: () -> Unit = {}) {
    var restoring by rememberSaveable { mutableStateOf(false) }
    var privacy by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(onExport) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(onImport) }
    Scaffold(topBar = { TopAppBar(title = { Text("Settings") }, navigationIcon = { BackButton(onBack) }) }) { inner ->
        Column(Modifier.padding(inner).verticalScroll(rememberScrollState())) {
            Line("Remind me at") {
                Stepper("%02d:00".format(hour), "Earlier", "Later",
                    if (hour > 0) ({ onHour(hour - 1) }) else null, if (hour < 23) ({ onHour(hour + 1) }) else null)
            }
            Line("Holidays", "Whom to greet, and when", onClick = onHolidays)
            Line("Access", onClick = onSetup)
            Line("Back up", onClick = { export.launch("closer-backup.json") })
            Line("Restore", onClick = { restoring = true })
            Line("Privacy policy", onClick = { privacy = true })
            Text("Closer $version", Modifier.padding(horizontal = 24.dp, vertical = 16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (privacy) AlertDialog(
        onDismissRequest = { privacy = false },
        title = { Text("Privacy policy") },
        text = { Text(remember { context.assets.open("privacy.txt").bufferedReader().use { it.readText() }.trim() }, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = { privacy = false }) { Text("Close") } },
    )
    if (restoring) AlertDialog(
        onDismissRequest = { restoring = false },
        title = { Text("Restore a backup?") },
        text = { Text("It replaces everything in the app now.") },
        confirmButton = { TextButton(onClick = { restoring = false; import.launch(arrayOf("*/*")) }) { Text("Choose file") } },
        dismissButton = { TextButton(onClick = { restoring = false }) { Text("Cancel") } },
    )
}
