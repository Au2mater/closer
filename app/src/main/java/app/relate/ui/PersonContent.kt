package app.relate.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.relate.R
import app.relate.domain.PersonState
import app.relate.domain.Channel
import app.relate.domain.Counts
import app.relate.domain.Event
import app.relate.domain.Kind
import app.relate.domain.Person
import app.relate.domain.callLabel
import app.relate.domain.date
import app.relate.domain.describe
import app.relate.domain.goalText
import app.relate.domain.goalTooTight
import app.relate.domain.plural
import app.relate.domain.relaxedDays
import app.relate.domain.every
import app.relate.notify.callIntent
import app.relate.notify.textIntent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private const val DAY = 86_400_000L

fun shortDate(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "d MMM" else "d MMM yyyy"))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonContent(
    state: PersonState, warmUp: Person?, onOpen: (Long) -> Unit, onPause: (Boolean) -> Unit, onRelax: () -> Unit,
    onLog: (Kind, LocalDate, List<Long>) -> Unit, onDeleteEvent: (Event) -> Unit, onGoal: () -> Unit, onBack: () -> Unit,
) {
    val context = LocalContext.current
    val s = state.status
    val paused = state.person.paused
    val everyday = state.person.everyday
    var logging by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Event?>(null) }
    val lead = state.lead
    val lastChat = lead.events.firstOrNull { it.kind == Kind.TEXT && it.channel != Channel.ANY }?.channel
    val phone = lead.phone
    val invite = s.isDue && state.person.counts != Counts.VISITS
    val message = lastChat?.let { chatApp(context, it) } ?: phone?.let(::textIntent)

    Scaffold(topBar = { TopAppBar(title = {}, navigationIcon = { BackButton(onBack) }, actions = {
        if (!paused) IconButton(onClick = { onPause(true) }) { Glyph(R.drawable.ic_pause, "Pause") }
        IconButton(onClick = onGoal) { Glyph(R.drawable.ic_edit, "Edit") }
    }) }) { inner ->
        LazyColumn(Modifier.padding(inner).fillMaxWidth()) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    RingAvatar(state, 144.dp)
                    Spacer(Modifier.height(20.dp))
                    Text(state.person.name, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                    // "They wrote" stays true even when a reply in a chat app went unseen.
                    val who = if (s.theyWroteLast) "They wrote " else ""
                    Text(if (paused) "Paused" else if (everyday) "Everyday" else when (val d = s.daysSince) {
                        null -> when (state.person.counts) { Counts.ANY -> "No contact yet"; Counts.CALLS -> "No call yet"; Counts.VISITS -> "No visit yet" }
                        0 -> who.ifEmpty { when (state.person.counts) { Counts.ANY -> "In touch "; Counts.CALLS -> "Talked "; Counts.VISITS -> "Met " } } + "today"; else -> "$who${plural(d, "day")} ago"
                    },
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (paused) TextButton(onClick = { onPause(false) }) { Text("Resume") }
                    else AssistChip(onGoal, { Text(state.goalText()) }, Modifier.padding(top = 4.dp))
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        if (phone != null) Action(R.drawable.ic_call, state.callLabel(), invite) { open(context, callIntent(phone)) }
                        if (message != null) Action(R.drawable.ic_chat, "Message", invite && phone == null) { open(context, message) }
                        Action(R.drawable.ic_check, if (everyday) "Made time" else "Caught up") { logging = true }
                    }
                    // One suggestion at most.
                    if (warmUp != null) Suggestion("Hard to start? Say hello to ${warmUp.name} first") { onOpen(warmUp.id) }
                    else if (goalTooTight(state.person, s)) Suggestion("Try ${every(relaxedDays(state.person.goalDays))} instead", onRelax)
                    Spacer(Modifier.height(28.dp))
                }
            }
            items(state.members, key = { "m${it.person.id}" }) { m ->
                Line(m.person.name, onClick = { onOpen(m.person.id) }) { Text(m.since(), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (state.members.isNotEmpty() && state.events.isNotEmpty()) item { HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) }
            items(state.events.take(100), key = { it.id }) { e ->
                Line(e.describe(), listOfNotNull(state.who(e), e.channel.label.takeIf { it.isNotEmpty() && e.channel != Channel.PHONE }).joinToString(" · ").ifEmpty { null },
                    onClick = if (e.source == Event.MANUAL) ({ deleting = e }) else null) {
                    Text(shortDate(e.date(state.zone), s.today), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    deleting?.let { e ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this entry?") },
            text = { Text("${e.describe()}, ${shortDate(e.date(state.zone), s.today)}") },
            confirmButton = { TextButton(onClick = { deleting = null; onDeleteEvent(e) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
    if (logging) LogDialog(s.today,
        if (everyday) listOf(Kind.MEET to "We made time") else if (state.person.isGroup && !state.person.oneForAll) listOf(Kind.MEET to "We met") else listOf(Kind.MEET to "We met", Kind.CALL to "We talked", Kind.TEXT to "I wrote"),
        state.members.map { it.person }, if (state.members.isEmpty()) 0 else if (state.person.oneForAll || everyday) 1 else 2, state.person.everydaySince?.let(LocalDate::ofEpochDay), onDismiss = { logging = false }) { kind, date, who -> logging = false; onLog(kind, date, who.ifEmpty { listOf(state.person.id) }) }
}

@Composable
private fun Suggestion(text: String, onClick: () -> Unit) = TextButton(onClick, Modifier.padding(top = 16.dp)) { Text(text, textAlign = TextAlign.Center) }

@Composable
private fun Action(icon: Int, label: String, strong: Boolean = false, onClick: () -> Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    if (strong) FilledIconButton(onClick, Modifier.size(56.dp)) { Glyph(icon, label) }
    else FilledTonalIconButton(onClick, Modifier.size(56.dp)) { Glyph(icon, label) }
    Text(label, Modifier.padding(top = 6.dp).clearAndSetSemantics {}, style = MaterialTheme.typography.labelMedium)
}

private fun chatApp(context: Context, channel: Channel): Intent? =
    if (channel == Channel.SMS) null else channel.packages.firstNotNullOfOrNull { context.packageManager.getLaunchIntentForPackage(it) }

fun open(context: Context, intent: Intent) = try { context.startActivity(intent) }
    catch (e: ActivityNotFoundException) { Toast.makeText(context, "No app on this phone can do that.", Toast.LENGTH_LONG).show() }

/** One tap on what happened is enough; the day is today unless changed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogDialog(today: LocalDate, choices: List<Pair<Kind, String>>, members: List<Person>, needed: Int, earliest: LocalDate?, onDismiss: () -> Unit, onLog: (Kind, LocalDate, List<Long>) -> Unit) {
    var day by rememberSaveable { mutableStateOf(today.toEpochDay()) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var absent by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    val present = members.map { it.id } - absent.toSet()
    val date = LocalDate.ofEpochDay(day)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { TextButton(onClick = { picking = true }) { Text(shortDate(date, today) + " ▾", style = MaterialTheme.typography.headlineSmall) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (members.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (m in members) FilterChip(m.id in present, { absent = if (m.id in absent) absent - m.id else absent + m.id }, { Text(m.name) },
                        leadingIcon = if (m.id in present) ({ Glyph(R.drawable.ic_check, null, Modifier.size(18.dp)) }) else null)
                }
                for ((kind, label) in choices)
                    FilledTonalButton(onClick = { onLog(kind, date, present) }, Modifier.fillMaxWidth(), enabled = present.size >= needed) { Text(label) }
            }
        },
        confirmButton = {},
    )
    if (picking) {
        // The date picker speaks UTC midnights.
        val past = remember(today) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) =
                    Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().let { !it.isAfter(today) && (earliest == null || !it.isBefore(earliest)) }
            }
        }
        val picker = rememberDatePickerState(initialSelectedDateMillis = day * DAY, selectableDates = past)
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = { TextButton(onClick = { picker.selectedDateMillis?.let { day = it / DAY }; picking = false }) { Text("OK") } },
        ) { DatePicker(picker) }
    }
}
