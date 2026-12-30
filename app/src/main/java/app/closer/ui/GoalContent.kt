package app.closer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.RadioButton
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import app.closer.domain.BIRTHDAY
import app.closer.R
import app.closer.domain.MAX_GOAL_DAYS
import app.closer.domain.PersonState
import app.closer.domain.Counts
import app.closer.domain.GoalMode
import app.closer.domain.Holiday
import app.closer.domain.Identity
import app.closer.domain.greetOn
import app.closer.domain.greetedOn
import app.closer.domain.holidayChoices
import app.closer.domain.nextText
import app.closer.domain.IdentityKind
import app.closer.domain.Origin
import app.closer.domain.Person
import app.closer.domain.Sender
import app.closer.domain.nameLikeness
import app.closer.domain.every
import app.closer.domain.on
import app.closer.domain.plural
import app.closer.domain.rhythms
import java.time.LocalDate
import java.time.MonthDay

/** A gentle default for making time with someone seen every day. Our judgement. */
private const val TOGETHER_DAYS = 30

/** What the goal screen can do. */
class GoalActions(
    val edit: (Person.() -> Person) -> Unit = {}, val everyday: (Boolean) -> Unit = {}, val together: (Int) -> Unit = {}, val deleteHistory: () -> Unit = {},
    val link: (Sender) -> Unit = {}, val unlink: (Identity) -> Unit = {},
    val join: (Long) -> Unit = {}, val joinNew: () -> Unit = {}, val leave: (Long) -> Unit = {}, val open: (Long) -> Unit = {},
    /** Whom to reach them through, 0 for nobody in particular. */
    val via: (Long) -> Unit = {}, val viaNew: () -> Unit = {}, /** Opens it in the phone's Contacts. */ val contact: (Person) -> Unit = {}, val birthday: (Person, MonthDay) -> Unit = { _, _ -> }, val phoneNow: (Person) -> Unit = {},
    val remove: () -> Unit = {}, val back: () -> Unit = {},
)

/** Every change is saved as it is made. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoalContent(state: PersonState, senders: List<Sender>, others: List<PersonState>, isNew: Boolean, act: GoalActions, region: String = "",
    /** The holidays to offer first for someone new. */ usual: List<Holiday> = emptyList()) {
    val p = state.person
    var more by rememberSaveable { mutableStateOf(false) }
    var linking by rememberSaveable { mutableStateOf(false) }
    var forgetting by rememberSaveable { mutableStateOf(false) }
    var joining by rememberSaveable { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var greeting by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    var reaching by rememberSaveable { mutableStateOf(false) }
    /** About whom there is more to say. */
    var about by rememberSaveable { mutableStateOf<Long?>(null) }
    val mode = p.goalMode
    val days = p.goalDays
    /** A changed goal starts fresh. */
    fun goal(change: Person.() -> Person) = act.edit { change().copy(snoozeUntil = null, reminders = 0) }
    fun pickDays(days: (Int) -> Int) {
        if (p.everyday) act.everyday(false)
        goal { copy(goalDays = days(goalDays).coerceIn(1, MAX_GOAL_DAYS), goalMode = if (goalMode == GoalMode.NONE) GoalMode.MAX else goalMode) }
    }

    Scaffold(topBar = { TopAppBar(title = { Text(p.name) }, navigationIcon = { BackButton(act.back) }) }) { inner ->
        Column(Modifier.padding(inner).verticalScroll(rememberScrollState())) {
            if (state.listed) Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (p.everyday) Text("See every day", Modifier.padding(vertical = 2.dp), style = MaterialTheme.typography.displaySmall)
                else if (mode != GoalMode.NONE) Text(if (p.counting == Counts.VISITS) "See each other" else "Be in touch", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                if (p.everyday) Text("You see each other anyway, so nothing is counted or stored.", textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else if (mode == GoalMode.NONE) Text("No goal", Modifier.padding(vertical = 2.dp), style = MaterialTheme.typography.displaySmall)
                else Text(every(days).replaceFirstChar(Char::uppercase), Modifier.padding(vertical = 2.dp), style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                if (!state.everydayViaGroup) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    for ((n, name) in rhythms)
                        FilterChip(!p.everyday && mode != GoalMode.NONE && days == n, { pickDays { n } }, { Text(name) })
                    FilterChip(p.everyday, { act.everyday(!p.everyday) }, { Text("See every day") })
                }
                if (isNew) Button(onClick = act.back, Modifier.padding(top = 24.dp)) { Text("Done") }
            }
            if (p.everyday && state.listed) {
                SwitchLine("Remind me to make time", null, p.togetherDays > 0) { act.together(if (it) TOGETHER_DAYS else 0) }
                if (p.togetherDays > 0) Line("Every") {
                    Stepper(plural(p.togetherDays, "day"), "Fewer days", "More days",
                        if (p.togetherDays > 1) ({ act.together(p.togetherDays - 1) }) else null, if (p.togetherDays < MAX_GOAL_DAYS) ({ act.together(p.togetherDays + 1) }) else null)
                }
            }
            // Also offered for a contact without a number: many keep a child there for the birthday.
            if (p.through || !p.isGroup && !p.everyday && state.watched.phones.isEmpty()) Line("Reach them through",
                state.via?.person?.name ?: if (p.through) NOBODY else "Someone else, if they have no phone", onClick = { reaching = true })
            if (p.through && !p.isGroup) Line(p.name, state.birthdayText(p.id), onClick = { about = p.id })
            if (p.isGroup) {
                for (m in state.members) Line(m.person.name, if (m.person.through) state.birthdayText(m.person.id) else null, onClick = if (m.person.through) ({ about = m.person.id }) else null) {
                    IconButton(onClick = { if (state.members.size > 2) act.leave(m.person.id) else removing = true }) { Glyph(R.drawable.ic_close, "Take ${m.person.name} out") }
                }
                Line("Add someone", onClick = { joining = true })
                if (!p.everyday) SwitchLine("One of them is enough", if (p.oneForAll) "In touch with one is in touch with all" else "At least two of them have to be part of it", p.oneForAll) {
                    goal { copy(oneForAll = it) }
                }
            } else if (state.groups.isEmpty()) Line("Together with", "A partner, family or friends you see together", onClick = { joining = true })
            else {
                for (g in state.groups) Line("Together with", g.label, onClick = { act.open(g.id) })
                if (!state.listed && p.everyday && !state.everydayViaGroup) SwitchLine("See every day", "Nothing about ${p.name} is counted or stored", true) { act.everyday(it) }
                SwitchLine("Also on their own", "A separate goal for ${p.name}", p.solo) { act.edit { copy(solo = it) } }
            }
            if (!p.everyday && state.listed) SwitchLine("Stay close from afar", "Closer won't suggest meeting up", p.afar) { act.edit { copy(afar = it) } }
            if (!p.isGroup && (!p.through || state.occasions.any { it.holiday == null })) SwitchLine("Birthday reminder", state.occasions.filter { it.holiday == null }.joinToString { "${it.label} ${it.on(state.status.today).replaceFirstChar(Char::lowercase)}" }
                .ifEmpty { "Add the date to ${p.name} in Contacts" }, p.remindDates) { act.edit { copy(remindDates = it) } }
            if (isNew && usual.isNotEmpty()) Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
                Text("Holidays", style = MaterialTheme.typography.bodyLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (h in usual + (p.greetedOn - usual.toSet())) (h in p.greetedOn).let { on -> FilterChip(on, { act.edit { greetOn(h, !on) } }, { Text(h.label) }) }
                    AssistChip({ greeting = true }, { Text("More") })
                }
            } else Line("Holidays", p.greetedOn.joinToString { it.label }.ifEmpty { "None" }, onClick = { greeting = true })
            if (!more) TextButton(onClick = { more = true }, Modifier.align(Alignment.CenterHorizontally)) { Text("More options") }
            else {
                if (!p.everyday && state.listed && mode != GoalMode.NONE) Line("Exactly") {
                    Stepper(plural(days, "day"), "Fewer days", "More days",
                        if (days > 1) ({ pickDays { it - 1 } }) else null, if (days < MAX_GOAL_DAYS) ({ pickDays { it + 1 } }) else null)
                }
                if (!p.everyday && state.listed) SwitchLine("Remind me to be in touch", null, mode != GoalMode.NONE) { goal { copy(goalMode = if (it) GoalMode.MAX else GoalMode.NONE) } }
                if (!p.everyday && state.listed) Segments("What counts", listOfNotNull(Counts.ANY to "Anything", Counts.CALLS to "Calls", (Counts.VISITS to "Meeting up").takeIf { !p.afar }), p.counting) { goal { copy(counts = it) } }
                if (!p.everyday && state.listed && p.counting == Counts.ANY && state.needed == 1 && !p.through) SwitchLine("Count messages I receive", null, p.countIncoming) { goal { copy(countIncoming = it) } }
                if (!p.everyday && state.listed && mode != GoalMode.NONE && state.needed == 1) SwitchLine("Suggest a next step", if (p.through) "Something with just you and them, after a few visits" else "Now and then, such as a call when you mostly write", p.climb) { act.edit { copy(climb = it) } }
                for (i in state.watched.identities.filter { it.origin == Origin.USER && it.kind == IdentityKind.NAME })
                    Line(i.value, i.channel.label) { IconButton(onClick = { act.unlink(i) }) { Glyph(R.drawable.ic_close, "Unlink ${i.value}") } }
                if (p.isGroup) Line("Name", if (state.named) p.name else "Uses their names", onClick = { naming = true })
                else if (!p.through) Line("Link a chat name", "If they go by another name in a chat app", onClick = { linking = true })
                if (state.groups.isNotEmpty()) Line("Together with others too", onClick = { joining = true })
                if (p.everyday && !state.everydayViaGroup) Line("Delete earlier history", onClick = { forgetting = true })
            }
            // Not the first thing to offer about someone just added.
            if (!isNew) Line(if (p.isGroup) "Show them separately" else "Remove ${p.name}", onClick = { removing = true })
        }
    }

    if (greeting) HolidaysDialog(p, state.status.today, region, act.edit) { greeting = false }
    if (reaching) AlertDialog(
        onDismissRequest = { reaching = false },
        title = { Text("Who do you reach them through?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Choice(NOBODY, p.via == 0L) { reaching = false; act.via(0) }
                for (o in others.filter { !it.person.through }) Choice(o.person.name, o.person.id == p.via) { reaching = false; act.via(o.person.id) }
            }
        },
        confirmButton = { TextButton(onClick = { reaching = false; act.viaNew() }) { Text("Someone else") } },
        dismissButton = { TextButton(onClick = { reaching = false }) { Text("Cancel") } },
    )
    (state.members + state).firstOrNull { it.person.id == about }?.let { s ->
        AboutDialog(s.person, state.birthday(s.person.id), onBirthday = { about = null; act.birthday(s.person, it) }, onContact = { about = null; act.contact(s.person) }, onPhone = { about = null; act.phoneNow(s.person) }, onClose = { about = null })
    }
    if (joining) AlertDialog(
        onDismissRequest = { joining = false },
        title = { Text("Who comes with ${p.name}?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (o in others) Text(o.person.name, Modifier.fillMaxWidth().clickable { joining = false; act.join(o.person.id) }.padding(vertical = 14.dp),
                    style = MaterialTheme.typography.bodyLarge)
            }
        },
        confirmButton = { TextButton(onClick = { joining = false; act.joinNew() }) { Text("Someone else") } },
        dismissButton = { TextButton(onClick = { joining = false }) { Text("Cancel") } },
    )
    if (naming) {
        var name by rememberSaveable { mutableStateOf(if (state.named) p.name else "") }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("What do you call them?") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, placeholder = { Text("Their names") }) },
            confirmButton = { TextButton(onClick = { naming = false; act.edit { copy(name = name.trim()) } }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel") } },
        )
    }
    if (linking) AlertDialog(
        onDismissRequest = { linking = false },
        title = { Text("Which one is ${p.name}?") },
        text = {
            if (senders.isEmpty()) Text("No names to choose from yet. They appear here when someone writes to you in a chat app.")
            else Column(Modifier.verticalScroll(rememberScrollState())) {
                for (s in senders.sortedByDescending { nameLikeness(it.name, p.name) }) Column(
                    Modifier.fillMaxWidth().clickable { linking = false; act.link(s) }.padding(vertical = 10.dp)) {
                    Text(s.name, style = MaterialTheme.typography.bodyLarge)
                    Text(s.channel.label, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = { linking = false }) { Text("Close") } },
    )
    if (forgetting) AlertDialog(
        onDismissRequest = { forgetting = false },
        title = { Text("Delete earlier history?") },
        text = { Text("For now it is only hidden. Calls and texts still in the phone's own log come back if you set a goal again.") },
        confirmButton = { TextButton(onClick = { forgetting = false; act.deleteHistory() }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { forgetting = false }) { Text("Cancel") } },
    )
    if (removing) AlertDialog(
        onDismissRequest = { removing = false },
        title = { Text(if (p.isGroup) "Show them separately?" else "Remove ${p.name}?") },
        text = { Text(if (p.isGroup) "Everyone stays, each with their own goal and history." else "Deletes the goal and history here. The contact on your phone stays.") },
        confirmButton = { TextButton(onClick = act.remove) { Text(if (p.isGroup) "Show separately" else "Remove") } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text("Cancel") } },
    )
}

/** Of a group, its own state knows the dates of everyone in it. */
private fun PersonState.birthday(of: Long) = occasions.firstOrNull { it.label == BIRTHDAY && it.person.id == of }?.date
private fun PersonState.birthdayText(of: Long) = birthday(of)?.let { "Birthday ${it.format(java.time.format.DateTimeFormatter.ofPattern("d MMM"))}" } ?: "Add a birthday"

@Composable
internal fun Choice(name: String, on: Boolean, onPick: () -> Unit) = Row(Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton, onClick = onPick).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
    RadioButton(on, null)
    Text(name, Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
}

/** For someone reached through others. The birthday is saved on the contact card, where anyone else's is; the rest is changed there. */
@Composable
private fun AboutDialog(p: Person, born: LocalDate?, onBirthday: (MonthDay) -> Unit, onContact: () -> Unit, onPhone: () -> Unit, onClose: () -> Unit) {
    var day by rememberSaveable { mutableStateOf(born?.dayOfMonth?.toString().orEmpty()) }
    var month by rememberSaveable { mutableStateOf(born?.monthValue) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(p.name) },
        text = { AboutFields(p, day, { day = it }, month, { month = it }, onContact, onPhone) },
        confirmButton = { TextButton({ birthday(day, month)?.let(onBirthday) }, enabled = birthday(day, month) != null) { Text("Save") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

/** Null if there is no such day. */
internal fun birthday(day: String, month: Int?): MonthDay? = day.toIntOrNull()?.let { d -> month?.let { m -> try { MonthDay.of(m, d) } catch (e: java.time.DateTimeException) { null } } }

/** A day and a month. The year is nobody's business here. */
@Composable
internal fun AboutFields(p: Person, day: String, onDay: (String) -> Unit, month: Int?, onMonth: (Int) -> Unit, onContact: () -> Unit, onPhone: () -> Unit) = Column(Modifier.verticalScroll(rememberScrollState())) {
    OutlinedTextField(day, { onDay(it.filter(Char::isDigit).take(2)) }, Modifier.fillMaxWidth().padding(bottom = 8.dp), singleLine = true, label = { Text("Birthday, day of the month") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
    val locale = LocalConfiguration.current.locales[0]
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (m in java.time.Month.entries) FilterChip(month == m.value, { onMonth(m.value) }, { Text(m.getDisplayName(java.time.format.TextStyle.SHORT_STANDALONE, locale)) })
    }
    FilledTonalButton(onContact, Modifier.fillMaxWidth().padding(top = 12.dp)) { Text("Open contact") }
    FilledTonalButton(onPhone, Modifier.fillMaxWidth().padding(top = 4.dp)) { Text("${p.name.substringBefore(' ')} has a phone now") }
}

/** On which holidays to greet someone. Every tap is saved; the dates show at once if the phone's country is not the right one. */
@Composable
internal fun HolidaysDialog(p: Person, today: LocalDate, region: String, onEdit: (Person.() -> Person) -> Unit, onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text("Holidays") },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Get an invitation to say hello to ${p.name} on the day.", Modifier.padding(bottom = 8.dp))
            for (h in p.holidayChoices().sortedBy { it.next(today, region) }) {
                val on = h in p.greetedOn
                Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { onEdit { greetOn(h, it) } }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(on, null)
                    Text(h.label, Modifier.weight(1f).padding(start = 12.dp), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
                    Text(h.nextText(today, region))
                }
            }
        }
    },
    confirmButton = { TextButton(onClick = onClose) { Text("Done") } },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Segments(title: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
        Text(title, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, (value, label) ->
                SegmentedButton(value == selected, { onSelect(value) }, SegmentedButtonDefaults.itemShape(i, options.size), icon = {}) { Text(label, maxLines = 1) }
            }
        }
    }
}

@Composable
internal fun SwitchLine(title: String, sub: String?, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 64.dp).padding(horizontal = 24.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (sub != null) Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Switch(on, null)
}
