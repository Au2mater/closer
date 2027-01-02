package app.closer.ui

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.closer.R
import app.closer.domain.CalendarChoice
import app.closer.domain.Entry
import app.closer.domain.Kind
import app.closer.domain.MAX_GOAL_DAYS
import app.closer.domain.PersonState
import app.closer.domain.say
import app.closer.domain.shortDate
import java.time.LocalDate

/** Choosing the entry someone belongs to: one that is over becomes a meeting, or a call from afar, one to come becomes a plan. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarContent(
    state: PersonState, entries: List<Entry>?, past: Boolean, now: Long, allowed: Boolean,
    onNew: () -> Unit, onPick: (Entry, List<Long>, Kind) -> Unit, onUnpick: (Entry) -> Unit, onAllow: () -> Unit, onCalendars: () -> Unit, onBack: () -> Unit, onHello: (LocalDate) -> Unit = {},
) {
    val today = state.status.today
    var search by rememberSaveable { mutableStateOf("") }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Entry?>(null) }
    val since = state.person.everydaySince?.let(LocalDate::ofEpochDay)
    val all = remember(entries, past) {
        if (entries == null) emptyList()
        else if (past) entries.filter { it.end <= now && (since == null || it.date(state.zone) >= since) }.sortedByDescending { it.begin }
        else entries.filter { it.end > now }.sortedBy { it.begin }.distinctBy { it.series }
    }
    val chosen = if (past) state.events.map { it.sourceKey }.toSet() else state.plans.map { it.entry.key }.toSet()
    Scaffold(topBar = { TopAppBar(title = { Text(if (past) (if (state.person.apart) say("When were you in touch?", "Hvornår var I i kontakt?") else say("When did you meet?", "Hvornår så I hinanden?")) else say("Plan", "Planlæg")) }, navigationIcon = { BackButton(onBack) },
        actions = { if (allowed) TextButton(onClick = onCalendars) { Text(say("Calendars", "Kalendere")) } }) }) { inner ->
        LazyColumn(Modifier.padding(inner).consumeWindowInsets(inner).imePadding()) {
            if (!past && state.canGreet) item {
                Line(say("Say hello", "Sig hej"), say("Choose a day, and Closer reminds you", "Vælg en dag, så minder Closer dig om det"), onClick = { choosing = true }) {
                    state.helloDay?.let { Text(shortDate(it, today), color = MaterialTheme.colorScheme.primary) }
                }
            }
            if (!past) item { Line(say("New event", "Ny aftale"), say("Opens your calendar", "Åbner din kalender"), onClick = onNew) { Glyph(R.drawable.ic_add, null) } }
            if (!allowed) item { Line(say("Allow access to your calendar", "Giv adgang til din kalender"), say("To choose an event, and to remember whom a new one is with", "Så kan du vælge en aftale, og Closer husker hvem den er med"), onClick = onAllow) }
            else if (entries == null) Unit
            else if (all.isEmpty()) item { Line(if (past && since != null) say("Nothing in your calendar since you started seeing each other every day", "Der er ingen aftaler i din kalender siden I begyndte at ses hver dag") else if (past) say("Nothing in your calendar from the past year", "Der er ingen aftaler i din kalender fra det seneste år") else say("Nothing coming up in your calendar", "Der er ingen kommende aftaler i din kalender")) }
            else item {
                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), singleLine = true, placeholder = { Text(say("Search", "Søg")) })
            }
            items(all.filter { it.title.contains(search.trim(), ignoreCase = true) }, key = { it.key }) { e ->
                val on = e.key in chosen
                Line(e.title.ifBlank { say("No title", "Uden titel") }, shortDate(e.date(state.zone), today), onClick = if (on && past) null else ({
                    if (on) onUnpick(e) else if (past && (state.members.isNotEmpty() || state.person.apart)) picked = e else onPick(e, listOf(state.person.id), Kind.MEET)
                })) { if (on) Glyph(R.drawable.ic_check, say("Chosen", "Valgt")) }
            }
        }
    }
    // Today needs no plan.
    if (choosing) today.plusDays(1).let { first ->
        DateDialog(state.helloDay?.takeIf { it >= first } ?: first, first, today.plusDays(MAX_GOAL_DAYS.toLong()), onDismiss = { choosing = false }) { choosing = false; onHello(it) }
    }
    picked?.let { e ->
        LogDialog(today, listOfNotNull((Kind.CALL to say("We talked", "Vi talte sammen")).takeIf { state.person.apart }, Kind.MEET to say("We met", "Vi sås")), state.members.map { it.person }, state.needed, null, e, null, onDismiss = { picked = null }) { kind, _, who -> picked = null; onPick(e, who.ifEmpty { listOf(state.person.id) }, kind) }
    }
}

/** Which of the phone's calendars to read. Those that others share start out off. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarsContent(calendars: List<CalendarChoice>?, onUse: (Long, Boolean) -> Unit, onBack: () -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text(say("Calendars", "Kalendere")) }, navigationIcon = { BackButton(onBack) }) }) { inner ->
        LazyColumn(Modifier.padding(inner)) {
            items(calendars.orEmpty(), key = { it.id }) { c ->
                val sub = listOfNotNull(c.account.takeIf { it != c.name && it.isNotBlank() }, say("View only", "Kun til visning").takeIf { !c.own }, say("Not synced to this phone", "Ikke synkroniseret med telefonen").takeIf { !c.own && !c.synced })
                SwitchLine(c.name, sub.joinToString(" · ").ifEmpty { null }, c.on) { onUse(c.id, it) }
            }
            if (calendars != null) item {
                Text(say("Is one missing? Closer can only show calendars that are on this phone, so turn it on in your calendar app first.", "Mangler der en? Closer kan kun vise kalendere der er på telefonen, så slå den til i din kalenderapp først."), Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
