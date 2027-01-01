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
import app.closer.domain.BIRTHDAY
import app.closer.R
import app.closer.domain.MAX_GOAL_DAYS
import app.closer.domain.PersonState
import app.closer.domain.Counts
import app.closer.domain.GoalMode
import app.closer.domain.Holiday
import app.closer.domain.Identity
import app.closer.domain.dayAndMonth
import app.closer.domain.dayCount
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
import app.closer.domain.rhythms
import app.closer.domain.possessive
import app.closer.domain.say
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
    /** And whose birthday is being chosen. */
    var dating by rememberSaveable { mutableStateOf(false) }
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
                if (p.everyday) Text(say("See every day", "Ses hver dag"), Modifier.padding(vertical = 2.dp), style = MaterialTheme.typography.displaySmall)
                else if (mode != GoalMode.NONE) Text(if (p.counting == Counts.VISITS) say("See each other", "I ses") else say("Be in touch", "Hold kontakten"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                if (p.everyday) Text(say("You see each other anyway, so nothing is counted or stored.", "I ses jo alligevel, så Closer tæller og gemmer ikke noget."), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else if (mode == GoalMode.NONE) Text(say("No goal", "Intet mål"), Modifier.padding(vertical = 2.dp), style = MaterialTheme.typography.displaySmall)
                else Text(every(days).replaceFirstChar(Char::uppercase), Modifier.padding(vertical = 2.dp), style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                if (!state.everydayViaGroup) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    for ((n, name) in rhythms)
                        FilterChip(!p.everyday && mode != GoalMode.NONE && days == n, { pickDays { n } }, { Text(name) })
                    FilterChip(p.everyday, { act.everyday(!p.everyday) }, { Text(say("See every day", "Ses hver dag")) })
                }
                if (isNew) Button(onClick = act.back, Modifier.padding(top = 24.dp)) { Text(say("Done", "Færdig")) }
            }
            if (p.everyday && state.listed) {
                SwitchLine(say("Remind me to make time", "Mind mig om at sætte tid af"), null, p.togetherDays > 0) { act.together(if (it) TOGETHER_DAYS else 0) }
                if (p.togetherDays > 0) Line(say("Every", "Antal dage imellem")) {
                    Stepper(dayCount(p.togetherDays), say("Fewer days", "Færre dage"), say("More days", "Flere dage"),
                        if (p.togetherDays > 1) ({ act.together(p.togetherDays - 1) }) else null, if (p.togetherDays < MAX_GOAL_DAYS) ({ act.together(p.togetherDays + 1) }) else null)
                }
            }
            // Also offered for a contact without a number: many keep a child there for the birthday.
            if (p.through || !p.isGroup && !p.everyday && state.watched.phones.isEmpty()) Line(say("Reach them through", "Kontakt via"),
                state.via?.person?.name ?: if (p.through) nobody else say("Someone else, if they have no phone", "En anden, hvis personen ikke har en telefon"), onClick = { reaching = true })
            if (p.through && !p.isGroup) Line(p.name, state.birthdayText(p.id), onClick = { about = p.id })
            if (p.isGroup) {
                for (m in state.members) Line(m.person.name, if (m.person.through) state.birthdayText(m.person.id) else null, onClick = if (m.person.through) ({ about = m.person.id }) else null) {
                    IconButton(onClick = { if (state.members.size > 2) act.leave(m.person.id) else removing = true }) { Glyph(R.drawable.ic_close, say("Take ${m.person.name} out", "Fjern ${m.person.name} fra gruppen")) }
                }
                Line(say("Add someone", "Tilføj en mere"), onClick = { joining = true })
                if (!p.everyday) SwitchLine(say("One of them is enough", "Det er nok med én af dem"), if (p.oneForAll) say("In touch with one is in touch with all", "Kontakt med én tæller for alle") else say("At least two of them have to be part of it", "Mindst to af dem skal være med"), p.oneForAll) {
                    goal { copy(oneForAll = it) }
                }
            } else if (state.groups.isEmpty()) Line(say("Together with", "Sammen med"), say("A partner, family or friends you see together", "Partner, familie eller venner som du ser samlet"), onClick = { joining = true })
            else {
                for (g in state.groups) Line(say("Together with", "Sammen med"), g.label, onClick = { act.open(g.id) })
                if (!state.listed && p.everyday && !state.everydayViaGroup) SwitchLine(say("See every day", "Ses hver dag"), say("Nothing about ${p.name} is counted or stored", "Closer tæller og gemmer ikke noget om ${p.name}"), true) { act.everyday(it) }
                SwitchLine(say("Also on their own", "Også alene"), say("A separate goal for ${p.name}", "Sæt et selvstændigt mål for ${p.name}"), p.solo) { act.edit { copy(solo = it) } }
            }
            if (!p.everyday && state.listed) SwitchLine(say("Stay close from afar", "Hold kontakten over afstand"), say("Closer won't suggest meeting up", "Closer foreslår ikke at I mødes"), p.afar) { act.edit { copy(afar = it) } }
            if (!p.isGroup && !p.through) state.birthday(p.id).let { born ->
                Line(if (born == null) addBirthday else say("Birthday", "Fødselsdag"), if (born == null) say("Saved on their contact", "Gemmes på kontakten") else dayAndMonth(born), onClick = { about = p.id; dating = true })
            }
            // Nothing to remind of without a date. Besides the birthday, which has its own line, it is for the others on the card, also a second birthday if linked contacts disagree.
            if (!p.isGroup) state.occasions.filter { it.holiday == null }.takeIf { it.isNotEmpty() }?.let { dates ->
                SwitchLine(say("Birthday reminder", "Mind mig om fødselsdagen"), dates.filter { it.label != BIRTHDAY || it.day != state.birthday(p.id) }.joinToString { "${it.shown} ${it.on(state.status.today).replaceFirstChar(Char::lowercase)}" }.ifEmpty { null }, p.remindDates) { act.edit { copy(remindDates = it) } }
            }
            if (isNew && usual.isNotEmpty()) Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
                Text(say("Holidays", "Højtider"), style = MaterialTheme.typography.bodyLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (h in usual + (p.greetedOn - usual.toSet())) (h in p.greetedOn).let { on -> FilterChip(on, { act.edit { greetOn(h, !on) } }, { Text(h.label) }) }
                    AssistChip({ greeting = true }, { Text(say("More", "Flere")) })
                }
            } else Line(say("Holidays", "Højtider"), p.greetedOn.joinToString { it.label }.ifEmpty { say("None", "Ingen") }, onClick = { greeting = true })
            if (!more) TextButton(onClick = { more = true }, Modifier.align(Alignment.CenterHorizontally)) { Text(say("More options", "Flere indstillinger")) }
            else {
                if (!p.everyday && state.listed && mode != GoalMode.NONE) Line(say("Exactly", "Præcist antal dage")) {
                    Stepper(dayCount(days), say("Fewer days", "Færre dage"), say("More days", "Flere dage"),
                        if (days > 1) ({ pickDays { it - 1 } }) else null, if (days < MAX_GOAL_DAYS) ({ pickDays { it + 1 } }) else null)
                }
                if (!p.everyday && state.listed) SwitchLine(say("Remind me to be in touch", "Mind mig om at holde kontakten"), null, mode != GoalMode.NONE) { goal { copy(goalMode = if (it) GoalMode.MAX else GoalMode.NONE) } }
                if (!p.everyday && state.listed) Segments(say("What counts", "Hvad tæller med"), listOfNotNull(Counts.ANY to say("Anything", "Alt"), Counts.CALLS to say("Calls", "Opkald"), (Counts.VISITS to say("Meeting up", "At ses")).takeIf { !p.afar }), p.counting) { goal { copy(counts = it) } }
                if (!p.everyday && state.listed && p.counting == Counts.ANY && state.needed == 1 && !p.through) SwitchLine(say("Count messages I receive", "Tæl også beskeder jeg får"), null, p.countIncoming) { goal { copy(countIncoming = it) } }
                if (!p.everyday && state.listed && mode != GoalMode.NONE && state.needed == 1) SwitchLine(say("Suggest a next step", "Foreslå næste skridt"), if (p.through) say("Something with just you and them, after a few visits", "Noget for bare jer, når I har set hinanden et par gange") else say("Now and then, such as a call when you mostly write", "Af og til, for eksempel at ringe hvis I mest skriver"), p.climb) { act.edit { copy(climb = it) } }
                for (i in state.watched.identities.filter { it.origin == Origin.USER && it.kind == IdentityKind.NAME })
                    Line(i.value, i.channel.label) { IconButton(onClick = { act.unlink(i) }) { Glyph(R.drawable.ic_close, say("Unlink ${i.value}", "Fjern navnet ${i.value}")) } }
                if (p.isGroup) Line(say("Name", "Navn"), if (state.named) p.name else say("Uses their names", "Bruger deres navne"), onClick = { naming = true })
                else if (!p.through) Line(say("Link a chat name", "Tilføj navn fra en chatapp"), say("If they go by another name in a chat app", "Hvis personen bruger et andet navn der"), onClick = { linking = true })
                if (state.groups.isNotEmpty()) Line(say("Together with others too", "Også sammen med andre"), onClick = { joining = true })
                if (p.everyday && !state.everydayViaGroup) Line(say("Delete earlier history", "Slet tidligere historik"), onClick = { forgetting = true })
            }
            // Not the first thing to offer about someone just added.
            if (!isNew) Line(if (p.isGroup) say("Show them separately", "Vis dem hver for sig") else say("Remove ${p.name}", "Fjern ${p.name}"), onClick = { removing = true })
        }
    }

    if (greeting) HolidaysDialog(p, state.status.today, region, act.edit) { greeting = false }
    if (reaching) AlertDialog(
        onDismissRequest = { reaching = false },
        title = { Text(say("Who do you reach them through?", "Hvem kontakter du i stedet?")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Choice(nobody, p.via == 0L) { reaching = false; act.via(0) }
                for (o in others.filter { !it.person.through }) Choice(o.person.name, o.person.id == p.via) { reaching = false; act.via(o.person.id) }
            }
        },
        confirmButton = { TextButton(onClick = { reaching = false; act.viaNew() }) { Text(say("Someone else", "En anden")) } },
        dismissButton = { TextButton(onClick = { reaching = false }) { Text(say("Cancel", "Annuller")) } },
    )
    (state.members + state).firstOrNull { it.person.id == about }?.let { s ->
        val born = state.birthday(s.person.id)
        if (dating) DayDialog(possessive(s.person.name) + say(" birthday", " fødselsdag"), born ?: MonthDay.from(state.status.today), onDismiss = { about = null; dating = false }) { about = null; dating = false; act.birthday(s.person, it) }
        else AboutDialog(s.person, state.birthdayText(s.person.id), onBirthday = { dating = true }, onContact = { about = null; act.contact(s.person) }, onPhone = { about = null; act.phoneNow(s.person) }, onClose = { about = null })
    }
    if (joining) AlertDialog(
        onDismissRequest = { joining = false },
        title = { Text(say("Who comes with ${p.name}?", "Hvem ser du sammen med ${p.name}?")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (o in others) Text(o.person.name, Modifier.fillMaxWidth().clickable { joining = false; act.join(o.person.id) }.padding(vertical = 14.dp),
                    style = MaterialTheme.typography.bodyLarge)
            }
        },
        confirmButton = { TextButton(onClick = { joining = false; act.joinNew() }) { Text(say("Someone else", "En anden")) } },
        dismissButton = { TextButton(onClick = { joining = false }) { Text(say("Cancel", "Annuller")) } },
    )
    if (naming) {
        var name by rememberSaveable { mutableStateOf(if (state.named) p.name else "") }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text(say("What do you call them?", "Hvad kalder du dem?")) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, placeholder = { Text(say("Their names", "Deres navne")) }) },
            confirmButton = { TextButton(onClick = { naming = false; act.edit { copy(name = name.trim()) } }) { Text(say("Save", "Gem")) } },
            dismissButton = { TextButton(onClick = { naming = false }) { Text(say("Cancel", "Annuller")) } },
        )
    }
    if (linking) AlertDialog(
        onDismissRequest = { linking = false },
        title = { Text(say("Which one is ${p.name}?", "Hvem af dem er ${p.name}?")) },
        text = {
            if (senders.isEmpty()) Text(say("No names to choose from yet. They appear here when someone writes to you in a chat app.", "Der er ingen navne at vælge imellem endnu. De dukker op her når nogen skriver til dig i en chatapp."))
            else Column(Modifier.verticalScroll(rememberScrollState())) {
                for (s in senders.sortedByDescending { nameLikeness(it.name, p.name) }) Column(
                    Modifier.fillMaxWidth().clickable { linking = false; act.link(s) }.padding(vertical = 10.dp)) {
                    Text(s.name, style = MaterialTheme.typography.bodyLarge)
                    Text(s.channel.label, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = { linking = false }) { Text(say("Close", "Luk")) } },
    )
    if (forgetting) AlertDialog(
        onDismissRequest = { forgetting = false },
        title = { Text(say("Delete earlier history?", "Vil du slette tidligere historik?")) },
        text = { Text(say("For now it is only hidden. Calls and texts still in the phone's own log come back if you set a goal again.", "Lige nu er den bare skjult. Opkald og sms’er som stadig ligger på telefonen, kommer tilbage hvis du sætter et mål igen.")) },
        confirmButton = { TextButton(onClick = { forgetting = false; act.deleteHistory() }) { Text(say("Delete", "Slet")) } },
        dismissButton = { TextButton(onClick = { forgetting = false }) { Text(say("Cancel", "Annuller")) } },
    )
    if (removing) AlertDialog(
        onDismissRequest = { removing = false },
        title = { Text(if (p.isGroup) say("Show them separately?", "Vil du vise dem hver for sig?") else say("Remove ${p.name}?", "Vil du fjerne ${p.name}?")) },
        text = { Text(if (p.isGroup) say("Everyone stays, each with their own goal and history.", "Alle bliver i Closer og beholder deres eget mål og deres egen historik.") else say("Deletes the goal and history here. The contact on your phone stays.", "Mål og historik bliver slettet her. Kontakten bliver på telefonen.")) },
        confirmButton = { TextButton(onClick = act.remove) { Text(if (p.isGroup) say("Show separately", "Vis hver for sig") else say("Remove", "Fjern")) } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text(say("Cancel", "Annuller")) } },
    )
}

/** Of a group, its own state knows the dates of everyone in it. */
private fun PersonState.birthday(of: Long) = occasions.firstOrNull { it.label == BIRTHDAY && it.person.id == of }?.day
private fun PersonState.birthdayText(of: Long) = birthday(of)?.let { say("Birthday", "Fødselsdag") + " ${dayAndMonth(it)}" } ?: addBirthday
private val addBirthday get() = say("Add a birthday", "Tilføj en fødselsdag")

@Composable
internal fun Choice(name: String, on: Boolean, onPick: () -> Unit) = Row(Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton, onClick = onPick).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
    RadioButton(on, null)
    Text(name, Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
}

/** For someone reached through others. The birthday is saved on the contact card, where anyone else's is; the rest is changed there. */
@Composable
private fun AboutDialog(p: Person, birthday: String, onBirthday: () -> Unit, onContact: () -> Unit, onPhone: () -> Unit, onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text(p.name) },
    text = {
        Column {
            FilledTonalButton(onBirthday, Modifier.fillMaxWidth()) { Text(birthday) }
            FilledTonalButton(onContact, Modifier.fillMaxWidth().padding(top = 4.dp)) { Text(say("Open contact", "Åbn kontakt")) }
            FilledTonalButton(onPhone, Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(p.name.substringBefore(' ').let { say("$it has a phone now", "$it har fået telefon") })
                    Text(say("Add the number to the contact", "Tilføj nummeret til kontakten"), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    },
    confirmButton = { TextButton(onClose) { Text(say("Cancel", "Annuller")) } },
)

/** On which holidays to greet someone. Every tap is saved; the dates show at once if the phone's country is not the right one. */
@Composable
internal fun HolidaysDialog(p: Person, today: LocalDate, region: String, onEdit: (Person.() -> Person) -> Unit, onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text(say("Holidays", "Højtider")) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(say("Get an invitation to say hello to ${p.name} on the day.", "Bliv mindet om at sige hej til ${p.name} på dagen."), Modifier.padding(bottom = 8.dp))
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
    confirmButton = { TextButton(onClick = onClose) { Text(say("Done", "Færdig")) } },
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
