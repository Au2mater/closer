package app.closer.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.closer.R
import app.closer.domain.askedAbout
import app.closer.domain.PersonState
import app.closer.domain.Ring
import app.closer.domain.ring
import app.closer.domain.ringDescription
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
import app.closer.domain.belowHighest
import app.closer.domain.history
import app.closer.domain.historyStart
import app.closer.domain.monthsName
import app.closer.domain.stretches
import app.closer.domain.isHello
import app.closer.domain.lastTime
import app.closer.domain.explain
import app.closer.domain.withVia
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
    onAnswer: (Plan, List<Long>?, Kind) -> Unit, onNotThem: (Plan) -> Unit, onPlan: () -> Unit, onFromCalendar: () -> Unit,
    onLog: (Kind, LocalDate, List<Long>) -> Unit, onDeleteEvent: (Event) -> Unit, onGoal: () -> Unit, onBack: () -> Unit,
    region: String = "", onEdit: (Person.() -> Person) -> Unit = {},
    onStay: () -> Unit = {}, onAfar: () -> Unit = {}, explainRing: Boolean = false,
    /** Who may have been there as well. */ alongside: List<PersonState> = emptyList(), /** Went off to call. */ onCalled: () -> Unit = {},
    onNote: (Event, String) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val s = state.status
    val paused = state.person.paused
    val everyday = state.person.everyday
    var logging by rememberSaveable { mutableStateOf(false) }
    var did by rememberSaveable { mutableStateOf(false) }
    /** One answer is enough: nothing else is suggested in its place while the page is open. */
    var answered by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Event?>(null) }
    /** Something done for them, opened to say what. */
    var describing by rememberSaveable { mutableStateOf<Long?>(null) }
    val recipient = state.reach
    val phone = recipient.phone
    val through = state.person.through
    val visits = state.person.counting == Counts.VISITS && !everyday
    // Wanting to is strongest on the day someone is added.
    val new = !everyday && !paused && state.person.goalMode != GoalMode.NONE && !state.person.isGroup && state.person.created == s.today.toEpochDay() && state.events.none { it.isHello && it.date(state.zone) == s.today }
    val openRing = state.ring() == Ring.OPEN
    val invite = !visits && (openRing || new && !s.isDue && state.planned == null && state.toConfirm == null)
    val history = remember(state) { state.history() }
    val below = remember(history) { history.belowHighest() }
    // Only what is added while the page is open grows into place, once.
    val shown = remember(state.person.id) { below.keys.toMutableSet() }
    var opened by rememberSaveable { mutableStateOf<Long?>(null) }
    var asking by rememberSaveable { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var checking by rememberSaveable { mutableStateOf<String?>(null) }
    val chat = state.chat.takeIf { it.possible(context) }
    val write = chat != null && state.writeFirst
    val step = remember(state) { state.step() }

    Scaffold(topBar = { TopAppBar(title = {}, navigationIcon = { BackButton(onBack) }, actions = {
        if (!paused) IconButton(onClick = { onPause(true) }) { Glyph(R.drawable.ic_pause, "Pause") }
        IconButton(onClick = onGoal) { Glyph(R.drawable.ic_edit, "Edit") }
    }) }) { inner ->
        LazyColumn(Modifier.padding(inner).fillMaxWidth()) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    RingAvatar(state, 144.dp)
                    Spacer(Modifier.height(20.dp))
                    Text(state.person.name, Modifier.semantics {
                        if (!everyday) state.ringDescription()?.let { stateDescription = it }
                    }, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                    Text(if (paused) "Paused" else if (everyday) "See every day" else if (state.unknown) "Nothing noted yet" else s.daysSince?.let(state::lastTime)
                        ?: when (state.person.counting) { Counts.ANY -> if (state.needed > 1) "Not together in the past year" else if (state.events.isNotEmpty()) "Nothing that counts in the past year" else "More than a year ago"; Counts.CALLS -> "No call in the past year"; Counts.VISITS -> "Not met in the past year" },
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    if (paused) TextButton(onClick = { onPause(false) }) { Text("Resume") }
                    else AssistChip(onGoal, { Text(state.goalText() + (if (state.person.apart && state.listed) " · from afar" else ""), textAlign = TextAlign.Center) }, Modifier.padding(top = 4.dp))
                    if (state.via != null || state.person.isGroup && (chat != null || phone != null)) {
                        Text("Contact via ${recipient.person.name.substringBefore(' ')}", Modifier.padding(top = 4.dp),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    }
                    Spacer(Modifier.height(16.dp))
                    ProfileActions(buildList {
                        if (chat != null) add(ProfileAction(R.drawable.ic_chat, "Message", state.chatLabel(), invite && (write || phone == null)) { onMessage(chat) })
                        if (phone != null) add(ProfileAction(R.drawable.ic_call, "Call", state.callLabel(), invite && !write) { if (open(context, callIntent(phone))) onCalled() })
                        if (!paused) add(ProfileAction(R.drawable.ic_calendar, "Plan", strong = visits && openRing, onClick = onPlan))
                        add(ProfileAction(R.drawable.ic_check, "Note", "Note something") { logging = true })
                    })
                    if (explainRing && s.due != null) Text("The ring closes after contact that counts toward your goal. It opens when it’s time again.", Modifier.padding(top = 24.dp),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    // One suggestion at most.
                    if (state.toConfirm != null) Suggestion(state.person.askedAbout(day = shortDate(state.toConfirm.date, s.today).let { if (it == "Today" || it == "Yesterday") it.lowercase() else "on $it" })) {
                        TextButton({ asking = true }) { Text("Answer") }
                    }
                    else if (state.planned != null) Unit
                    else if (warmUp != null) Suggestion("Hard to start?", "Saying hello to ${warmUp.name} first can make it easier.") { TextButton({ onOpen(warmUp.id) }) { Text("Go to ${warmUp.name}") } }
                    else if (goalTooTight(state.person, s)) Suggestion("Is ${every(state.person.goalDays)} too often?") { TextButton(onRelax) { Text("Try ${every(relaxedDays(state.person.goalDays))}") } }
                    else if (step != null && !answered) Suggestion(step.title(through), state.explain(step)) {
                        if (step.kind == Kind.MEET) TextButton({ answered = true; onAfar() }) { Text("Not meeting up") }
                        else TextButton(onStay) { Text("Fine as it is") }
                        when (step.kind) {
                            Kind.TEXT -> if (chat != null) TextButton({ onMessage(chat) }) { Text(state.chatLabel()) }
                            Kind.CALL -> if (phone != null) TextButton({ open(context, callIntent(phone)) }) { Text(state.callLabel()) }
                            Kind.MEET -> TextButton(onPlan) { Text("Plan") }
                            Kind.DO -> if (through) TextButton(onPlan) { Text("Plan") } else TextButton({ did = true }) { Text("I did") }
                        }
                    }
                    Spacer(Modifier.height(28.dp))
                }
            }
            val upcoming = buildList {
                for (n in state.plans.take(5)) add(Upcoming(n.date, n.entry.key) {
                    Line(n.entry.title.ifBlank { "Planned" }, "Planned".takeIf { n.entry.title.isNotBlank() }, onClick = { checking = n.entry.key }) {
                        Text(shortDate(n.date, s.today), color = MaterialTheme.colorScheme.primary)
                    }
                })
                for (o in state.shownOccasions()) add(Upcoming(o.date, "o${o.person.id}${o.label}${o.date}") {
                    Line(if (o.person.id != state.person.id) o.title() else o.label, onClick = if (o.holiday != null && o.person.id == state.person.id) ({ choosing = true }) else null) {
                        Text(o.on(s.today), color = if (o.date == s.today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                })
            }
            if (upcoming.isNotEmpty()) item { SectionTitle("Upcoming") }
            items(upcoming.sortedBy { it.date }, key = { it.key }) { it.content() }
            if (state.members.isNotEmpty()) item { SectionTitle("People", separated = upcoming.isNotEmpty()) }
            items(state.members, key = { "m${it.person.id}" }) { m ->
                Line(m.person.name, onClick = { onOpen(m.person.id) }) { Text(m.since(), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (state.members.isNotEmpty() && history.isNotEmpty()) item { HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) }
            // Someone new has no ladder yet, and someone seen every day needs none.
            if (!paused && !everyday && history.isNotEmpty()) item(key = "ladder") { Line("How you keep in touch", state.whereYouAre().replaceFirstChar(Char::uppercase)) }
            for ((from, to, days) in history.stretches()) {
                item(key = "$to") {
                    Text(monthsName(from, to) + if (days.isNotEmpty() || everyday) "" else if (state.needed > 1) " · Nothing together" else " · Nothing noted", Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 4.dp).semantics { heading() },
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(days, key = { "${it.date}" }) { d ->
                    val only = d.events.singleOrNull()
                    Line(d.describe(through), state.details(d.main), onClick = if (only == null) ({ opened = d.date.toEpochDay() }) else if (only.source == Event.MANUAL) ({ if (only.kind == Kind.DO) describing = only.id else deleting = only }) else null,
                        titleModifier = Modifier.pebble(state.person.id * 1_000_003 + d.date.toEpochDay(), below[d.date] ?: 0, d.date !in shown) { shown += d.date }) {
                        Text(shortDate(d.date, s.today), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if (choosing) HolidaysDialog(state.person, s.today, region, onEdit) { choosing = false }
    if (asking) state.toConfirm?.let { p ->
        var absent by rememberSaveable { mutableStateOf(emptyList<Long>()) }
        val present = p.with.map { it.id } - absent.toSet()
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(state.person.askedAbout()) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("${p.entry.title.ifBlank { "In your calendar" }}, ${shortDate(p.date, s.today)}")
                    if (p.with.size > 1) WhoWasThere(p.with, absent, Modifier.padding(top = 12.dp)) { absent = it }
                }
            },
            confirmButton = {
                if (state.person.apart) TextButton(onClick = { asking = false; onAnswer(p, present, Kind.CALL) }, enabled = present.isNotEmpty()) { Text("We talked") }
                TextButton(onClick = { asking = false; onAnswer(p, present, Kind.MEET) }, enabled = present.isNotEmpty()) { Text("We met") }
            },
            dismissButton = { TextButton(onClick = { asking = false; onAnswer(p, null, Kind.MEET) }) { Text("No") } },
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
                    val rows = d.events.groupBy { Triple(it.describe(through), state.details(listOf(it)), it.id.takeIf { _ -> it.source == Event.MANUAL }) }
                    for ((row, same) in rows) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        val e = same.first()
                        Column(Modifier.weight(1f).then(if (row.third != null && e.kind == Kind.DO) Modifier.clickable(onClickLabel = "Say what it was") { describing = e.id } else Modifier).heightIn(min = 48.dp), Arrangement.Center) {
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
            text = { Text("${e.describe(through)}, ${shortDate(e.date(state.zone), s.today)}") },
            confirmButton = { TextButton(onClick = { deleting = null; onDeleteEvent(e) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
    state.events.firstOrNull { it.id == describing && it.kind == Kind.DO }?.let { e ->
        NoteDialog(e.copy(note = null).describe(through), shortDate(e.date(state.zone), s.today), e.note, onSave = { describing = null; onNote(e, it) }, onDismiss = { describing = null },
            onDelete = { describing = null; deleting = e })
    }
    // All the same to Closer. Which one it was can be said afterwards.
    val examples = if (through) null else if (state.person.apart) "A letter, a parcel, a gift" else "A meal, a helping hand, a gift"
    if (did) LogDialog(s.today, listOf(Kind.DO to "I did something for them"), state.members.map { it.person }, state.needed, null, null, onCalendar = null, onDismiss = { did = false }, examples = examples) { kind, date, who ->
        did = false; onLog(kind, date, who.ifEmpty { listOf(state.person.id) }) }
    if (logging) LogDialog(s.today,
        if (everyday) listOf(Kind.MEET to "We made time", Kind.DO to if (through) "We did something, just us" else "I did something for them")
        else if (through) listOf(Kind.DO to "We did something, just us", Kind.MEET to "We met", Kind.CALL to "We talked", Kind.TEXT to "I sent something")
        else listOf(Kind.DO to "I did something for them", Kind.MEET to "We met", Kind.CALL to "We talked", Kind.TEXT to "I wrote"),
        state.members.map { it.person }, state.needed, state.person.everydaySince?.let(LocalDate::ofEpochDay), null, onCalendar = { logging = false; onFromCalendar() }, onDismiss = { logging = false }, self = state.person.id, alongside = alongside, examples = examples) { kind, date, who -> logging = false; onLog(kind, date, who.ifEmpty { listOf(state.person.id) }) }
}

/** Who, if not everyone, and through which app. */
private fun PersonState.details(events: List<Event>) = (listOfNotNull(who(events), withVia(events)) + events.map { it.channel }.filter { it != Channel.PHONE }.map { it.label }.filter { it.isNotEmpty() }.distinct())
    .joinToString(" · ").ifEmpty { null }

/** Set apart from the rest of the page, and soft: something to consider, with its answers right there. */
@Composable
private fun Suggestion(title: String, text: String? = null, answers: @Composable () -> Unit) =
    Surface(Modifier.fillMaxWidth().padding(top = 24.dp), RoundedCornerShape(20.dp), MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (text != null) Text(text, Modifier.padding(top = 4.dp, end = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.End) { answers() }
        }
    }

private class Upcoming(val date: LocalDate, val key: String, val content: @Composable () -> Unit)

@Composable
private fun SectionTitle(title: String, separated: Boolean = false) {
    Text(title, Modifier.padding(horizontal = 24.dp).padding(top = if (separated) 16.dp else 0.dp).semantics { heading() },
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private class ProfileAction(val icon: Int, val label: String, val description: String = label, val strong: Boolean = false, val onClick: () -> Unit)

@Composable
private fun ProfileActions(actions: List<ProfileAction>) {
    val style = MaterialTheme.typography.labelMedium
    val measurer = rememberTextMeasurer()
    val widest = actions.maxOf { measurer.measure(it.label, style, maxLines = 1).size.width }
    val cell = with(LocalDensity.current) { maxOf(52.dp, widest.toDp()) } + 8.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Keep four actions together or split into pairs. A short last row stays centred.
        val columns = when {
            maxWidth >= cell * actions.size -> actions.size
            maxWidth >= cell * 2 -> 2
            else -> 1
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (row in actions.chunked(columns)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    for (action in row) Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (action.strong) FilledIconButton(action.onClick, Modifier.size(52.dp)) { Glyph(action.icon, action.description) }
                        else FilledTonalIconButton(action.onClick, Modifier.size(52.dp)) { Glyph(action.icon, action.description) }
                        Text(action.label, Modifier.padding(top = 6.dp).clearAndSetSemantics {}, textAlign = TextAlign.Center, style = style)
                    }
                }
            }
        }
    }
}

/** Once, after going off to write: chat apps do not show Closer what was sent. */
@Composable
fun HelloDialog(name: String, onAnswer: (Boolean) -> Unit) = AlertDialog(
    onDismissRequest = { onAnswer(false) },
    title = { Text("Did you say hello to $name?") },
    confirmButton = { TextButton(onClick = { onAnswer(true) }) { Text("Yes") } },
    dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text("Not yet") } },
)

private const val NOTE_LENGTH = 80

/** A few words about what the user did, for their own memory. Empty is as good an answer. */
@Composable
fun NoteDialog(title: String, day: String?, words: String?, onSave: (String) -> Unit, onDismiss: () -> Unit, onDelete: (() -> Unit)? = null) {
    var text by rememberSaveable { mutableStateOf(words.orEmpty()) }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            // Opened from the history it may be only to look, or to delete.
            if (onDelete == null) LaunchedEffect(Unit) { focus.requestFocus() }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (day != null) Text(day)
                OutlinedTextField(text, { text = it.take(NOTE_LENGTH) }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                    label = { Text("A few words, if you like") }, placeholder = { Text("Helped with the move") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { onSave(text) })
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text("Save") } },
        dismissButton = {
            if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete") }
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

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
fun LogDialog(today: LocalDate, choices: List<Pair<Kind, String>>, members: List<Person>, needed: Int, earliest: LocalDate?, entry: Entry?, onCalendar: (() -> Unit)?, onDismiss: () -> Unit,
    self: Long = 0, /** Offered as "Sara too". Only for what is the same for both: a card to a child is no word to the mother. */ alongside: List<PersonState> = emptyList(),
    /** Of something done for them. */ examples: String? = null, onLog: (Kind, LocalDate, List<Long>) -> Unit) {
    var day by rememberSaveable { mutableStateOf(today.toEpochDay()) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var absent by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    val present = members.map { it.id } - absent.toSet()
    var too by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    val all = if (too.isEmpty()) present else present.ifEmpty { listOf(self) } + alongside.filter { it.person.id in too }.flatMap { it.own }
    val date = LocalDate.ofEpochDay(day)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { if (entry != null) Text(entry.title.ifBlank { "Who was there?" }) else TextButton(onClick = { picking = true }) { Text(shortDate(date, today) + " ▾", style = MaterialTheme.typography.headlineSmall) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (members.isNotEmpty()) WhoWasThere(members, absent) { absent = it }
                if (alongside.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (o in alongside) (o.person.id in too).let { on ->
                        FilterChip(on, { too = if (on) too - o.person.id else too + o.person.id }, { Text("${if (o.person.isGroup) o.person.name else o.person.name.substringBefore(' ')} too") },
                            leadingIcon = if (on) ({ Glyph(R.drawable.ic_check, null, Modifier.size(18.dp)) }) else null)
                    }
                }
                for ((kind, label) in choices)
                    FilledTonalButton(onClick = { onLog(kind, date, all) }, Modifier.fillMaxWidth(),
                        enabled = (members.isEmpty() || present.size >= needed) && (too.isEmpty() || kind == Kind.MEET || kind == Kind.CALL)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(label)
                            if (kind == Kind.DO && examples != null) Text(examples, style = MaterialTheme.typography.bodySmall)
                        }
                    }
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
