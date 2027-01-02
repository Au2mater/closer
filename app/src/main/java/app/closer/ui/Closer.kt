package app.closer.ui

import app.closer.data.has
import app.closer.domain.Access
import android.Manifest.permission.READ_CONTACTS
import android.Manifest.permission.WRITE_CONTACTS
import android.content.Intent
import android.provider.ContactsContract.Contacts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import app.closer.domain.Holiday
import app.closer.domain.alongside
import app.closer.domain.greetOn
import app.closer.domain.say
import app.closer.domain.usualHolidays
import app.closer.domain.warmUp
import app.closer.notify.callIntent
import app.closer.notify.openFirst
import app.closer.notify.planIntent
import kotlinx.serialization.Serializable
import java.time.MonthDay

@Serializable data object Home : NavKey
@Serializable data object Setup : NavKey
@Serializable data object Settings : NavKey
@Serializable data class PersonScreen(val id: Long) : NavKey
@Serializable data class CalendarScreen(val id: Long, val past: Boolean) : NavKey
@Serializable data object CalendarsScreen : NavKey
@Serializable data object HolidaysScreen : NavKey
@Serializable data class HolidayScreen(val holiday: Holiday) : NavKey
/** For people without a phone. */
@Serializable data object ThroughScreen : NavKey
@Serializable data class GoalScreen(val id: Long, val isNew: Boolean) : NavKey

@Composable
fun Closer(model: MainViewModel) {
    val stack = rememberNavBackStack(Home)
    val people by model.people.collectAsStateWithLifecycle()
    val senders by model.senders.collectAsStateWithLifecycle()
    val hour by model.hour.collectAsStateWithLifecycle()
    val opened by model.opened.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    val off by model.off.collectAsStateWithLifecycle()
    val hello by model.hello.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }

    LaunchedEffect(opened) {
        opened?.let { while (stack.size > 1) stack.removeAt(stack.lastIndex); if (it != 0L) stack.add(PersonScreen(it)); model.opened.value = null }
    }
    /** Already noted; words are an extra, so nothing is in the way of leaving it at that. */
    val noted by model.noted.collectAsStateWithLifecycle()
    var describing by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(noted) {
        noted?.let {
            if (snackbar.showSnackbar(say("Noted", "Noteret"), say("Add a few words", "Tilføj et par ord"), duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) describing = it
            model.noted.value = null
        }
    }
    LaunchedEffect(message) { message?.let { snackbar.showSnackbar(it); model.message.value = null } }

    /** While choosing a contact: whom they come with, or null when simply adding someone. */
    var joining by rememberSaveable { mutableStateOf<Long?>(null) }
    /** While choosing a contact for something else: through whom to reach this person, 0 if they are still to be added, as is their choice. */
    var between by rememberSaveable { mutableStateOf<Long?>(null) }
    /** Through whom to reach someone still to be added, as picked: the contact and its name. */
    var picked by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }
    /** While choosing a contact for someone whose own was not found. */
    var relinking by rememberSaveable { mutableStateOf<Long?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    fun showGroup(id: Long) { stack.removeAll { it is GoalScreen || it is PersonScreen }; stack.add(PersonScreen(id)); stack.add(GoalScreen(id, false)) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { uri ->
        val with = joining
        val via = between
        val lost = relinking
        joining = null; between = null; relinking = null
        if (lost != null) uri?.let { model.saveContact(lost, it) {} }
        else if (via != null) uri?.let { if (via == 0L) model.nameOf(it) { name -> picked = "$it" to name } else model.reachThrough(via, it) }
        else if (uri != null && with != null) model.join(with, uri, ::showGroup)
        else if (uri != null) model.add(uri) { id, isNew ->
            // After the goal comes their page, to say hello from right away.
            stack.add(PersonScreen(id))
            if (isNew) stack.add(GoalScreen(id, true))
        }
    }

    // Reading the picked contact needs access, which can have been withdrawn.
    val askContacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) pick.launch(null) else { joining = null; between = null; relinking = null; stack.add(Setup) }
    }
    fun pickContact() { if (context.has(READ_CONTACTS)) pick.launch(null) else askContacts.launch(READ_CONTACTS) }

    /** What waits while Android asks whether Closer may save contacts. It does not ask again if reading them is allowed. */
    var toSave by rememberSaveable { mutableStateOf<ToSave?>(null) }
    fun show(contact: android.net.Uri) { if (!openContact(context, contact)) model.message.value = say("Could not open the contact.", "Kunne ikke åbne kontakten.") }
    val unsaved by model.unsaved.collectAsStateWithLifecycle()
    LaunchedEffect(unsaved) {
        unsaved?.let {
            if (snackbar.showSnackbar(notSaved, say("Open contact", "Åbn kontakt"), duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) model.contact(it, ::show)
            model.unsaved.value = null
        }
    }
    fun save(s: ToSave) = when {
        s.names != null -> model.addThrough(s.names, s.id, picked?.first?.let(android.net.Uri::parse)) { id -> back(); stack.add(PersonScreen(id)); stack.add(GoalScreen(id, true)) }
        s.day != null -> { model.setBirthday(s.id, MonthDay.parse(s.day)); Unit }
        else -> { model.contact(s.id, ::show); Unit }
    }
    fun maySave() = context.has(READ_CONTACTS) && context.has(WRITE_CONTACTS)
    val askSave = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val s = toSave
        toSave = null
        if (!maySave()) { model.message.value = say("Closer needs your contacts for that.", "Det kræver adgang til dine kontakter."); stack.add(Setup) } else if (s != null) save(s)
    }
    fun saving(s: ToSave) { if (maySave()) save(s) else { toSave = s; askSave.launch(arrayOf(READ_CONTACTS, WRITE_CONTACTS)) } }

    Surface(Modifier.fillMaxSize()) {
        Box {
            NavDisplay(stack, onBack = ::back, entryProvider = entryProvider {
                entry<Home> {
                    val setup = rememberSetup()
                    HomeContent(people?.filter { it.listed }, model.card.collectAsStateWithLifecycle().value, setup.essentialsDone(off), setup.contacts, onAdd = { adding = true }, onOpen = { stack.add(PersonScreen(it)) },
                        onSetup = { stack.add(Setup) }, onSettings = { stack.add(Settings) },
                        updating = model.updating.collectAsStateWithLifecycle().value, onUpdate = model::update,
                        act = HomeActions(message = { to, then -> model.messaging(to, then) { ways -> openFirst(context, ways) } }, call = { phone, then -> if (open(context, callIntent(phone))) then() },
                            plan = { stack.add(CalendarScreen(it, false)) }, answer = { plan, id, who, kind -> model.answer(plan, id, who, kind) }, notToday = { model.notToday(it) }, greeting = { model.greeting(it) }, skip = { o, id -> model.skipHoliday(o, id) }, closed = { model.closed(it) }, shown = { model.shown(it) }))
                }
                entry<Setup> { SetupContent(rememberSetup(), off, model.beeperRead.collectAsStateWithLifecycle(true).value, onUse = model::use, onChanged = model::refresh, onCalendars = { stack.add(CalendarsScreen) }, onBack = ::back) }
                entry<Settings> {
                    SettingsContent(hour, model::setHour, model::export, model::import, onSetup = { stack.add(Setup) }, onBack = ::back, onHolidays = { stack.add(HolidaysScreen) })
                }
                entry<HolidaysScreen> { HolidaysContent(people.orEmpty(), model.day, model.region, onOpen = { stack.add(HolidayScreen(it)) }, onBack = ::back) }
                // Waits for the people, since who is in the list is settled when it opens.
                entry<HolidayScreen> { key -> people?.let { all -> HolidayContent(key.holiday, all, onGreet = { id, on -> model.edit(id) { greetOn(key.holiday, on) } }, onBack = ::back) } ?: Gone(::back) }
                entry<ThroughScreen> {
                    ThroughContent(people.orEmpty().filter { !it.person.isGroup && !it.person.through }, picked?.second, onPick = { between = 0; pickContact() }, onUnpick = { picked = null }, onBack = ::back) { names, via ->
                        saving(ToSave(via, names = names))
                    }
                }
                entry<PersonScreen> { key ->
                    people?.firstOrNull { it.person.id == key.id }?.let { p ->
                        PersonContent(p, onMessage = { model.messaging(it, { if (p.person.through || p.lead.person.everyday) model.askedVia(key.id) }) { ways -> openFirst(context, ways) } }, warmUp = warmUp(p.person, people.orEmpty().filter { it.listed && p.members.none { member -> member.person.id == it.person.id } }.map { it.person to it.status }), onOpen = { stack.add(PersonScreen(it)) },
                            onPause = { model.pause(key.id, it) }, onRelax = { model.relax(key.id) },
                            onAnswer = { plan, who, kind -> model.answer(plan, key.id, who, kind) }, onNotThem = { model.setAbout(it.entry, key.id, false) }, onNoHello = { model.helloOn(key.id, null) },
                            onPlan = { stack.add(CalendarScreen(key.id, false)) }, onFromCalendar = { stack.add(CalendarScreen(key.id, true)) }, onLog = { kind, date, who -> model.log(who, kind, date) }, onDeleteEvent = { model.deleteEvent(it, p.own) }, onNote = { e, words -> model.note(e.sourceKey, words) },
                            onGoal = { stack.add(GoalScreen(key.id, false)) }, onBack = ::back, region = model.region, onEdit = { model.edit(key.id, it) },
                            onStay = { model.edit(key.id) { copy(climb = false) } }, onAfar = { model.edit(key.id) { copy(afar = true) } },
                            alongside = p.alongside(people.orEmpty()), onCalled = { if (p.person.through || p.lead.person.everyday) model.askedVia(key.id) },
                            // Once, with the first person of all.
                            explainRing = people?.size == 1 && !p.person.everyday && !p.person.paused && p.person.created == p.status.today.toEpochDay())
                    } ?: Gone(::back)
                }
                entry<CalendarScreen> { key ->
                    val agenda by model.agenda.collectAsStateWithLifecycle()
                    people?.firstOrNull { it.person.id == key.id }?.let { p ->
                        CalendarContent(p, agenda.entries.takeIf { agenda.loaded }, key.past, model.now, rememberSetup().calendar && Access.CALENDAR !in off,
                            onNew = { back(); model.creatingFor(key.id) { open(context, planIntent(p.person.name)) } },
                            onPick = { e, who, kind -> back(); if (key.past) model.met(e, who, kind) else model.setAbout(e, key.id, true) }, onUnpick = { model.setAbout(it, key.id, false) },
                            onAllow = { stack.add(Setup) }, onCalendars = { stack.add(CalendarsScreen) }, onBack = ::back, onHello = { back(); model.helloOn(key.id, it) })
                    } ?: Gone(::back)
                }
                entry<CalendarsScreen> {
                    val agenda by model.agenda.collectAsStateWithLifecycle()
                    CalendarsContent(agenda.calendars.takeIf { agenda.loaded }, model::useCalendar, onBack = ::back)
                }
                entry<GoalScreen> { key ->
                    people?.firstOrNull { it.person.id == key.id }?.let { p ->
                        GoalContent(p, senders, people.orEmpty().filter { !it.person.isGroup && it.person.id != key.id && p.members.none { member -> member.person.id == it.person.id } }, key.isNew, GoalActions(
                            edit = { model.edit(key.id, it) }, everyday = { model.everyday(key.id, it) }, together = { model.together(key.id, it) },
                            deleteHistory = { model.deleteHistory(key.id) }, link = { model.link(it, key.id) }, unlink = model::unlink,
                            join = { model.join(key.id, it, ::showGroup) }, joinNew = { joining = key.id; pickContact() },
                            leave = { model.leave(key.id, it) }, open = { stack.add(PersonScreen(it)) },
                            via = { model.reachThrough(key.id, it) }, viaNew = { between = key.id; pickContact() }, contact = { saving(ToSave(it.id)) }, birthday = { p, day -> saving(ToSave(p.id, day = "$day")) }, phoneNow = { p -> model.phoneNow(p.id) { saving(ToSave(p.id)) } },
                            remove = { stack.removeAll { it is GoalScreen || it is PersonScreen }; model.remove(key.id) }, back = ::back),
                            region = model.region, usual = usualHolidays(people.orEmpty().map { it.person }.filter { it.id != key.id }))
                    } ?: Gone(::back)
                }
            })
            // Goes away by itself if it turns up meanwhile.
            hello?.let { h -> people?.firstOrNull { it.person.id == h.id }?.takeIf { p -> p.events.none { it.time >= h.at } }?.let { p ->
                HelloDialog(p.person.name) { yes -> model.saidHello(h, yes) }
            } }
            model.missing.collectAsStateWithLifecycle().value?.let { m -> NoContactDialog(m.name, onSave = { model.saveContact(m.id, null, ::show) }, onPick = { relinking = m.id; pickContact() }) { model.missing.value = null } }
            // Gone if the entry is.
            describing?.let { key -> people?.firstNotNullOfOrNull { p -> p.events.firstOrNull { it.sourceKey == key } } }?.let { e ->
                NoteDialog(say("What did you do?", "Hvad gjorde du?"), null, e.note, onSave = { describing = null; model.note(e.sourceKey, it) }, onDismiss = { describing = null })
            }
            if (adding) AddDialog(onContact = { adding = false; pickContact() }, onThrough = { adding = false; picked = null; stack.add(ThroughScreen) }, onDismiss = { adding = false })
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding())
        }
    }
}

/** New people by name, with [id] as whom to reach them through. Or else about the person with that [id]: a birthday, or just their contact. */
private data class ToSave(val id: Long, val names: List<String>? = null, val day: String? = null) : java.io.Serializable

/** To change it, or else to look at it: not every Contacts app takes the first. */
private fun openContact(c: android.content.Context, contact: android.net.Uri) = listOf(Intent.ACTION_EDIT, Intent.ACTION_VIEW).any { action ->
    try { c.startActivity(Intent(action).setDataAndType(contact, Contacts.CONTENT_ITEM_TYPE).putExtra("finishActivityOnSaveCompleted", true)); true }
    catch (e: android.content.ActivityNotFoundException) { false } catch (e: SecurityException) { false }
}

/** While someone is loading, or after they were merged into someone else: always a way back. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Gone(onBack: () -> Unit) = TopAppBar(title = {}, navigationIcon = { BackButton(onBack) })
