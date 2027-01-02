package app.closer.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.closer.app
import app.closer.data.Hello
import app.closer.data.Repository
import app.closer.domain.Access
import app.closer.domain.Direction
import app.closer.domain.Entry
import app.closer.domain.Event
import app.closer.domain.Identity
import app.closer.domain.Kind
import app.closer.domain.Occasion
import app.closer.domain.Person
import app.closer.domain.Plan
import app.closer.domain.Sender
import app.closer.domain.byName
import app.closer.domain.Card
import app.closer.domain.Stage
import app.closer.domain.card
import app.closer.domain.chooseStage
import app.closer.domain.danish
import app.closer.domain.say
import app.closer.domain.states
import app.closer.domain.withPlans
import app.closer.domain.withOccasions
import app.closer.notify.ChatWith
import app.closer.notify.Reminders
import app.closer.notify.ways
import app.closer.work.DailyCheck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.combineTransform
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.MonthDay

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.app
    private val repository = app.repository
    private val dao = repository.dao
    private val today = MutableStateFlow(repository.today())
    /** The names of groups are worked out with the people, so a change of language has to reach them. */
    private val spoken = MutableStateFlow(danish)

    /** A person to show, asked for by a reminder, or 0 for the home screen. */
    val opened = MutableStateFlow<Long?>(null)
    val message = MutableStateFlow<String?>(null)
    /** Someone whose birthday could not be saved on their contact, which can be opened instead. */
    val unsaved = MutableStateFlow<Long?>(null)
    /** Something the user just noted they did for someone, to add a few words to if they like. */
    val noted = MutableStateFlow<String?>(null)

    /** Null while loading. */
    val people = combine(dao.watchPeople(), dao.watchMemberships(), dao.watchEvents(), combine(today, spoken) { day, _ -> day },
        combine(repository.agenda, repository.dates, dao.watchSettings("${Repository.SKIPPED}%"), ::Triple)) { people, memberships, events, today, (agenda, dates, skipped) ->
        withOccasions(withPlans(states(people, memberships, events, today, app.clock.zone), agenda, app.clock.millis()), dates, today, repository.region(), repository.skipped(skipped)).sortedWith(byName)
    }.combine(dao.watchSettings("${Stage.ASIDE}%")) { states, rows ->
        val aside = Stage.of(rows).aside
        states.map { state -> aside[state.person.id]?.let { state.copy(asideUntil = it) } ?: state }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** False while the first look at a new day is still going on, or it would invite to someone you just saw. Not for long: nobody should wait. */
    private val settled = MutableStateFlow(false)
    val card = combineTransform(people, dao.watchSettings("${Stage.KEY}%"), settled) { people, rows, settled ->
        // Until then it stays as it was.
        if (people != null && settled) {
            val was = Stage.of(rows)
            emit(card(if (chooseStage(was, people) == was) was else repository.stage(people), people))
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null as Card?)
    fun notToday(id: Long) = run { repository.notToday(id); Reminders(app).cancel(id); clearAnswered() }
    fun helloOn(id: Long, day: LocalDate?) = run { repository.helloOn(id, day); clearAnswered() }
    fun skipHoliday(o: Occasion, id: Long) = run { repository.skipHoliday(o, id); Reminders(app).cancel(id); clearAnswered() }
    fun greeting(id: Long) = run { repository.greeting(id); clearAnswered() }
    val day get() = repository.today()
    val region get() = repository.region()
    fun shown(id: Long) = run { repository.shown(id) }
    fun closed(id: Long) = run { repository.closed(id) }

    val senders = dao.watchSenders().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val hour = dao.watchSetting(DailyCheck.HOUR).map { (it ?: DailyCheck.DEFAULT_HOUR).toInt() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DailyCheck.DEFAULT_HOUR.toInt())

    private fun newDay(): Boolean {
        val date = repository.today()
        if (date == today.value) return false
        settled.value = false
        today.value = date
        return true
    }

    fun refreshIfNewDay() {
        if (today.value != repository.today()) refresh()
    }

    fun refresh() {
        spoken.value = danish
        newDay()
        val reading = run { sync() }
        run {
            withTimeoutOrNull(1000) { reading.join() }
            // Or it would invite to someone there is a plan with.
            if (repository.readsCalendar()) withTimeoutOrNull(1500) { repository.agenda.first { it.loaded } }
            settled.value = true
        }
        // Not long after coming back, or it would interrupt something else.
        run { if (repository.wentToWrite()) { withTimeoutOrNull(2000) { reading.join() }; hello.value.let { if (it == null || repository.answered(it)) hello.value = repository.takeHello() } } }
    }

    /** Whom to ask about: "Did you say hello?" */
    val hello = MutableStateFlow<Hello?>(null)
    private var writing: Job? = null
    /** Opens the chat, if there is a way to, and [then] does the rest. */
    fun messaging(to: ChatWith, then: () -> Unit = {}, open: (List<Intent>) -> Boolean) {
        if (writing?.isActive != true) writing = run { if (open(withContext(Dispatchers.IO) { to.ways(app) })) { repository.messaging(to.id); then() } }
    }
    fun saidHello(h: Hello, yes: Boolean) {
        hello.value = null
        if (yes) log(listOf(h.id), Kind.TEXT, java.time.Instant.ofEpochMilli(h.at).atZone(app.clock.zone).toLocalDate())
    }

    /** Only while the user asked for it by pulling down; the app also updates by itself, quietly. */
    val updating = MutableStateFlow(false)
    private var pull: Job? = null

    fun update() {
        if (updating.value) return
        updating.value = true
        val dayChanged = newDay()
        // A provider can block even after coroutine cancellation. Give the read its own viewModelScope
        // job and bound only the UI wait, including time queued behind an automatic sync.
        val existing = pull?.takeIf { it.isActive && !dayChanged }
        val work = existing ?: run {
            if (dayChanged) sync() else {
                repository.refreshActivity()
                clearAnswered()
            }
        }.also { pull = it }
        run {
            try {
                withTimeoutOrNull(8_000) {
                    // Let Compose observe even a fast pull. A repeat need not wait another eight seconds.
                    launch { awaitFrame(); awaitFrame() }
                    if (existing == null) work.join()
                }
                if (work.isActive) message.compareAndSet(null, say("Still updating in the background.", "Opdaterer stadig i baggrunden."))
            } finally {
                updating.value = false
                settled.value = true
            }
        }
    }

    fun add(picked: Uri, then: (Long, Boolean) -> Unit) = run {
        val added = repository.add(picked)
        if (added == null) message.value = say("Could not read that contact.", "Kontakten kunne ikke læses.")
        else {
            then(added.first, added.second)
            sync()
        }
    }

    fun nameOf(picked: Uri, then: (String) -> Unit) = run { if (!refused(picked)) repository.nameOf(picked)?.let(then) ?: unreadable() }
    private suspend fun refused(picked: Uri, id: Long = 0) = repository.cannotBeBetween(picked, id)?.also { message.value = say("$it is someone without a phone.", "$it har ikke selv en telefon.") } != null
    private fun unreadable() { message.value = say("Could not read that contact.", "Kontakten kunne ikke læses.") }
    /** People without a phone, reached through [via], or through a contact who is not here yet. */
    fun addThrough(names: List<String>, via: Long, picked: Uri?, then: (Long) -> Unit) {
        // A second tap while the contact is being read would add them twice.
        if (adding?.isActive != true) adding = run {
            val between = if (picked == null) via else repository.addBetween(picked)
            if (between == null) unreadable()
            else repository.addThrough(names, between)?.let(then) ?: run { message.value = notSaved }
            if (picked != null) run { sync() }
        }
    }
    private var adding: Job? = null
    fun reachThrough(id: Long, via: Long?) = run { repository.reachThrough(id, via); sync() }
    fun reachThrough(id: Long, picked: Uri) = run { if (!refused(picked, id)) repository.addBetween(picked)?.let { repository.reachThrough(id, it); sync() } ?: unreadable() }
    /** Someone whose contact was not found, and the birthday that was to be saved there, or else it was to be opened. */
    class Missing(val id: Long, val name: String, val birthday: MonthDay?)
    val missing = MutableStateFlow<Missing?>(null)
    /** Finds their contact, or offers another. */
    fun contact(id: Long, then: (Uri) -> Unit) = run { repository.contactOf(id)?.let(then) ?: miss(id, null) }
    fun setBirthday(id: Long, day: MonthDay) = run { if (repository.contactOf(id) == null) miss(id, day) else saveBirthday(id, day) }
    private suspend fun miss(id: Long, birthday: MonthDay?) { missing.value = dao.person(id)?.let { Missing(id, it.name, birthday) } }
    private suspend fun saveBirthday(id: Long, day: MonthDay) { if (repository.setBirthday(id, day)) clearAnswered() else unsaved.value = id }
    /** Links them to [picked], or to a new contact, and goes on with what was asked for. */
    fun saveContact(id: Long, picked: Uri?, then: (Uri) -> Unit) = run {
        val birthday = missing.value?.takeIf { it.id == id }?.birthday
        missing.value = null
        val wrong = if (picked != null) repository.relink(id, picked) else notSaved.takeIf { !repository.saveContact(id) }
        if (wrong != null) message.value = wrong
        else if (birthday != null) saveBirthday(id, birthday)
        // The one just picked needs no second look.
        else if (picked == null) repository.contactOf(id)?.let(then)
    }
    /** From here on like anyone else. The number on the card may be missing, or that of a parent, so the card is shown. */
    fun phoneNow(id: Long, show: () -> Unit) = run { repository.reachThrough(id, null); show(); sync() }
    /** The user went off to write to or call whoever is in between. */
    fun askedVia(id: Long) = run { repository.askedVia(id).forEach(Reminders(app)::cancel); clearAnswered() }

    /** Changes the person as stored now, not as last drawn. */
    fun edit(id: Long, change: Person.() -> Person) = run { dao.edit(id, change); clearAnswered() }
    fun pause(id: Long, paused: Boolean) = run { dao.setPaused(id, paused); clearAnswered() }
    fun everyday(id: Long, on: Boolean) = run { repository.setEveryday(id, on); if (on) clearAnswered() else sync() }
    fun together(id: Long, days: Int) = run { repository.setTogether(id, days); clearAnswered() }
    fun deleteHistory(id: Long) = run { repository.deleteHistory(id); message.value = say("History deleted.", "Historikken er slettet.") }
    fun relax(id: Long) = run { repository.relax(id); Reminders(app).cancel(id) }
    fun remove(id: Long) = run { repository.remove(id); sync() }
    fun log(ids: List<Long>, kind: Kind, date: LocalDate) = run {
        val key = repository.log(ids, kind, date, if (kind == Kind.TEXT) Direction.OUT else Direction.UNKNOWN)
        if (kind == Kind.DO) noted.value = key
        clearAnswered()
    }
    fun note(key: String, words: String) = run { settled(key); repository.note(key, words) }
    /** Described or deleted from the history meanwhile, so there is nothing left to offer. */
    private fun settled(key: String) { noted.compareAndSet(key, null) }
    /** What the user turned off here. */
    val off = dao.watchOff().map { keys -> Access.entries.filter { it.off in keys }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())
    fun use(a: Access, on: Boolean, delete: Boolean) = run { repository.use(a, on, delete); sync() }
    /** False until Beeper has answered once. */
    val beeperRead = dao.watchSetting("sync.${Event.BEEPER}").map { it != null }
    val agenda = repository.agenda.asStateFlow()
    val now get() = app.clock.millis()
    fun met(e: Entry, people: Collection<Long>, kind: Kind) = run { repository.met(e, people, kind); clearAnswered() }
    /** Answers "Did you meet?", or "Were you in touch?", for everyone in the plan, also where the same question is showing as a notification. Null is a plain no, for this page alone. */
    fun answer(p: Plan, id: Long, who: List<Long>?, kind: Kind) = run {
        val all = people.value.orEmpty()
        val page = all.firstOrNull { it.person.id == id }
        val own = page?.members?.map { it.person.id }?.ifEmpty { null } ?: listOf(id)
        // Whoever was not there has answered too, and so has this page if too few of its own were.
        for (absent in if (who == null) emptyList() else p.with.map { it.id } - who.toSet()) repository.notMet(p.entry, absent)
        if (who == null || who.count { it in own } < (page?.needed ?: 1)) repository.notMet(p.entry, id)
        if (who != null) repository.met(p.entry, who, kind)
        val asked = (if (who == null) emptyList() else p.with.map { it.id }) + id
        for (s in all) if (s.person.id in asked || who != null && s.members.any { it.person.id in asked }) Reminders(app).cancel(s.person.id)
    }
    fun setAbout(e: Entry, id: Long, with: Boolean) = run { repository.setAbout(e, id, with); clearAnswered() }
    fun useCalendar(id: Long, on: Boolean) = run { repository.useCalendar(id, on); clearAnswered() }
    fun creatingFor(id: Long, then: () -> Unit) = run { repository.creatingFor(id); then() }
    fun deleteEvent(e: Event, all: Collection<Long>) = run { settled(e.sourceKey); if (all.size > 1) dao.deleteFor(e.sourceKey, all) else dao.deleteEvent(e.id) }

    /** Puts two together, or one more into a group. Hands over the group if that made a new one. */
    fun join(id: Long, other: Long, then: (Long) -> Unit) = run { joinNow(id, other, then) }
    fun join(id: Long, picked: Uri, then: (Long) -> Unit) = run {
        val added = repository.add(picked)
        if (added == null) message.value = say("Could not read that contact.", "Kontakten kunne ikke læses.") else { joinNow(id, added.first, then); sync() }
    }
    private suspend fun joinNow(id: Long, other: Long, then: (Long) -> Unit) {
        if (dao.person(id)?.isGroup == true) repository.addMember(id, other) else repository.group(id, other)?.let(then)
        clearAnswered()
    }
    fun leave(groupId: Long, id: Long) = run { repository.leave(groupId, id); sync() }
    fun link(s: Sender, personId: Long) = run { repository.link(s, personId); sync() }
    fun unlink(i: Identity) = run { repository.unlink(i) }
    fun setHour(hour: Int) = run { DailyCheck.setHour(app, hour) }

    fun export(to: Uri) = run {
        val text = repository.export()
        withContext(Dispatchers.IO) { app.contentResolver.openOutputStream(to, "wt")!!.use { it.write(text.toByteArray()) } }
        message.value = say("Backup saved.", "Sikkerhedskopien er gemt.")
    }

    fun import(from: Uri) = run {
        val text = withContext(Dispatchers.IO) { app.contentResolver.openInputStream(from)!!.use { it.readBytes().decodeToString() } }
        message.value = try { repository.import(text); Reminders(app).cancelAll(); say("Backup restored.", "Sikkerhedskopien er gendannet.") }
            catch (e: IllegalArgumentException) { say("That file is not a Closer backup.", "Filen er ikke en sikkerhedskopi fra Closer.") }
        sync()
    }

    private suspend fun sync() { repository.sync(); clearAnswered() }
    private suspend fun clearAnswered() = withContext(Dispatchers.IO) { Reminders(app).clearAnswered(repository, app.clock.zone) }

    private fun run(block: suspend () -> Unit) = viewModelScope.launch {
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) {
            Log.e("Closer", "Action failed", e)
            message.value = say("Something went wrong. Please try again.", "Noget gik galt. Prøv igen.")
        }
    }
}

internal val notSaved get() = say("Could not save to your contacts.", "Det kunne ikke gemmes i dine kontakter.")
