package app.relate.ui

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
import androidx.compose.material3.Button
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
import app.relate.R
import app.relate.domain.MAX_GOAL_DAYS
import app.relate.domain.PersonState
import app.relate.domain.Counts
import app.relate.domain.GoalMode
import app.relate.domain.Identity
import app.relate.domain.IdentityKind
import app.relate.domain.Origin
import app.relate.domain.Person
import app.relate.domain.Sender
import app.relate.domain.nameLikeness
import app.relate.domain.on
import app.relate.domain.plural

/** A gentle default for making time with someone seen every day. Our judgement. */
private const val TOGETHER_DAYS = 30

/** Starting points for someone new. Our judgement, not research, which gives no right number. */
private val starts = listOf("Close friend" to 14, "Family" to 30, "Friend" to 60)

/** What the goal screen can do. */
class GoalActions(
    val edit: (Person.() -> Person) -> Unit = {}, val everyday: (Boolean) -> Unit = {}, val together: (Int) -> Unit = {}, val deleteHistory: () -> Unit = {},
    val link: (Sender) -> Unit = {}, val unlink: (Identity) -> Unit = {},
    val join: (Long) -> Unit = {}, val joinNew: () -> Unit = {}, val leave: (Long) -> Unit = {}, val open: (Long) -> Unit = {},
    val remove: () -> Unit = {}, val back: () -> Unit = {},
)

/** Every change is saved as it is made. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoalContent(state: PersonState, senders: List<Sender>, others: List<PersonState>, isNew: Boolean, act: GoalActions) {
    val p = state.person
    var start by rememberSaveable { mutableStateOf<String?>(null) }
    var more by rememberSaveable { mutableStateOf(false) }
    var linking by rememberSaveable { mutableStateOf(false) }
    var forgetting by rememberSaveable { mutableStateOf(false) }
    var joining by rememberSaveable { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    val mode = p.goalMode
    val days = p.goalDays
    /** A changed goal starts fresh. */
    fun goal(change: Person.() -> Person) = act.edit { change().copy(snoozeUntil = null, reminders = 0) }
    fun pickDays(from: String? = null, days: (Int) -> Int) {
        start = from
        if (p.everyday) act.everyday(false)
        goal { copy(goalDays = days(goalDays).coerceIn(1, MAX_GOAL_DAYS), goalMode = if (goalMode == GoalMode.NONE) GoalMode.MAX else goalMode) }
    }

    Scaffold(topBar = { TopAppBar(title = { Text(p.name) }, navigationIcon = { BackButton(act.back) }) }) { inner ->
        Column(Modifier.padding(inner).verticalScroll(rememberScrollState())) {
            if (state.listed) Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (p.everyday) Text("Everyday", Modifier.padding(vertical = 2.dp), style = MaterialTheme.typography.displaySmall)
                else if (mode != GoalMode.NONE) Text(if (p.counts == Counts.VISITS) "See each other every" else "Be in touch every", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                if (p.everyday) Text("You see each other anyway, so nothing is counted or stored.", textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else if (mode == GoalMode.NONE) Text("No goal", Modifier.padding(vertical = 2.dp), style = MaterialTheme.typography.displaySmall)
                else Stepper(plural(days, "day"), "Fewer days", "More days",
                    if (days > 1) ({ pickDays { it - 1 } }) else null, if (days < MAX_GOAL_DAYS) ({ pickDays { it + 1 } }) else null, big = true)
                Spacer(Modifier.height(16.dp))
                if (!state.everydayViaGroup) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    if (isNew) for ((label, n) in starts)
                        FilterChip(!p.everyday && start == label, { pickDays(label) { n } }, { Text(label) })
                    else for (n in listOf(7, 14, 30, 90))
                        FilterChip(!p.everyday && mode != GoalMode.NONE && days == n, { pickDays { n } }, { Text("$n") })
                    FilterChip(p.everyday, { start = null; act.everyday(!p.everyday) }, { Text("Everyday") })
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
            if (p.isGroup) {
                for (m in state.members) Line(m.person.name) {
                    IconButton(onClick = { if (state.members.size > 2) act.leave(m.person.id) else removing = true }) { Glyph(R.drawable.ic_close, "Take ${m.person.name} out") }
                }
                Line("Add someone", onClick = { joining = true })
                if (!p.everyday) SwitchLine("One counts for all", if (p.oneForAll) "In touch with one is in touch with all" else "At least two of them have to be part of it", p.oneForAll) {
                    goal { copy(oneForAll = it) }
                }
            } else if (state.groups.isEmpty()) Line("Together with", "Add who they usually come with", onClick = { joining = true })
            else {
                for (g in state.groups) Line("Together with", g.label, onClick = { act.open(g.id) })
                if (!state.listed && p.everyday && !state.everydayViaGroup) SwitchLine("Everyday", "Nothing about ${p.name} is counted or stored", true) { act.everyday(it) }
                SwitchLine("Also on their own", "A separate goal for ${p.name}", p.solo) { act.edit { copy(solo = it) } }
            }
            if (!p.isGroup) SwitchLine("Birthday reminder", state.occasions.joinToString { "${it.label} ${it.on(state.status.today).replaceFirstChar(Char::lowercase)}" }
                .ifEmpty { "Add the date to ${p.name} in Contacts" }, p.remindDates) { act.edit { copy(remindDates = it) } }
            if (!more) TextButton(onClick = { more = true }, Modifier.align(Alignment.CenterHorizontally)) { Text("More options") }
            else {
                if (!p.everyday && state.listed) Segments("Goal", listOf(GoalMode.MAX to "At most", GoalMode.AVERAGE to "Average", GoalMode.NONE to "None"), mode) { goal { copy(goalMode = it) } }
                if (!p.everyday && state.listed) Segments("What counts", listOf(Counts.ANY to "Anything", Counts.CALLS to "Calls", Counts.VISITS to "Visits"), p.counts) { goal { copy(counts = it) } }
                if (!p.everyday && state.listed && p.counts == Counts.ANY && state.needed == 1) SwitchLine("Count messages I receive", null, p.countIncoming) { goal { copy(countIncoming = it) } }
                for (i in state.watched.identities.filter { it.origin == Origin.USER && it.kind == IdentityKind.NAME })
                    Line(i.value, i.channel.label) { IconButton(onClick = { act.unlink(i) }) { Glyph(R.drawable.ic_close, "Unlink ${i.value}") } }
                if (p.isGroup) Line("Name", if (state.named) p.name else "Uses their names", onClick = { naming = true })
                else Line("Link a chat name", onClick = { linking = true })
                if (state.groups.isNotEmpty()) Line("Together with others too", onClick = { joining = true })
                if (p.everyday && !state.everydayViaGroup) Line("Delete earlier history", onClick = { forgetting = true })
            }
            Line(if (p.isGroup) "Separate them" else "Remove ${p.name}", onClick = { removing = true })
        }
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
            if (senders.isEmpty()) Text("No unknown names yet. They appear here when someone writes to you in a chat app.")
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
        title = { Text(if (p.isGroup) "Separate them?" else "Remove ${p.name}?") },
        text = { Text(if (p.isGroup) "Everyone stays, each with their own goal and history." else "Deletes the goal and history here. The contact on your phone stays.") },
        confirmButton = { TextButton(onClick = act.remove) { Text(if (p.isGroup) "Separate" else "Remove") } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text("Cancel") } },
    )
}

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
