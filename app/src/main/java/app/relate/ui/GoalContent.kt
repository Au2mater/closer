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
import androidx.compose.ui.unit.dp
import app.relate.R
import app.relate.domain.Counts
import app.relate.domain.GoalMode
import app.relate.domain.Identity
import app.relate.domain.IdentityKind
import app.relate.domain.Origin
import app.relate.domain.Person
import app.relate.domain.Sender
import app.relate.domain.nameLikeness
import app.relate.domain.plural

/** Starting points for someone new. Our judgement, not research, which gives no right number. */
private val starts = listOf("Close friend" to 14, "Family" to 30, "Friend" to 60)

/** Every change is saved as it is made. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoalContent(
    state: PersonState, senders: List<Sender>, isNew: Boolean,
    onSave: (Person) -> Unit, onRemove: () -> Unit, onLink: (Sender) -> Unit, onUnlink: (Identity) -> Unit, onBack: () -> Unit,
) {
    val p = state.person
    var mode by rememberSaveable { mutableStateOf(p.goalMode) }
    var days by rememberSaveable { mutableStateOf(p.goalDays) }
    var counts by rememberSaveable { mutableStateOf(p.counts) }
    var incoming by rememberSaveable { mutableStateOf(p.countIncoming) }
    var start by rememberSaveable { mutableStateOf<String?>(null) }
    var more by rememberSaveable { mutableStateOf(false) }
    var linking by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    fun save() = onSave(p.copy(goalMode = mode, goalDays = days, counts = counts, countIncoming = incoming, snoozeUntil = null, reminders = 0))
    fun pickDays(n: Int, from: String? = null) { days = n; start = from; if (mode == GoalMode.NONE) mode = GoalMode.MAX; save() }

    Scaffold(topBar = { TopAppBar(title = { Text(p.name) }, navigationIcon = { BackButton(onBack) }) }) { inner ->
        Column(Modifier.padding(inner).verticalScroll(rememberScrollState())) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (mode != GoalMode.NONE) Text("Be in touch every", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                if (mode == GoalMode.NONE) Text("No goal", Modifier.padding(vertical = 2.dp), style = MaterialTheme.typography.displaySmall)
                else Stepper(plural(days, "day"), "Fewer days", "More days",
                    if (days > 1) ({ pickDays(days - 1) }) else null, if (days < 999) ({ pickDays(days + 1) }) else null, big = true)
                Spacer(Modifier.height(16.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    if (isNew) for ((label, n) in starts)
                        FilterChip(start == label, { pickDays(n, label) }, { Text(label) })
                    else for (n in listOf(7, 14, 30, 90))
                        FilterChip(mode != GoalMode.NONE && days == n, { pickDays(n) }, { Text("$n") })
                }
                if (isNew) Button(onClick = onBack, Modifier.padding(top = 24.dp)) { Text("Done") }
            }
            if (!more) TextButton(onClick = { more = true }, Modifier.align(Alignment.CenterHorizontally)) { Text("More options") }
            else {
                Segments("Goal", listOf(GoalMode.MAX to "At most", GoalMode.AVERAGE to "Average", GoalMode.NONE to "None"), mode) { mode = it; save() }
                Segments("What counts", listOf(Counts.ANY to "Anything", Counts.CALLS to "Calls", Counts.VISITS to "Visits"), counts) { counts = it; save() }
                if (counts == Counts.ANY) Row(
                    Modifier.fillMaxWidth().toggleable(incoming, role = Role.Switch) { incoming = it; save() }.heightIn(min = 64.dp).padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Count messages I receive", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(incoming, null)
                }
                for (i in state.watched.identities.filter { it.origin == Origin.USER && it.kind == IdentityKind.NAME })
                    Line(i.value, i.channel.label) { IconButton(onClick = { onUnlink(i) }) { Glyph(R.drawable.ic_close, "Unlink ${i.value}") } }
                Line("Link a chat name", onClick = { linking = true })
                Line("Remove ${p.name}", onClick = { removing = true })
            }
        }
    }

    if (linking) AlertDialog(
        onDismissRequest = { linking = false },
        title = { Text("Which one is ${p.name}?") },
        text = {
            if (senders.isEmpty()) Text("No unknown names yet. They appear here when someone writes to you in a chat app.")
            else Column(Modifier.verticalScroll(rememberScrollState())) {
                for (s in senders.sortedByDescending { nameLikeness(it.name, p.name) }) Column(
                    Modifier.fillMaxWidth().clickable { linking = false; onLink(s) }.padding(vertical = 10.dp)) {
                    Text(s.name, style = MaterialTheme.typography.bodyLarge)
                    Text(s.channel.label, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = { linking = false }) { Text("Close") } },
    )
    if (removing) AlertDialog(
        onDismissRequest = { removing = false },
        title = { Text("Remove ${p.name}?") },
        text = { Text("Deletes the goal and history here. The contact on your phone stays.") },
        confirmButton = { TextButton(onClick = onRemove) { Text("Remove") } },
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
