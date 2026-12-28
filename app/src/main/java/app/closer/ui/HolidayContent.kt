package app.closer.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.closer.domain.Holiday
import app.closer.domain.PersonState
import app.closer.domain.greetedOn
import app.closer.domain.joinPeople
import app.closer.domain.nextText
import java.time.LocalDate

/** The holidays, soonest first, and whom the user greets on them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HolidaysContent(people: List<PersonState>, today: LocalDate, region: String, onOpen: (Holiday) -> Unit, onBack: () -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text("Holidays") }, navigationIcon = { BackButton(onBack) }) }) { inner ->
        LazyColumn(Modifier.padding(inner)) {
            items(Holiday.entries.sortedBy { it.next(today, region) }, key = { it.name }) { h ->
                val greeted = people.filter { h in it.person.greetedOn }
                Line(h.label, if (greeted.isEmpty()) "Nobody" else joinPeople(greeted), onClick = { onOpen(h) }) {
                    Text(h.nextText(today, region), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Everyone who can be greeted on this holiday. The same choice as on their own pages. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HolidayContent(holiday: Holiday, people: List<PersonState>, onGreet: (Long, Boolean) -> Unit, onBack: () -> Unit) {
    // Someone in a group is greeted with it, unless chosen alone. They stay in the list while it is open, in case that was a slip.
    val alone = remember(holiday) { people.filter { !it.person.isGroup && holiday in it.person.greetedOn }.map { it.person.id }.toSet() }
    val shown = people.filter { if (holiday.personal) !it.person.isGroup else it.listed || it.person.id in alone }
    Scaffold(topBar = { TopAppBar(title = { Text(holiday.label) }, navigationIcon = { BackButton(onBack) }) }) { inner ->
        LazyColumn(Modifier.padding(inner)) {
            item {
                Text(if (shown.isEmpty()) "Add someone first, on the home screen." else "Who do you want to say hello to on the day?", Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(shown, key = { it.person.id }) { s ->
                SwitchLine(s.person.name, if (s.person.paused) "Paused" else null, holiday in s.person.greetedOn) { onGreet(s.person.id, it) }
            }
        }
    }
}
