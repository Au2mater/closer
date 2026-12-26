package app.relate.ui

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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.relate.R
import app.relate.domain.nudge
import app.relate.domain.plural

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeContent(
    people: List<PersonState>?, unknown: Int, ready: Boolean,
    onAdd: () -> Unit, onOpen: (Long) -> Unit, onSetup: () -> Unit, onSettings: () -> Unit, onInbox: () -> Unit,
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
            people.isEmpty() -> Empty(ready, if (ready) onAdd else onSetup, Modifier.padding(inner))
            else -> LazyColumn(Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = inner.calculateTopPadding(), bottom = inner.calculateBottomPadding() + 96.dp)) {
                items(people, key = { it.person.id }) { PersonRow(it, onOpen) }
                if (!ready) item { Quiet("Finish setup", onSetup) }
                else if (unknown > 0) item { Quiet("Match ${plural(unknown, "chat name")}", onInbox) }
            }
        }
    }
}

@Composable
private fun Quiet(text: String, onClick: () -> Unit) =
    TextButton(onClick, Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { Text(text) }

@Composable
private fun Empty(ready: Boolean, onNext: () -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxSize().padding(40.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text("Who do you want to stay close to?", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(32.dp))
        Button(onClick = onNext) { Text(if (ready) "Add person" else "Get started") }
    }
}

fun PersonState.since() = when (val d = status.daysSince) { null -> "Not yet"; 0 -> "Today"; else -> plural(d, "day") }

@Composable
private fun PersonRow(state: PersonState, onOpen: (Long) -> Unit) {
    val due = state.status.isDue
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable { onOpen(state.person.id) }.padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        RingAvatar(state, 56.dp)
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            Text(state.person.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (due) Text(state.person.nudge(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = c.primary)
        }
        Spacer(Modifier.width(12.dp))
        Text(state.since(), style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
    }
}
