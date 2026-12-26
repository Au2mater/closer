package app.relate.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import app.relate.domain.warmUp
import kotlinx.serialization.Serializable

@Serializable data object Home : NavKey
@Serializable data object Setup : NavKey
@Serializable data object Settings : NavKey
@Serializable data object Inbox : NavKey
@Serializable data class PersonScreen(val id: Long) : NavKey
@Serializable data class GoalScreen(val id: Long, val isNew: Boolean) : NavKey

@Composable
fun Relate(model: MainViewModel) {
    val stack = rememberNavBackStack(Home)
    val people by model.people.collectAsStateWithLifecycle()
    val senders by model.senders.collectAsStateWithLifecycle()
    val hour by model.hour.collectAsStateWithLifecycle()
    val opened by model.opened.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }

    LaunchedEffect(opened) {
        opened?.let { while (stack.size > 1) stack.removeAt(stack.lastIndex); stack.add(PersonScreen(it)); model.opened.value = null }
    }
    LaunchedEffect(message) { message?.let { snackbar.showSnackbar(it); model.message.value = null } }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { uri ->
        if (uri != null) model.add(uri) { id, isNew -> stack.add(if (isNew) GoalScreen(id, true) else PersonScreen(id)) }
    }

    Surface(Modifier.fillMaxSize()) {
        Box {
            NavDisplay(stack, onBack = ::back, entryProvider = entryProvider {
                entry<Home> {
                    val setup = rememberSetup()
                    HomeContent(people, senders.size, setup.essentialsDone, setup.contacts, onAdd = { pick.launch(null) }, onOpen = { stack.add(PersonScreen(it)) },
                        onSetup = { stack.add(Setup) }, onSettings = { stack.add(Settings) }, onInbox = { stack.add(Inbox) })
                }
                entry<Setup> { SetupContent(rememberSetup(), onChanged = model::refresh, onBack = ::back) }
                entry<Settings> {
                    SettingsContent(hour, model::setHour, model::export, model::import, onSetup = { stack.add(Setup) }, onBack = ::back)
                }
                entry<Inbox> { InboxContent(senders, people.orEmpty(), model::link, model::ignore, onBack = ::back) }
                entry<PersonScreen> { key ->
                    people?.firstOrNull { it.person.id == key.id }?.let { p ->
                        PersonContent(p, warmUp(p.person, people.orEmpty().map { it.person to it.status }), onOpen = { stack.add(PersonScreen(it)) },
                            onPause = { model.pause(key.id, it) }, onRelax = { model.relax(key.id) }, onLog = { kind, date -> model.log(key.id, kind, date) }, onDeleteEvent = model::deleteEvent,
                            onGoal = { stack.add(GoalScreen(key.id, false)) }, onBack = ::back)
                    }
                }
                entry<GoalScreen> { key ->
                    people?.firstOrNull { it.person.id == key.id }?.let { p ->
                        GoalContent(p, senders, key.isNew, onEdit = { model.edit(key.id, it) },
                            onEveryday = { model.everyday(key.id, it) }, onTogether = { model.together(key.id, it) }, onDeleteHistory = { model.deleteHistory(key.id) },
                            onRemove = { stack.removeAll { it is GoalScreen || it is PersonScreen }; model.remove(key.id) },
                            onLink = { model.link(it, key.id) }, onUnlink = model::unlink, onBack = ::back)
                    }
                }
            })
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        }
    }
}
