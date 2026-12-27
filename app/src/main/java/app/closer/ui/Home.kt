package app.closer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.closer.R
import app.closer.domain.Counts
import app.closer.domain.Occasion
import app.closer.domain.PersonState
import app.closer.domain.near
import app.closer.domain.nudge
import app.closer.domain.on
import app.closer.domain.plural
import app.closer.domain.resting
import app.closer.domain.shortDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeContent(
    people: List<PersonState>?, unknown: Int, ready: Boolean, canAdd: Boolean,
    onAdd: () -> Unit, onOpen: (Long) -> Unit, onSetup: () -> Unit, onSettings: () -> Unit, onInbox: () -> Unit,
    updating: Boolean, onUpdate: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(title = {}, actions = { IconButton(onClick = onSettings) { Glyph(R.drawable.ic_tune, "Settings") } })
        },
        floatingActionButton = {
            if (!people.isNullOrEmpty()) FloatingActionButton(onClick = onAdd, shape = CircleShape,
                elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp)) { Glyph(R.drawable.ic_add, "Add person") }
        },
    ) { inner ->
        when {
            people == null -> Unit
            people.isEmpty() -> Empty(ready, canAdd, onAdd, onSetup, Modifier.padding(inner))
            else -> PullToRefreshBox(updating, onUpdate, Modifier.padding(top = inner.calculateTopPadding()).fillMaxSize()) {
                // At the top, stay there when the order changes, instead of following whoever was first.
                val list = rememberLazyListState()
                Snapshot.withoutReadObservation { if (list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0) list.requestScrollToItem(0) }
                LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = inner.calculateBottomPadding() + 96.dp)) {
                    items(people, key = { it.person.id }) { PersonRow(it, onOpen) }
                    if (!ready) item { Quiet("Finish setup", onSetup) }
                    if (unknown > 0) item { Quiet("Match ${plural(unknown, "chat name")}", onInbox) }
                }
            }
        }
    }
}

@Composable
private fun Quiet(text: String, onClick: () -> Unit) =
    TextButton(onClick, Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { Text(text) }

@Composable
private fun Empty(ready: Boolean, canAdd: Boolean, onAdd: () -> Unit, onSetup: () -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxSize().padding(40.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text("Who do you want to stay close to?", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(32.dp))
        // Only contacts are needed to begin; the rest makes the app see more.
        if (canAdd) Button(onClick = onAdd) { Text("Add person") } else Button(onClick = onSetup) { Text("Get started") }
        if (canAdd && !ready) TextButton(onClick = onSetup, Modifier.padding(top = 8.dp)) { Text("Finish setup") }
    }
}

fun PersonState.since() = if (person.paused) "Paused" else if (person.everyday) "Everyday" else if (unknown) "" else when (val d = status.daysSince) { null -> when (person.counts) { Counts.ANY -> if (needed > 1) "Not together" else if (events.isNotEmpty()) "Nothing counted" else "Over a year"; Counts.CALLS -> "No call"; Counts.VISITS -> "No visit" }; 0 -> "Today"; else -> plural(d, "day") }

private fun PersonState.nearText(o: Occasion) = "${if (person.isGroup) o.title(o.person.name.substringBefore(' ')) else o.label} · ${o.on(status.today)}"

@Composable
private fun PersonRow(state: PersonState, onOpen: (Long) -> Unit) {
    val due = state.status.isDue
    val invite = due && !resting(state.person, state.status)
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable { onOpen(state.person.id) }.padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        RingAvatar(state, 56.dp)
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            Text(state.person.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val near = state.near
            val planned = state.planned?.takeIf { due }
            if (near?.date == state.status.today) Text(state.nearText(near), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = c.primary)
            else if (state.toConfirm != null) Text("Did you meet?", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = c.primary)
            else if (planned != null) Text("Planned: ${shortDate(planned.date, state.status.today)}", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            else if (invite || state.waiting) Text(if (state.waiting) "They wrote last" else state.person.nudge(), style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (invite) FontWeight.Medium else null, color = if (invite) c.primary else c.onSurfaceVariant)
            else if (near != null) Text(state.nearText(near), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Text(state.since(), style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
    }
}
