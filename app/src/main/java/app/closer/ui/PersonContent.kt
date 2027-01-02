package app.closer.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.closer.R
import app.closer.domain.askedAbout
import app.closer.domain.PersonState
import app.closer.domain.Ring
import app.closer.domain.onDay
import app.closer.domain.one
import app.closer.domain.ring
import app.closer.domain.ringDescription
import app.closer.domain.Channel
import app.closer.domain.Counts
import app.closer.domain.Event
import app.closer.domain.GoalMode
import app.closer.domain.Kind
import app.closer.domain.Person
import app.closer.domain.say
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
import app.closer.domain.lastTime
import app.closer.domain.explain
import app.closer.domain.timeCount
import app.closer.domain.two
import app.closer.domain.withVia
import app.closer.domain.step
import app.closer.domain.title
import app.closer.domain.on
import app.closer.domain.relaxedDays
import app.closer.domain.Entry
import app.closer.domain.Plan
import app.closer.domain.shortDate
import app.closer.domain.every
import app.closer.notify.callIntent
import app.closer.notify.ChatWith
import app.closer.notify.chat
import app.closer.notify.possible
import kotlinx.coroutines.launch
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
    onNote: (Event, String) -> Unit = { _, _ -> }, /** No longer on that day. */ onNoHello: () -> Unit = {},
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
    /** Today was chosen for it, whatever the goal asks for. */
    val greet = state.helloDay == s.today
    val invite = greet || !visits && (openRing || new && !s.isDue && !state.hasPlan && state.toConfirm == null)
    val history = remember(state) { state.history() }
    // Only what is added while the page is open grows into place, once.
    val shown = remember(state.person.id) { history.flatMap { it.second }.mapTo(mutableSetOf()) { it.date } }
    var opened by rememberSaveable { mutableStateOf<Long?>(null) }
    var asking by rememberSaveable { mutableStateOf(false) }
    var greeting by rememberSaveable { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var checking by rememberSaveable { mutableStateOf<String?>(null) }
    val chat = state.chat.takeIf { it.possible(context) }
    val write = chat != null && state.writeFirst
    val step = remember(state) { state.step() }

    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    /** Where the name ends on the page. From there on the bar tells whose history it is. */
    var nameEnd by remember { mutableIntStateOf(Int.MAX_VALUE) }
    val pastName by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset >= nameEnd } }

    Scaffold(topBar = { TopAppBar(title = {
        AnimatedVisibility(pastName, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.heightIn(min = 48.dp).clickable(onClickLabel = say("Go to the top", "Gå til toppen")) { scope.launch { list.animateScrollToItem(0) } }, Alignment.CenterStart) {
                Text(state.person.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }, navigationIcon = { BackButton(onBack) }, actions = {
        if (!paused) IconButton(onClick = { onPause(true) }) { Glyph(R.drawable.ic_pause, say("Pause", "Sæt på pause")) }
        IconButton(onClick = onGoal) { Glyph(R.drawable.ic_edit, say("Edit", "Rediger")) }
    }) }) { inner ->
        LazyColumn(Modifier.padding(inner).fillMaxWidth(), list) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    RingAvatar(state, 144.dp)
                    Spacer(Modifier.height(20.dp))
                    Text(state.person.name, Modifier.onPlaced { nameEnd = it.boundsInParent().bottom.toInt() }.semantics {
                        if (!everyday) state.ringDescription()?.let { stateDescription = it }
                    }, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                    Text(if (paused) say("Paused", "På pause") else if (everyday) say("See every day", "Ses hver dag") else if (state.unknown) say("Nothing noted yet", "Der er ikke noteret noget endnu") else s.daysSince?.let(state::lastTime)
                        ?: when (state.person.counting) { Counts.ANY -> if (state.needed > 1) say("Not together in the past year", "I har ikke været sammen det seneste år") else if (state.events.isNotEmpty()) say("Nothing that counts in the past year", "Ingen kontakt der tæller det seneste år") else say("More than a year ago", "For mere end et år siden"); Counts.CALLS -> say("No call in the past year", "Ingen opkald det seneste år"); Counts.VISITS -> say("Not met in the past year", "I har ikke set hinanden det seneste år") },
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    if (paused) TextButton(onClick = { onPause(false) }) { Text(say("Resume", "Genoptag")) }
                    else AssistChip(onGoal, { Text(state.goalText() + (if (state.person.apart && state.listed) " · " + say("from afar", "over afstand") else ""), textAlign = TextAlign.Center) }, Modifier.padding(top = 4.dp))
                    if (state.via != null || state.person.isGroup && (chat != null || phone != null)) {
                        Text(say("Contact via", "Kontakt via") + " ${recipient.person.name.substringBefore(' ')}", Modifier.padding(top = 4.dp),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    }
                    Spacer(Modifier.height(16.dp))
                    ProfileActions(buildList {
                        if (chat != null) add(ProfileAction(R.drawable.ic_chat, say("Message", "Skriv"), state.chatLabel(), invite && (write || phone == null)) { onMessage(chat) })
                        if (phone != null) add(ProfileAction(R.drawable.ic_call, say("Call", "Ring"), state.callLabel(), invite && !write) { if (open(context, callIntent(phone))) onCalled() })
                        if (!paused) add(ProfileAction(R.drawable.ic_calendar, say("Plan", "Planlæg"), strong = visits && openRing && !greet, onClick = onPlan))
                        add(ProfileAction(R.drawable.ic_check, say("Note", "Notér"), say("Note something", "Notér noget")) { logging = true })
                    })
                    if (explainRing && s.due != null) Text(say("The ring closes after contact that counts toward your goal. It opens when it’s time again.", "Ringen lukker sig når I har haft kontakt der tæller med i dit mål. Den åbner sig igen når det er tid."), Modifier.padding(top = 24.dp),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    // One suggestion at most.
                    if (state.toConfirm != null) Suggestion(state.person.askedAbout(day = onDay(state.toConfirm.date, s.today))) {
                        TextButton({ asking = true }) { Text(say("Answer", "Svar")) }
                    }
                    else if (state.hasPlan) Unit
                    else if (warmUp != null) Suggestion(say("Hard to start?", "Svært at komme i gang?"), say("Saying hello to ${warmUp.name} first can make it easier.", "Det kan være lettere hvis du siger hej til ${warmUp.name} først.")) { TextButton({ onOpen(warmUp.id) }) { Text(say("Go to ${warmUp.name}", "Gå til ${warmUp.name}")) } }
                    else if (goalTooTight(state.person, s)) Suggestion(every(state.person.goalDays).let { say("Is $it too often?", "Er $it lidt for tit?") }) { TextButton(onRelax) { Text(say("Try", "Prøv") + " ${every(relaxedDays(state.person.goalDays))}") } }
                    else if (step != null && !answered) Suggestion(step.title(through, state.one), state.explain(step)) {
                        if (step.kind == Kind.MEET) TextButton({ answered = true; onAfar() }) { Text(say("Not meeting up", "Vi ses ikke fysisk")) }
                        else TextButton(onStay) { Text(say("Fine as it is", "Det er fint som det er")) }
                        when (step.kind) {
                            Kind.TEXT -> if (chat != null) TextButton({ onMessage(chat) }) { Text(state.chatLabel()) }
                            Kind.CALL -> if (phone != null) TextButton({ open(context, callIntent(phone)) }) { Text(state.callLabel()) }
                            Kind.MEET -> TextButton(onPlan) { Text(say("Plan", "Planlæg")) }
                            Kind.DO -> if (through) TextButton(onPlan) { Text(say("Plan", "Planlæg")) } else TextButton({ did = true }) { Text(say("I did", "Det har jeg gjort")) }
                        }
                    }
                    Spacer(Modifier.height(28.dp))
                }
            }
            val upcoming = buildList {
                state.helloDay?.let { day -> add(Upcoming(day, "hello") {
                    Line(say("Say hello", "Sig hej"), say("Planned", "Planlagt"), onClick = { greeting = true }) { Text(shortDate(day, s.today), color = MaterialTheme.colorScheme.primary) }
                }) }
                for (n in state.plans.take(5)) add(Upcoming(n.date, n.entry.key) {
                    Line(n.entry.title.ifBlank { say("Planned", "Planlagt") }, say("Planned", "Planlagt").takeIf { n.entry.title.isNotBlank() }, onClick = { checking = n.entry.key }) {
                        Text(shortDate(n.date, s.today), color = MaterialTheme.colorScheme.primary)
                    }
                })
                for (o in state.shownOccasions()) add(Upcoming(o.date, "o${o.person.id}${o.label}${o.date}") {
                    Line(if (o.person.id != state.person.id) o.title() else o.shown, onClick = if (o.holiday != null && o.person.id == state.person.id) ({ choosing = true }) else null) {
                        Text(o.on(s.today), color = if (o.date == s.today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                })
            }
            if (upcoming.isNotEmpty()) item { SectionTitle(say("Upcoming", "Kommende")) }
            items(upcoming.sortedBy { it.date }, key = { it.key }) { it.content() }
            if (state.members.isNotEmpty()) item { SectionTitle(say("People", "Personer"), separated = upcoming.isNotEmpty()) }
            items(state.members, key = { "m${it.person.id}" }) { m ->
                Line(m.person.name, onClick = { onOpen(m.person.id) }) { Text(m.since(), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (state.members.isNotEmpty() && history.isNotEmpty()) item { HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) }
            for ((from, to, days) in history.stretches()) {
                item(key = "$to") {
                    Text(monthsName(from, to) + if (days.isNotEmpty() || everyday) "" else if (state.needed > 1) " · " + say("Nothing together", "Ikke sammen") else " · " + say("Nothing noted", "Ikke noget noteret"), Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 4.dp).semantics { heading() },
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(days, key = { "${it.date}" }) { d ->
                    val only = d.events.singleOrNull()
                    Line(d.describe(through, state.one), state.details(d.main), onClick = if (only == null) ({ opened = d.date.toEpochDay() }) else if (only.source == Event.MANUAL) ({ if (only.kind == Kind.DO) describing = only.id else deleting = only }) else null,
                        titleModifier = Modifier.dot(state.person.id * 1_000_003 + d.date.toEpochDay(), d.main.first().kind, d.date !in shown) { shown += d.date }) {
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
                    Text("${p.entry.title.ifBlank { say("In your calendar", "I din kalender") }}, ${shortDate(p.date, s.today)}")
                    if (p.with.size > 1) WhoWasThere(p.with, absent, Modifier.padding(top = 12.dp)) { absent = it }
                }
            },
            confirmButton = {
                if (!everyday) TextButton(onClick = { asking = false; onAnswer(p, present, Kind.CALL) }, enabled = present.isNotEmpty()) { Text(say("We talked", "Vi talte sammen")) }
                TextButton(onClick = { asking = false; onAnswer(p, present, Kind.MEET) }, enabled = present.isNotEmpty()) { Text(say("We met", "Vi sås")) }
            },
            dismissButton = { TextButton(onClick = { asking = false; onAnswer(p, null, Kind.MEET) }) { Text(say("No", "Nej")) } },
        )
    }
    if (greeting) state.helloDay?.let { day ->
        AlertDialog(
            onDismissRequest = { greeting = false },
            title = { Text(say("Say hello", "Sig hej")) },
            text = { Text(shortDate(day, s.today) + "." + if (day > s.today && day <= s.today.plusDays(state.person.goalDays.toLong())) say(" Closer won't remind you before then.", " Closer minder dig ikke om noget inden da.") else "") },
            confirmButton = { TextButton(onClick = { greeting = false }) { Text(say("OK", "OK")) } },
            dismissButton = { TextButton(onClick = { greeting = false; onNoHello() }) { Text(say("Remove", "Fjern")) } },
        )
    }
    state.plans.firstOrNull { it.entry.key == checking }?.let { n ->
        AlertDialog(
            onDismissRequest = { checking = null },
            title = { Text(n.entry.title.ifBlank { say("Planned", "Planlagt") }) },
            text = { Text("${shortDate(n.date, s.today)}${say(", from your calendar.", ", fra din kalender.")}" + if (n.entry.key == state.planned?.entry?.key) say(" Closer won't remind you before then.", " Closer minder dig ikke om noget inden da.") else "") },
            confirmButton = { TextButton(onClick = { checking = null }) { Text(say("OK", "OK")) } },
            dismissButton = { TextButton(onClick = { checking = null; onNotThem(n) }) { Text(say("Not with ${state.one ?: "them"}", "Ikke med ${state.one ?: "dem"}")) } },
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
                    val rows = d.events.groupBy { Triple(it.describe(through, state.one), state.details(listOf(it)), it.id.takeIf { _ -> it.source == Event.MANUAL }) }
                    for ((row, same) in rows) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        val e = same.first()
                        Column(Modifier.weight(1f).then(if (row.third != null && e.kind == Kind.DO) Modifier.clickable(onClickLabel = say("Say what it was", "Skriv hvad det var")) { describing = e.id } else Modifier).heightIn(min = 48.dp), Arrangement.Center) {
                            Text(row.first, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
                            row.second?.let { Text(it) }
                        }
                        if (row.third != null) IconButton(onClick = { deleting = same.first() }) { Glyph(R.drawable.ic_close, say("Delete", "Slet") + " ${row.first}") }
                        // Several messages say no more than one; several calls do.
                        else if (same.size > 1 && same.first().kind == Kind.CALL) Text(timeCount(same.size))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { opened = null }) { Text(say("OK", "OK")) } },
        )
    }
    deleting?.let { e ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(say("Delete this entry?", "Vil du slette dette?")) },
            text = { Text("${e.describe(through, state.one)}, ${shortDate(e.date(state.zone), s.today)}") },
            confirmButton = { TextButton(onClick = { deleting = null; onDeleteEvent(e) }) { Text(say("Delete", "Slet")) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(say("Cancel", "Annuller")) } },
        )
    }
    state.events.firstOrNull { it.id == describing && it.kind == Kind.DO }?.let { e ->
        NoteDialog(e.copy(note = null).describe(through, state.one), shortDate(e.date(state.zone), s.today), e.note, onSave = { describing = null; onNote(e, it) }, onDismiss = { describing = null },
            onDelete = { describing = null; deleting = e })
    }
    // All the same to Closer. Which one it was can be said afterwards.
    val examples = if (through) null else if (state.person.apart) say("A letter, a parcel, a gift", "Et brev, en pakke, en gave") else say("A meal, a helping hand, a gift", "En middag, en hjælpende hånd, en gave")
    if (did) LogDialog(s.today, listOf(Kind.DO to say("I did something for them", "Jeg gjorde noget for ${state.one ?: "dem"}")), state.members.map { it.person }, state.needed, null, null, onCalendar = null, onDismiss = { did = false }, examples = examples) { kind, date, who ->
        did = false; onLog(kind, date, who.ifEmpty { listOf(state.person.id) }) }
    if (logging) LogDialog(s.today,
        if (everyday) listOf(Kind.MEET to say("We made time", "Vi brugte tid sammen"), Kind.DO to if (through) say("We did something, just us", "Vi lavede noget, bare os${state.one.two}") else say("I did something for them", "Jeg gjorde noget for ${state.one ?: "dem"}"))
        else if (through) listOf(Kind.DO to say("We did something, just us", "Vi lavede noget, bare os${state.one.two}"), Kind.MEET to say("We met", "Vi sås"), Kind.CALL to say("We talked", "Vi talte sammen"), Kind.TEXT to say("I sent something", "Jeg sendte noget"))
        else listOf(Kind.DO to say("I did something for them", "Jeg gjorde noget for ${state.one ?: "dem"}"), Kind.MEET to say("We met", "Vi sås"), Kind.CALL to say("We talked", "Vi talte sammen"), Kind.TEXT to say("I wrote", "Jeg skrev")),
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
    title = { Text(say("Did you say hello to $name?", "Fik du sagt hej til $name?")) },
    confirmButton = { TextButton(onClick = { onAnswer(true) }) { Text(say("Yes", "Ja")) } },
    dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text(say("Not yet", "Ikke endnu")) } },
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
                    label = { Text(say("A few words, if you like", "Et par ord, hvis du vil")) }, placeholder = { Text(say("Helped with the move", "Hjalp med at flytte")) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { onSave(text) })
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text(say("Save", "Gem")) } },
        dismissButton = {
            if (onDelete != null) TextButton(onClick = onDelete) { Text(say("Delete", "Slet")) }
            TextButton(onClick = onDismiss) { Text(say("Cancel", "Annuller")) }
        },
    )
}

/** Whether there was an app for it. */
fun open(context: Context, intent: Intent): Boolean = try { context.startActivity(intent); true }
    catch (e: ActivityNotFoundException) { Toast.makeText(context, say("No app on this phone can do that.", "Der er ingen app på telefonen til det."), Toast.LENGTH_LONG).show(); false }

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
        title = { if (entry != null) Text(entry.title.ifBlank { say("Who was there?", "Hvem var med?") }) else TextButton(onClick = { picking = true }) { Text(shortDate(date, today) + " ▾", style = MaterialTheme.typography.headlineSmall) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (members.isNotEmpty()) WhoWasThere(members, absent) { absent = it }
                if (alongside.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (o in alongside) (o.person.id in too).let { on ->
                        FilterChip(on, { too = if (on) too - o.person.id else too + o.person.id }, { (o.one ?: o.person.name).let { Text(say("$it too", "Også $it")) } },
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
        confirmButton = { if (onCalendar != null) TextButton(onClick = onCalendar) { Text(say("From calendar", "Fra kalenderen")) } },
    )
    if (picking) {
        DateDialog(date, maxOf(historyStart(today), earliest ?: LocalDate.MIN), today, onDismiss = { picking = false }) { day = it.toEpochDay(); picking = false }
    }
}

/** One day from [first] to [last]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateDialog(start: LocalDate, first: LocalDate, last: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    // The date picker speaks UTC midnights.
    val within = remember(first, last) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) =
                Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().let { it in first..last }
            override fun isSelectableYear(year: Int) = year in first.year..last.year
        }
    }
    val picker = rememberDatePickerState(initialSelectedDateMillis = start.toEpochDay() * DAY, yearRange = first.year..last.year, selectableDates = within)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { picker.selectedDateMillis?.let { onPick(LocalDate.ofEpochDay(it / DAY)) } ?: onDismiss() }) { Text(say("OK", "OK")) } },
    ) { DatePicker(picker) }
}
