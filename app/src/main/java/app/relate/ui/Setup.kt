package app.relate.ui

import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.READ_CALENDAR
import android.Manifest.permission.READ_CALL_LOG
import android.Manifest.permission.READ_CONTACTS
import android.Manifest.permission.READ_SMS
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.relate.R
import app.relate.data.READ_BEEPER
import app.relate.data.has
import app.relate.data.hasBeeper
import app.relate.notify.MessageListener

data class SetupState(val phone: Boolean, val chats: Boolean, val battery: Boolean, val contacts: Boolean = phone, val calendar: Boolean = false,
    /** Null if Beeper is not on this phone. */
    val beeper: Boolean? = null) {
    val essentialsDone get() = phone && chats
}

private val phoneAccess = listOfNotNull(READ_CONTACTS, READ_CALL_LOG, READ_SMS, POST_NOTIFICATIONS.takeIf { Build.VERSION.SDK_INT >= 33 })

fun readSetup(c: Context) = SetupState(
    phone = phoneAccess.all(c::has), chats = MessageListener.enabled(c),
    contacts = c.has(READ_CONTACTS), calendar = c.has(READ_CALENDAR), beeper = if (c.hasBeeper()) c.has(READ_BEEPER) else null,
    battery = c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName),
)

/** Read again every time the user comes back, since most of this changes in the phone's settings. */
@Composable
fun rememberSetup(): SetupState {
    val context = LocalContext.current
    var state by remember { mutableStateOf(readSetup(context)) }
    LifecycleResumeEffect(Unit) { state = readSetup(context); onPauseOrDispose {} }
    return state
}

private fun appInfo(c: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", c.packageName, null))

@SuppressLint("BatteryLife") // Installed by hand, not from Play, and the daily check depends on it.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupContent(state: SetupState, beeperRead: Boolean, onChanged: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var helping by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) onChanged()
        // Once refused, Android stops asking; the switches are then only on the app's own settings page.
        if (result.values.any { !it }) helping = true
    }
    Scaffold(topBar = { TopAppBar(title = { Text("Access") }, navigationIcon = { BackButton(onBack) }) }) { inner ->
        Column(Modifier.padding(inner).verticalScroll(rememberScrollState())) {
            Step("Calls and texts", "When and who, never what was said", state.phone) { ask.launch(phoneAccess.toTypedArray()) }
            Step("Chat apps", "Mostly messages you receive. For ones you send, tap Caught up.", state.chats) {
                open(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, MessageListener.component(context).flattenToString()))
            }
            if (state.beeper != null) Step("Beeper", if (state.beeper && !beeperRead) "Allowed, but nothing could be read yet. Is Beeper signed in?"
                else "Messages you send. When and to whom, never what you wrote.", state.beeper) { ask.launch(arrayOf(READ_BEEPER)) }
            Step("Calendar", "Plan time together, and note when you met", state.calendar) { ask.launch(arrayOf(READ_CALENDAR)) }
            Step("Run in background", "Keeps reminders on time", state.battery) {
                open(context, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", context.packageName, null)))
            }
            if (!state.essentialsDone) TextButton(onClick = { helping = true }, Modifier.padding(horizontal = 12.dp)) { Text("Blocked or greyed out?") }
            Text("Everything stays on this phone. The app has no internet access.", Modifier.padding(24.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (helping) AlertDialog(
        onDismissRequest = { helping = false },
        title = { Text("Unblock access") },
        text = { Text("1. Open App info.\n2. Tap ⋮ at the top right, then Allow restricted settings.\n3. Under Permissions, allow what is missing.\n\nNo ⋮ menu? Try the blocked switch once first.") },
        confirmButton = { TextButton(onClick = { helping = false; open(context, appInfo(context)) }) { Text("Open App info") } },
        dismissButton = { TextButton(onClick = { helping = false }) { Text("Close") } },
    )
}

@Composable
private fun Step(title: String, text: String, done: Boolean, onAllow: () -> Unit) = Line(title, text) {
    if (done) Glyph(R.drawable.ic_check, "Allowed") else FilledTonalButton(onClick = onAllow, Modifier.padding(start = 12.dp)) { Text("Allow") }
}
