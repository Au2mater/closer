package app.closer.ui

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.closer.data.READ_BEEPER
import app.closer.data.has
import app.closer.data.hasBeeper
import app.closer.domain.Access
import app.closer.notify.MessageListener

data class SetupState(val phone: Boolean, val chats: Boolean, val battery: Boolean, val contacts: Boolean = phone, val calendar: Boolean = false,
    /** Null if Beeper is not on this phone. */
    val beeper: Boolean? = null,
    /** Calls or texts can be read, but not everything that goes with them was allowed. */
    val partly: Boolean = false) {
    /** What the user turned off here is not missing. */
    fun essentialsDone(off: Set<Access>) = (phone && !partly || Access.PHONE in off) && (chats || Access.CHATS in off)
}

private val phoneAccess = listOfNotNull(READ_CONTACTS, READ_CALL_LOG, READ_SMS, POST_NOTIFICATIONS.takeIf { Build.VERSION.SDK_INT >= 33 })

fun readSetup(c: Context) = SetupState(
    phone = c.has(READ_CALL_LOG) || c.has(READ_SMS), partly = !phoneAccess.all(c::has), chats = MessageListener.enabled(c),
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
fun SetupContent(state: SetupState, off: Set<Access>, beeperRead: Boolean, onUse: (Access, Boolean, Boolean) -> Unit, onChanged: () -> Unit, onCalendars: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var stopping by rememberSaveable { mutableStateOf<Access?>(null) }
    var helping by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) onChanged()
        // Once refused, Android stops asking; the switches are then only on the app's own settings page.
        if (result.values.any { !it }) helping = true
    }
    Scaffold(topBar = { TopAppBar(title = { Text("Access") }, navigationIcon = { BackButton(onBack) }) }) { inner ->
        Column(Modifier.padding(inner).verticalScroll(rememberScrollState())) {
            // Before anything is asked for.
            Text("Everything stays on this phone. The app has no internet access.", Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            /** On means that Android allows it and the user wants it. Turning it on only asks for what is missing. */
            @Composable
            fun Use(a: Access, text: String, allowed: Boolean, allow: () -> Unit) = SwitchLine(a.title, text, allowed && a !in off) { on ->
                if (!on) stopping = a
                else { if (a in off) onUse(a, true, false); if (!allowed) allow() }
            }
            Use(Access.PHONE, "When and who, never what was said", state.phone) { ask.launch(phoneAccess.toTypedArray()) }
            if (state.phone && state.partly && Access.PHONE !in off)
                TextButton(onClick = { ask.launch(phoneAccess.toTypedArray()) }, Modifier.padding(horizontal = 12.dp)) { Text("Allow the rest") }
            Use(Access.CHATS, "Mostly messages you receive. For ones you send, tap Been in touch.", state.chats) {
                open(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, MessageListener.component(context).flattenToString()))
            }
            if (state.beeper != null) Use(Access.BEEPER, if (state.beeper && !beeperRead && Access.BEEPER !in off) "Nothing could be read yet. Is Beeper signed in?"
                else "Messages you send. When and to whom, never what you wrote.", state.beeper) { ask.launch(arrayOf(READ_BEEPER)) }
            Use(Access.CALENDAR, "Plan time together, and note when you met", state.calendar) { ask.launch(arrayOf(READ_CALENDAR)) }
            if (state.calendar && Access.CALENDAR !in off)
                TextButton(onClick = onCalendars, Modifier.padding(horizontal = 12.dp)) { Text("Choose calendars") }
            // Not about data, and only Android can change it.
            SwitchLine("Run in background", "Keeps reminders on time", state.battery) { on ->
                open(context, if (on) Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", context.packageName, null))
                    else Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
            if (!state.essentialsDone(off)) TextButton(onClick = { helping = true }, Modifier.padding(horizontal = 12.dp)) { Text("Blocked or greyed out?") }
        }
    }
    stopping?.let { a ->
        var delete by rememberSaveable { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { stopping = null },
            title = { Text("Turn off ${a.title}?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Closer stops reading it. You can turn it on again here.")
                    Row(Modifier.padding(top = 12.dp).fillMaxWidth().toggleable(delete, role = Role.Checkbox) { delete = it }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(delete, null)
                        Text(when (a) {
                            Access.CALENDAR -> "Also delete meetings and plans from it"
                            Access.CHATS -> "Also delete what came from it. It cannot be read again."
                            else -> "Also delete what came from it"
                        }, Modifier.padding(start = 12.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { stopping = null; onUse(a, false, delete) }) { Text("Turn off") } },
            dismissButton = { TextButton(onClick = { stopping = null }) { Text("Cancel") } },
        )
    }
    if (helping) AlertDialog(
        onDismissRequest = { helping = false },
        title = { Text("Unblock access") },
        text = { Text("1. Open App info.\n2. Tap ⋮ at the top right, then Allow restricted settings.\n3. Under Permissions, allow what is missing.\n\nNo ⋮ menu? Try the blocked switch once first.") },
        confirmButton = { TextButton(onClick = { helping = false; open(context, appInfo(context)) }) { Text("Open App info") } },
        dismissButton = { TextButton(onClick = { helping = false }) { Text("Close") } },
    )
}

private val Access.title get() = when (this) {
    Access.PHONE -> "Calls and texts"
    Access.CHATS -> "Chat apps"
    Access.BEEPER -> "Beeper"
    Access.CALENDAR -> "Calendar"
}
