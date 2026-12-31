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
import app.closer.domain.say

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsContent(hour: Int, onHour: (Int) -> Unit, onExport: (Uri) -> Unit, onImport: (Uri) -> Unit, onSetup: () -> Unit, onBack: () -> Unit, onHolidays: () -> Unit = {}) {
    var restoring by rememberSaveable { mutableStateOf(false) }
    var privacy by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(onExport) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(onImport) }
    Scaffold(topBar = { TopAppBar(title = { Text(say("Settings", "Indstillinger")) }, navigationIcon = { BackButton(onBack) }) }) { inner ->
        Column(Modifier.padding(inner).verticalScroll(rememberScrollState())) {
            Line(say("Remind me at", "Påmindelser kl.")) {
                Stepper("%02d:00".format(hour), say("Earlier", "Tidligere"), say("Later", "Senere"),
                    if (hour > 0) ({ onHour(hour - 1) }) else null, if (hour < 23) ({ onHour(hour + 1) }) else null)
            }
            Line(say("Holidays", "Højtider"), say("Whom to greet, and when", "Hvem du vil sige hej til, og hvornår"), onClick = onHolidays)
            Line(say("Access", "Adgang"), onClick = onSetup)
            Line(say("Back up", "Sikkerhedskopiér"), onClick = { export.launch("closer-backup.json") })
            Line(say("Restore", "Gendan"), onClick = { restoring = true })
            Line(say("Privacy policy", "Privatlivspolitik"), onClick = { privacy = true })
            Text("Closer $version", Modifier.padding(horizontal = 24.dp, vertical = 16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (privacy) AlertDialog(
        onDismissRequest = { privacy = false },
        title = { Text(say("Privacy policy", "Privatlivspolitik")) },
        text = { Text(remember { context.assets.open(say("privacy.txt", "privacy-da.txt")).bufferedReader().use { it.readText() }.trim() }, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = { privacy = false }) { Text(say("Close", "Luk")) } },
    )
    if (restoring) AlertDialog(
        onDismissRequest = { restoring = false },
        title = { Text(say("Restore a backup?", "Vil du gendanne en sikkerhedskopi?")) },
        text = { Text(say("It replaces everything in the app now.", "Den erstatter alt det der er i appen nu.")) },
        confirmButton = { TextButton(onClick = { restoring = false; import.launch(arrayOf("*/*")) }) { Text(say("Choose file", "Vælg fil")) } },
        dismissButton = { TextButton(onClick = { restoring = false }) { Text(say("Cancel", "Annuller")) } },
    )
}
