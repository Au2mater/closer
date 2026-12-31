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
import app.closer.domain.say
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

@SuppressLint("BatteryLife") // The daily check depends on it. Google Play may object: docs/PLAY.md.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupContent(state: SetupState, off: Set<Access>, beeperRead: Boolean, onUse: (Access, Boolean, Boolean) -> Unit, onChanged: () -> Unit, onCalendars: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var stopping by rememberSaveable { mutableStateOf<Access?>(null) }
    var helping by rememberSaveable { mutableStateOf(false) }
    var explaining by rememberSaveable { mutableStateOf<Access?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) onChanged()
        // Once refused, Android stops asking; the switches are then only on the app's own settings page.
        if (result.values.any { !it }) helping = true
    }
    Scaffold(topBar = { TopAppBar(title = { Text(say("Access", "Adgang")) }, navigationIcon = { BackButton(onBack) }) }) { inner ->
        Column(Modifier.padding(inner).verticalScroll(rememberScrollState())) {
            // Before anything is asked for.
            Text(say("Everything stays on this phone. The app has no internet access.", "Alt bliver på telefonen. Appen har ikke adgang til internettet."), Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            /** On means that Android allows it and the user wants it. Turning it on only asks for what is missing. */
            @Composable
            fun Use(a: Access, text: String, allowed: Boolean) = SwitchLine(a.title, text, allowed && a !in off) { on ->
                if (!on) stopping = a
                else if (!allowed) explaining = a
                else onUse(a, true, false)
            }
            Use(Access.PHONE, say("When and who, never what was said", "Hvornår og med hvem, aldrig hvad I siger eller skriver"), state.phone)
            if (state.phone && state.partly && Access.PHONE !in off)
                TextButton(onClick = { explaining = Access.PHONE }, Modifier.padding(horizontal = 12.dp)) { Text(say("Allow the rest", "Giv adgang til resten")) }
            Use(Access.CHATS, say("Mostly messages you receive. For ones you send, tap Note.", "Mest beskeder du får. Tryk på Notér når du selv har skrevet."), state.chats)
            if (state.beeper != null) Use(Access.BEEPER, if (state.beeper && !beeperRead && Access.BEEPER !in off) say("Nothing could be read yet. Is Beeper signed in?", "Der kunne ikke læses noget endnu. Er du logget ind i Beeper?")
                else say("Messages you send. When and to whom, never what you wrote.", "Beskeder du sender. Hvornår og til hvem, aldrig hvad du skrev."), state.beeper)
            Use(Access.CALENDAR, say("Plan time together, and note when you met", "Planlæg tid sammen, og notér når I har set hinanden"), state.calendar)
            if (state.calendar && Access.CALENDAR !in off)
                TextButton(onClick = onCalendars, Modifier.padding(horizontal = 12.dp)) { Text(say("Choose calendars", "Vælg kalendere")) }
            // Not about data, and only Android can change it.
            SwitchLine(say("Run in background", "Kør i baggrunden"), say("Keeps reminders on time", "Så påmindelserne kommer til tiden"), state.battery) { on ->
                open(context, if (on) Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", context.packageName, null))
                    else Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
            if (!state.essentialsDone(off)) TextButton(onClick = { helping = true }, Modifier.padding(horizontal = 12.dp)) { Text(say("Blocked or greyed out?", "Er noget blokeret eller gråt?")) }
        }
    }
    // What is read and why, before Android asks. Google Play requires it, and only the button counts as a yes.
    explaining?.let { a ->
        AlertDialog(
            onDismissRequest = { explaining = null },
            title = { Text(say("Allow ${a.title}?", "Vil du give adgang til ${a.inside}?")) },
            text = { Text(a.reason, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = {
                explaining = null
                if (a in off) onUse(a, true, false)
                when (a) {
                    Access.PHONE -> ask.launch(phoneAccess.toTypedArray())
                    Access.CHATS -> open(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, MessageListener.component(context).flattenToString()))
                    Access.BEEPER -> ask.launch(arrayOf(READ_BEEPER))
                    Access.CALENDAR -> ask.launch(arrayOf(READ_CALENDAR))
                }
            }) { Text(say("Continue", "Fortsæt")) } },
            dismissButton = { TextButton(onClick = { explaining = null }) { Text(say("Not now", "Ikke nu")) } },
        )
    }
    stopping?.let { a ->
        var delete by rememberSaveable { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { stopping = null },
            title = { Text(say("Turn off ${a.title}?", "Vil du slå ${a.inside} fra?")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(say("Closer stops reading it. You can turn it on again here.", "Closer holder op med at læse det. Du kan slå det til igen her."))
                    Row(Modifier.padding(top = 12.dp).fillMaxWidth().toggleable(delete, role = Role.Checkbox) { delete = it }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(delete, null)
                        Text(when (a) {
                            Access.CALENDAR -> say("Also delete meetings and plans from it", "Slet også møder og planer derfra")
                            Access.CHATS -> say("Also delete what came from it. It cannot be read again.", "Slet også det der er hentet derfra. Det kan ikke læses igen.")
                            else -> say("Also delete what came from it", "Slet også det der er hentet derfra")
                        }, Modifier.padding(start = 12.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { stopping = null; onUse(a, false, delete) }) { Text(say("Turn off", "Slå fra")) } },
            dismissButton = { TextButton(onClick = { stopping = null }) { Text(say("Cancel", "Annuller")) } },
        )
    }
    if (helping) AlertDialog(
        onDismissRequest = { helping = false },
        title = { Text(say("Unblock access", "Fjern blokeringen")) },
        text = { Text(say("1. Open App info.\n2. Tap ⋮ at the top right, then Allow restricted settings.\n3. Under Permissions, allow what is missing.\n\nNo ⋮ menu? Try the blocked switch once first.", "1. Åbn Appinfo.\n2. Tryk på ⋮ øverst til højre og så på Tillad begrænsede indstillinger.\n3. Tryk på Tilladelser, og giv adgang til det der mangler.\n\nEr der ingen ⋮-menu? Så prøv at slå den blokerede kontakt til først.")) },
        confirmButton = { TextButton(onClick = { helping = false; open(context, appInfo(context)) }) { Text(say("Open App info", "Åbn Appinfo")) } },
        dismissButton = { TextButton(onClick = { helping = false }) { Text(say("Close", "Luk")) } },
    )
}

private val Access.title get() = when (this) {
    Access.PHONE -> say("Calls and texts", "Opkald og sms’er")
    Access.CHATS -> say("Chat apps", "Chatapps")
    Access.BEEPER -> "Beeper"
    Access.CALENDAR -> say("Calendar", "Kalender")
}

/** Within a Danish sentence. Beeper is a name. */
private val Access.inside get() = if (this == Access.BEEPER) title else title.replaceFirstChar(Char::lowercase)

private val Access.reason get() = when (this) {
    Access.PHONE -> say("Closer reads your call log and text messages to note when you were last in touch with the people you add, also when the app is closed. " +
        "It uses numbers, times, whether you called or were called, and how long a call was. It does not read what a text says.\n\n" +
        "It reads your contacts to recognise these people and show their birthdays, and shows notifications to remind you.\n\nAll of it stays on this phone.",
        "Closer læser din opkaldsliste og dine sms’er for at holde styr på hvornår du sidst var i kontakt med dem du tilføjer. Det sker også når appen er lukket. " +
        "Den bruger numre, tidspunkter, om du ringede eller blev ringet op, og hvor længe et opkald varede. Den læser ikke hvad der står i en sms.\n\n" +
        "Den læser dine kontakter for at genkende dem og vise deres fødselsdage, og viser notifikationer for at minde dig om dem.\n\nDet hele bliver på telefonen.")
    Access.CHATS -> say("Closer reads notifications from chat apps to note who wrote or called and when, also when the app is closed. " +
        "Android gives it access to all notifications. It ignores those from other apps, and does not keep what a message says.\n\nAll of it stays on this phone.",
        "Closer læser notifikationer fra chatapps for at se hvem der skrev eller ringede, og hvornår. Det sker også når appen er lukket. " +
        "Android giver den adgang til alle notifikationer. Closer ser bort fra dem der kommer fra andre apps, og gemmer ikke hvad der står i en besked.\n\nDet hele bliver på telefonen.")
    Access.BEEPER -> say("Closer reads when you wrote in Beeper and to whom, to note when you were in touch, also when the app is closed. It does not read what you wrote.\n\nAll of it stays on this phone.",
        "Closer læser hvornår du skrev i Beeper og til hvem, for at holde styr på hvornår I var i kontakt. Det sker også når appen er lukket. Den læser ikke hvad du skrev.\n\nDet hele bliver på telefonen.")
    Access.CALENDAR -> say("Closer reads titles, times and guests in your calendar to find time with the people you add, and to ask whether you met, also when the app is closed. " +
        "It does not store titles or guests, and changes nothing.\n\nAll of it stays on this phone.",
        "Closer læser titler, tidspunkter og gæster i din kalender for at finde aftaler med dem du tilføjer, og for at spørge om I så hinanden. Det sker også når appen er lukket. " +
        "Den gemmer ikke titler eller gæster og ændrer intet.\n\nDet hele bliver på telefonen.")
}
