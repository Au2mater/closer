package app.relate.ui

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.relate.app
import app.relate.domain.Access
import app.relate.domain.Direction
import app.relate.domain.Entry
import app.relate.domain.Event
import app.relate.domain.Identity
import app.relate.domain.Kind
import app.relate.domain.Person
import app.relate.domain.Plan
import app.relate.domain.Sender
import app.relate.domain.byAction
import app.relate.domain.states
import app.relate.domain.withPlans
import app.relate.domain.withOccasions
import app.relate.notify.Reminders
import app.relate.work.DailyCheck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.app
    private val repository = app.repository
    private val dao = repository.dao
    private val today = MutableStateFlow(repository.today())

    /** A person to show, asked for by a reminder. */
    val opened = MutableStateFlow<Long?>(null)
    val message = MutableStateFlow<String?>(null)

    /** Null while loading. Whoever you can do something about now comes first. */
    val people = combine(dao.watchPeople(), dao.watchMemberships(), dao.watchEvents(), today,
        combine(repository.agenda, repository.dates, ::Pair)) { people, memberships, events, today, (agenda, dates) ->
        withOccasions(withPlans(states(people, memberships, events, today, app.clock.zone), agenda, app.clock.millis()), dates, today).sortedWith(byAction)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val senders = dao.watchSenders().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val hour = dao.watchSetting(DailyCheck.HOUR).map { (it ?: DailyCheck.DEFAULT_HOUR).toInt() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DailyCheck.DEFAULT_HOUR.toInt())

    fun refresh() {
        today.value = repository.today()
        run { sync() }
    }

    /** Only while the user asked for it by pulling down; the app also updates by itself, quietly. */
    val updating = MutableStateFlow(false)
    fun update() {
        if (updating.value) return
        updating.value = true
        today.value = repository.today()
        run {
            // Shown long enough to be seen, and for the spinner to notice that it started.
            try { coroutineScope { launch { delay(600) }; sync() } } finally { updating.value = false }
        }
    }

    fun add(picked: Uri, then: (Long, Boolean) -> Unit) = run {
        val added = repository.add(picked)
        if (added == null) message.value = "Could not read that contact."
        else {
            then(added.first, added.second)
            sync()
        }
    }

    /** Changes the person as stored now, not as last drawn. */
    fun edit(id: Long, change: Person.() -> Person) = run { dao.edit(id, change); clearAnswered() }
    fun pause(id: Long, paused: Boolean) = run { dao.setPaused(id, paused); clearAnswered() }
    fun everyday(id: Long, on: Boolean) = run { repository.setEveryday(id, on); if (on) clearAnswered() else sync() }
    fun together(id: Long, days: Int) = run { repository.setTogether(id, days); clearAnswered() }
    fun deleteHistory(id: Long) = run { repository.deleteHistory(id); message.value = "History deleted." }
    fun relax(id: Long) = run { repository.relax(id); Reminders(app).cancel(id) }
    fun remove(id: Long) = run { repository.remove(id); sync() }
    fun log(ids: List<Long>, kind: Kind, date: LocalDate) = run {
        repository.log(ids, kind, date, if (kind == Kind.TEXT) Direction.OUT else Direction.UNKNOWN)
        clearAnswered()
    }
    /** What the user turned off here. */
    val off = dao.watchOff().map { keys -> Access.entries.filter { it.off in keys }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())
    fun use(a: Access, on: Boolean, delete: Boolean) = run { repository.use(a, on, delete); sync() }
    /** False until Beeper has answered once. */
    val beeperRead = dao.watchSetting("sync.${Event.BEEPER}").map { it != null }
    val agenda = repository.agenda.asStateFlow()
    val now get() = app.clock.millis()
    fun met(e: Entry, people: Collection<Long>) = run { repository.met(e, people); clearAnswered() }
    /** Answers "Did you meet?" for everyone in the plan, also where the same question is showing as a notification. Null is a plain no, for this page alone. */
    fun answer(p: Plan, id: Long, who: List<Long>?) = run {
        val all = people.value.orEmpty()
        val page = all.firstOrNull { it.person.id == id }
        val own = page?.members?.map { it.person.id }?.ifEmpty { null } ?: listOf(id)
        // Whoever was not there has answered too, and so has this page if too few of its own were.
        for (absent in if (who == null) emptyList() else p.with.map { it.id } - who.toSet()) repository.notMet(p.entry, absent)
        if (who == null || who.count { it in own } < (page?.needed ?: 1)) repository.notMet(p.entry, id)
        if (who != null) repository.met(p.entry, who)
        val asked = (if (who == null) emptyList() else p.with.map { it.id }) + id
        for (s in all) if (s.person.id in asked || who != null && s.members.any { it.person.id in asked }) Reminders(app).cancel(s.person.id)
    }
    fun setAbout(e: Entry, id: Long, with: Boolean) = run { repository.setAbout(e, id, with); clearAnswered() }
    fun useCalendar(id: Long, on: Boolean) = run { repository.useCalendar(id, on); clearAnswered() }
    fun creatingFor(id: Long, then: () -> Unit) = run { repository.creatingFor(id); then() }
    fun deleteEvent(e: Event, forAll: Boolean) = run { if (forAll) dao.deleteForAll(e.sourceKey) else dao.deleteEvent(e.id) }

    /** Puts two together, or one more into a group. Hands over the group if that made a new one. */
    fun join(id: Long, other: Long, then: (Long) -> Unit) = run { joinNow(id, other, then) }
    fun join(id: Long, picked: Uri, then: (Long) -> Unit) = run {
        val added = repository.add(picked)
        if (added == null) message.value = "Could not read that contact." else { joinNow(id, added.first, then); sync() }
    }
    private suspend fun joinNow(id: Long, other: Long, then: (Long) -> Unit) {
        if (dao.person(id)?.isGroup == true) repository.addMember(id, other) else repository.group(id, other)?.let(then)
        clearAnswered()
    }
    fun leave(groupId: Long, id: Long) = run { repository.leave(groupId, id); sync() }
    fun link(s: Sender, personId: Long) = run { repository.link(s, personId); sync() }
    fun unlink(i: Identity) = run { repository.unlink(i) }
    fun ignore(s: Sender) = run { dao.ignore(s) }
    fun setHour(hour: Int) = run { DailyCheck.setHour(app, hour) }

    fun export(to: Uri) = run {
        val text = repository.export()
        withContext(Dispatchers.IO) { app.contentResolver.openOutputStream(to, "wt")!!.use { it.write(text.toByteArray()) } }
        message.value = "Backup saved."
    }

    fun import(from: Uri) = run {
        val text = withContext(Dispatchers.IO) { app.contentResolver.openInputStream(from)!!.use { it.readBytes().decodeToString() } }
        message.value = try { repository.import(text); Reminders(app).cancelAll(); "Backup restored." }
            catch (e: IllegalArgumentException) { "That file is not a Closer backup." }
        sync()
    }

    private suspend fun sync() { repository.sync(); clearAnswered() }
    private suspend fun clearAnswered() = Reminders(app).clearAnswered(repository, app.clock.zone)

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch {
            try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Log.e("Closer", "Action failed", e)
                message.value = "Something went wrong. Please try again."
            }
        }
    }
}
