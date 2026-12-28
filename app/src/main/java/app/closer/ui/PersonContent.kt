package app.closer.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.closer.R
import app.closer.domain.PersonState
import app.closer.domain.Channel
import app.closer.domain.Counts
import app.closer.domain.Event
import app.closer.domain.GoalMode
import app.closer.domain.Kind
import app.closer.domain.Person
import app.closer.domain.shownOccasions
import app.closer.domain.callLabel
import app.closer.domain.chatLabel
import app.closer.domain.date
import app.closer.domain.describe
import app.closer.domain.goalText
import app.closer.domain.goalTooTight
import app.closer.domain.history
import app.closer.domain.historyStart
import app.closer.domain.monthsName
import app.closer.domain.stretches
import app.closer.domain.isHello
import app.closer.domain.Often
import app.closer.domain.explain
import app.closer.domain.ladder
import app.closer.domain.often
import app.closer.domain.rung
import app.closer.domain.step
import app.closer.domain.title
import app.closer.domain.whereYouAre
import app.closer.domain.on
import app.closer.domain.plural
import app.closer.domain.relaxedDays
import app.closer.domain.Entry
import app.closer.domain.Plan
import app.closer.domain.shortDate
import app.closer.domain.every
import app.closer.notify.callIntent
import app.closer.notify.ChatWith
import app.closer.notify.chat
import app.closer.notify.possible
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private const val DAY = 86_400_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonContent(
    state: PersonState, onMessage: (ChatWith) -> Unit, warmUp: Person?, onOpen: (Long) -> Unit, onPause: (Boolean) -> Unit, onRelax: () -> Unit,
    onAnswer: (Plan, List<Long>?) -> Unit, onNotThem: (Plan) -> Unit, onPlan: () -> Unit, onFromCalendar: () -> Unit,
    onLog: (Kind, LocalDate, List<Long>) -> Unit, onDeleteEvent: (Event) -> Unit, onGoal: () -> Unit, onBack: () -> Unit,
    region: String = "", onEdit: (Person.() -> Person) -> Unit = {},
    onStay: () -> Unit = {},
) {
    val context = LocalContext.current
    val s = state.status
    val paused = state.person.paused
    val everyday = state.person.everyday
    var logging by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Event?>(null) }
    val lead = state.lead
    val phone = lead.phone
    val visits = state.person.counts == Counts.VISITS && !everyday
    // Wanting to is strongest on the day someone is added.
    val new = !everyday && !paused && state.person.goalMode != GoalMode.NONE && !state.person.isGroup && state.person.created == s.today.toEpochDay() && state.events.none { it.isHello && it.date(state.zone) == s.today }
    val invite = (s.isDue || new) && !visits && state.planned == null
    val history = remember(state) { state.history() }
    var opened by rememberSaveable { mutableStateOf<Long?>(null) }
    var asking by rememberSaveable { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var checking by rememberSaveable { mutableStateOf<String?>(null) }
    val chat = state.chat.takeIf { it.possible(context) }
    val write = chat != null && state.writeFirst
    val step = remember(state) { state.step() }
    var looking by rememberSaveable { mutableStateOf(false) }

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
                    Text(if (paused) "Paused" else if (everyday) "See every day" else if (state.unknown) "Nothing noted yet" else when (val d = s.daysSince) {
                        null -> when (state.person.counts) { Counts.ANY -> if (state.needed > 1) "Not together in the past year" else if (state.events.isNotEmpty()) "Nothing that counts in the past year" else "More than a year ago"; Counts.CALLS -> "No call in the past year"; Counts.VISITS -> "Not met in the past year" }
                        0 -> who.ifEmpty { when (state.person.counts) { Counts.ANY -> "In touch "; Counts.CALLS -> "Talked "; Counts.VISITS -> "Met " } } + "today"; else -> "$who${plural(d, "day")} ago"
                    },
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (paused) TextButton(onClick = { onPause(false) }) { Text("Resume") }
                    else AssistChip(onGoal, { Text(state.goalText()) }, Modifier.padding(top = 4.dp))
                    Spacer(Modifier.height(16.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(if (phone != null && chat != null && !paused) 16.dp else 24.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        val call = @Composable { if (phone != null) Action(R.drawable.ic_call, state.callLabel(), invite && !write) { open(context, callIntent(phone)) } }
                        if (!write) call()
                        if (chat != null) Action(R.drawable.ic_chat, state.chatLabel(), invite && (write || phone == null)) { onMessage(chat) }
                        if (write) call()
                        if (!paused) Action(R.drawable.ic_calendar, "Plan", visits && s.isDue && state.planned == null, onPlan)
                        Action(R.drawable.ic_check, if (everyday) "Made time" else "Been in touch") { logging = true }
                    }
                    // One suggestion at most.
                    if (state.toConfirm != null) Suggestion("Did you meet ${shortDate(state.toConfirm.date, s.today).let { if (it == "Today" || it == "Yesterday") it.lowercase() else "on $it" }}?") { asking = true }
                    else if (state.planned != null) Unit
                    else if (warmUp != null) Suggestion("Hard to start? Say hello to ${warmUp.name} first") { onOpen(warmUp.id) }
                    else if (goalTooTight(state.person, s)) Suggestion("Try ${every(relaxedDays(state.person.goalDays))} instead", onRelax)
                    else if (step != null) Suggestion(step.title()) { looking = true }
                    Spacer(Modifier.height(28.dp))
                }
            }
            items(state.plans.take(5), key = { it.entry.key }) { n ->
                Line(n.entry.title.ifBlank { "Planned" }, "Planned".takeIf { n.entry.title.isNotBlank() }, onClick = { checking = n.entry.key }) {
                    Text(shortDate(n.date, s.today), color = MaterialTheme.colorScheme.primary)
                }
            }
            items(state.shownOccasions(), key = { "o${it.person.id}${it.label}${it.date}" }) { o ->
                Line(if (o.person.id != state.person.id) o.title() else o.label, onClick = if (o.holiday != null && o.person.id == state.person.id) ({ choosing = true }) else null) {
                    Text(o.on(s.today), color = if (o.date == s.today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(state.members, key = { "m${it.person.id}" }) { m ->
                Line(m.person.name, onClick = { onOpen(m.person.id) }) { Text(m.since(), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (state.members.isNotEmpty() && history.isNotEmpty()) item { HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) }
            // Someone new has no ladder yet, and someone seen every day needs none.
            if (!paused && !everyday && history.isNotEmpty()) item(key = "ladder") { Line("How you keep in touch", state.whereYouAre(), onClick = { looking = true }) }
            for ((from, to, days) in history.stretches()) {
                item(key = "$to") {
                    Text(monthsName(from, to) + if (days.isNotEmpty() || everyday) "" else if (state.needed > 1) " · Nothing together" else " · Nothing noted", Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 4.dp).semantics { heading() },
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(days, key = { "${it.date}" }) { d ->
                    val only = d.events.singleOrNull()
                    Line(d.describe(), state.details(d.main), onClick = if (only == null) ({ opened = d.date.toEpochDay() }) else if (only.source == Event.MANUAL) ({ deleting = only }) else null) {
                        Text(shortDate(d.date, s.today), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if (looking) {
        /** Closes, and does what the step says. */
        fun go(to: () -> Unit): () -> Unit = { looking = false; to() }
        val next = when (step?.kind) {
            Kind.TEXT -> chat?.let { state.chatLabel() to go { onMessage(it) } }
            Kind.CALL -> phone?.let { state.callLabel() to go { open(context, callIntent(it)) } }
            Kind.MEET -> "Plan" to go(onPlan)
            else -> null
        }
        AlertDialog(
            onDismissRequest = { looking = false },
            title = { Text("You and ${state.person.name}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (kind in ladder.reversed()) Rung(state.rung(kind), state.often(kind))
                    Text("As far as Closer can see.", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall)
                    step?.explain()?.let {
                        Text(it, Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            },
            confirmButton = { if (next != null) TextButton(onClick = next.second) { Text(next.first) } else TextButton(onClick = { looking = false }) { Text("OK") } },
            dismissButton = { if (step != null) TextButton(onClick = go(onStay)) { Text("Fine as it is") } },
        )
    }
    if (choosing) HolidaysDialog(state.person, s.today, region, onEdit) { choosing = false }
    if (asking) state.toConfirm?.let { p ->
        var absent by rememberSaveable { mutableStateOf(emptyList<Long>()) }
        val present = p.with.map { it.id } - absent.toSet()
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Did you meet?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("${p.entry.title.ifBlank { "In your calendar" }}, ${shortDate(p.date, s.today)}")
                    if (p.with.size > 1) WhoWasThere(p.with, absent, Modifier.padding(top = 12.dp)) { absent = it }
                }
            },
            confirmButton = { TextButton(onClick = { asking = false; onAnswer(p, present) }, enabled = present.isNotEmpty()) { Text("We met") } },
            dismissButton = { TextButton(onClick = { asking = false; onAnswer(p, null) }) { Text("No") } },
        )
    }
    state.plans.firstOrNull { it.entry.key == checking }?.let { n ->
        AlertDialog(
            onDismissRequest = { checking = null },
            title = { Text(n.entry.title.ifBlank { "Planned" }) },
            text = { Text("${shortDate(n.date, s.today)}, from your calendar." + if (n.entry.key == state.planned?.entry?.key) " Closer won't remind you before then." else "") },
            confirmButton = { TextButton(onClick = { checking = null }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { checking = null; onNotThem(n) }) { Text("Not with ${if (state.person.isGroup) "them" else state.person.name.substringBefore(' ')}") } },
        )
    }
    // Gone once its last entry is deleted, so it does not open by itself when there is a new one.
    LaunchedEffect(history, opened) { if (history.none { (_, days) -> days.any { it.date.toEpochDay() == opened } }) opened = null }
    history.flatMap { it.second }.firstOrNull { it.date.toEpochDay() == opened }?.let { d ->
        AlertDialog(
            onDismissRequest = { opened = null },
            title = { Text(shortDate(d.date, s.today)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    // What the user noted can be deleted one by one; the rest is only counted.
                    val rows = d.events.groupBy { Triple(it.describe(), state.details(listOf(it)), it.id.takeIf { _ -> it.source == Event.MANUAL }) }
                    for ((row, same) in rows) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(row.first, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
                            row.second?.let { Text(it) }
                        }
                        if (row.third != null) IconButton(onClick = { deleting = same.first() }) { Glyph(R.drawable.ic_close, "Delete ${row.first}") }
                        // Several messages say no more than one; several calls do.
                        else if (same.size > 1 && same.first().kind == Kind.CALL) Text(plural(same.size, "time"))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { opened = null }) { Text("OK") } },
        )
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
        if (everyday) listOf(Kind.MEET to "We made time") else listOf(Kind.MEET to "We met", Kind.CALL to "We talked", Kind.TEXT to "I wrote", Kind.DO to "I did something for them"),
        state.members.map { it.person }, state.needed, state.person.everydaySince?.let(LocalDate::ofEpochDay), null, onCalendar = { logging = false; onFromCalendar() }, onDismiss = { logging = false }) { kind, date, who -> logging = false; onLog(kind, date, who.ifEmpty { listOf(state.person.id) }) }
}

/** Who, if not everyone, and through which app. */
private fun PersonState.details(events: List<Event>) = (listOfNotNull(who(events)) + events.map { it.channel }.filter { it != Channel.PHONE }.map { it.label }.filter { it.isNotEmpty() }.distinct())
    .joinToString(" · ").ifEmpty { null }

/** One rung of the ladder. The words say it all; the bar is only for the eye. */
@Composable
private fun Rung(name: String, often: Often) = Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
    val c = MaterialTheme.colorScheme
    Text(name, color = c.onSurface, style = MaterialTheme.typography.bodyLarge)
    Text(often.label.replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.bodyMedium)
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(3.dp)) {
        for (i in 1..<Often.entries.size) Box(Modifier.weight(1f).height(6.dp).background(if (i <= often.ordinal) c.primary else c.surfaceContainerHighest, CircleShape))
    }
}

@Composable
private fun Suggestion(text: String, onClick: () -> Unit) = TextButton(onClick, Modifier.padding(top = 16.dp)) { Text(text, textAlign = TextAlign.Center) }

@Composable
private fun Action(icon: Int, label: String, strong: Boolean = false, onClick: () -> Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    if (strong) FilledIconButton(onClick, Modifier.size(56.dp)) { Glyph(icon, label) }
    else FilledTonalIconButton(onClick, Modifier.size(56.dp)) { Glyph(icon, label) }
    Text(label, Modifier.padding(top = 6.dp).clearAndSetSemantics {}, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
}

/** Once, after going off to write: chat apps do not show Closer what was sent. */
@Composable
fun HelloDialog(name: String, onAnswer: (Boolean) -> Unit) = AlertDialog(
    onDismissRequest = { onAnswer(false) },
    title = { Text("Did you say hello to $name?") },
    confirmButton = { TextButton(onClick = { onAnswer(true) }) { Text("Yes") } },
    dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text("Not yet") } },
)

/** Whether there was an app for it. */
fun open(context: Context, intent: Intent): Boolean = try { context.startActivity(intent); true }
    catch (e: ActivityNotFoundException) { Toast.makeText(context, "No app on this phone can do that.", Toast.LENGTH_LONG).show(); false }

@Composable
private fun WhoWasThere(people: List<Person>, absent: List<Long>, modifier: Modifier = Modifier, onChange: (List<Long>) -> Unit) = FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    for (m in people) FilterChip(m.id !in absent, { onChange(if (m.id in absent) absent - m.id else absent + m.id) }, { Text(m.name) },
        leadingIcon = if (m.id !in absent) ({ Glyph(R.drawable.ic_check, null, Modifier.size(18.dp)) }) else null)
}

/** One tap on what happened is enough; the day is today unless changed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogDialog(today: LocalDate, choices: List<Pair<Kind, String>>, members: List<Person>, needed: Int, earliest: LocalDate?, entry: Entry?, onCalendar: (() -> Unit)?, onDismiss: () -> Unit, onLog: (Kind, LocalDate, List<Long>) -> Unit) {
    var day by rememberSaveable { mutableStateOf(today.toEpochDay()) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var absent by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    val present = members.map { it.id } - absent.toSet()
    val date = LocalDate.ofEpochDay(day)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { if (entry != null) Text(entry.title.ifBlank { "Who was there?" }) else TextButton(onClick = { picking = true }) { Text(shortDate(date, today) + " ▾", style = MaterialTheme.typography.headlineSmall) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (members.isNotEmpty()) WhoWasThere(members, absent) { absent = it }
                for ((kind, label) in choices)
                    FilledTonalButton(onClick = { onLog(kind, date, present) }, Modifier.fillMaxWidth(), enabled = members.isEmpty() || present.size >= needed) { Text(label) }
            }
        },
        confirmButton = { if (onCalendar != null) TextButton(onClick = onCalendar) { Text("From calendar") } },
    )
    if (picking) {
        // The date picker speaks UTC midnights.
        val first = maxOf(historyStart(today), earliest ?: LocalDate.MIN)
        val past = remember(today, first) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) =
                    Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().let { it in first..today }
                override fun isSelectableYear(year: Int) = year in first.year..today.year
            }
        }
        val picker = rememberDatePickerState(initialSelectedDateMillis = day * DAY, yearRange = first.year..today.year, selectableDates = past)
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = { TextButton(onClick = { picker.selectedDateMillis?.let { day = it / DAY }; picking = false }) { Text("OK") } },
        ) { DatePicker(picker) }
    }
}
