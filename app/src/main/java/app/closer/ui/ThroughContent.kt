package app.closer.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.closer.domain.PersonState
import app.closer.domain.say

/** Behind the plus button. */
@Composable
fun AddDialog(onContact: () -> Unit, onThrough: () -> Unit, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(say("Who do you want to stay close to?", "Hvem vil du gerne holde kontakten med?")) },
    text = {
        Column {
            FilledTonalButton(onContact, Modifier.fillMaxWidth()) { Text(say("Someone in my contacts", "Fra mine kontakter")) }
            FilledTonalButton(onThrough, Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(say("Someone without a phone", "En person uden telefon"))
                    Text(say("A child, for example", "For eksempel et barn"), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    },
    confirmButton = { TextButton(onDismiss) { Text(say("Cancel", "Annuller")) } },
)

/** Their contact was deleted, or is another one on a new phone. */
@Composable
fun NoContactDialog(name: String, onSave: () -> Unit, onPick: () -> Unit, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(say("Closer can't find $name in your contacts", "Closer kan ikke finde $name i dine kontakter")) },
    text = {
        Column {
            Text(say("Their birthday and number are kept there.", "Fødselsdag og nummer gemmes på kontakten."), Modifier.padding(bottom = 16.dp))
            FilledTonalButton(onSave, Modifier.fillMaxWidth()) { Text(say("Save a new contact", "Gem en ny kontakt")) }
            FilledTonalButton(onPick, Modifier.fillMaxWidth().padding(top = 4.dp)) { Text(say("Choose from contacts", "Vælg fra kontakter")) }
        }
    },
    confirmButton = { TextButton(onDismiss) { Text(say("Cancel", "Annuller")) } },
)

/** Instead of someone through whom to reach others. */
internal val nobody get() = say("Nobody in particular", "Ingen bestemt")

/** People to add to the phone's contacts: what they are called, and who to ask about seeing them. Not their age, nor how they are related. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThroughContent(
    /** Who can be chosen, by name. */ people: List<PersonState>, /** Picked from the contacts, not here yet. */ picked: String?,
    onPick: () -> Unit, onUnpick: () -> Unit, onBack: () -> Unit, /** With 0 for nobody, or for whoever was picked. */ onDone: (List<String>, Long) -> Unit,
) {
    var names by rememberSaveable { mutableStateOf(listOf("")) }
    var via by rememberSaveable { mutableStateOf(0L) }
    val scroll = rememberScrollState()
    Scaffold(
        topBar = { TopAppBar(title = { Text(say("Someone without a phone", "En person uden telefon")) }, navigationIcon = { BackButton(onBack) }) },
        // Always in sight, also with many people to choose from, and above the keyboard.
        bottomBar = {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (scroll.canScrollForward) HorizontalDivider()
                Button({ onDone(names.map { it.trim() }.filter { it.isNotEmpty() }, if (picked == null) via else 0) }, Modifier.padding(vertical = 12.dp),
                    enabled = names.any { it.isNotBlank() }) { Text(say("Next", "Næste")) }
            }
        },
    ) { inner ->
        Column(Modifier.padding(inner).consumeWindowInsets(inner).verticalScroll(scroll)) {
            names.forEachIndexed { i, name ->
                OutlinedTextField(name, { names = names.toMutableList().apply { set(i, it) } }, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp), singleLine = true,
                    label = { Text(say("Name", "Navn")) }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
            }
            // Brothers and sisters, usually. They share a row.
            TextButton({ names = names + "" }, Modifier.padding(horizontal = 12.dp), enabled = names.none { it.isBlank() }) { Text(say("Add another name", "Tilføj et navn mere")) }
            Text(say("Saved to your contacts. A birthday can be added next.", "Gemmes i dine kontakter. Du kan tilføje fødselsdag bagefter."), Modifier.padding(horizontal = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            Text(say("Who do you reach them through?", "Hvem kontakter du i stedet?"), Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Column(Modifier.padding(horizontal = 24.dp)) {
                // Chosen from the start: it is only for the buttons, and there may be two parents, or a grandmother where you all meet.
                Choice(nobody, picked == null && via == 0L) { onUnpick(); via = 0 }
                if (picked != null) Choice(picked, true) {}
                for (p in people) Choice(p.person.name, picked == null && p.person.id == via) { onUnpick(); via = p.person.id }
            }
            TextButton(onPick, Modifier.padding(horizontal = 12.dp)) { Text(say("Someone else", "En anden")) }
        }
    }
}
