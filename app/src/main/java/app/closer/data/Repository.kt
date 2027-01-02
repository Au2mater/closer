package app.closer.data

import android.Manifest.permission.READ_CALENDAR
import android.Manifest.permission.READ_CONTACTS
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.Contacts
import android.telephony.TelephonyManager
import android.util.Log
import app.closer.domain.Access
import app.closer.domain.Agenda
import app.closer.domain.BIRTHDAY
import app.closer.domain.CalendarChoice
import app.closer.domain.Channel
import app.closer.domain.Counts
import app.closer.domain.GoalMode
import app.closer.domain.historyStart
import app.closer.domain.date
import app.closer.domain.MAX_GOAL_DAYS
import app.closer.domain.Direction
import app.closer.domain.Entry
import app.closer.domain.Event
import app.closer.domain.Identity
import app.closer.domain.Kind
import app.closer.domain.Occasion
import app.closer.domain.greetedUnseen
import app.closer.domain.near
import app.closer.domain.say
import app.closer.domain.toCongratulate
import app.closer.domain.Membership
import app.closer.domain.Person
import app.closer.domain.Origin
import app.closer.domain.states
import app.closer.domain.withPlans
import app.closer.domain.withOccasions
import app.closer.domain.YearlyDate
import app.closer.domain.Seen
import app.closer.domain.Sender
import app.closer.domain.Setting
import app.closer.domain.Stage
import app.closer.domain.PersonState
import app.closer.domain.chooseStage
import app.closer.domain.letRest
import app.closer.domain.notToday
import app.closer.domain.shown
import app.closer.domain.Watched
import app.closer.domain.relax
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Clock
import java.time.LocalDate
import java.time.MonthDay
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

fun Context.has(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

@Serializable
data class Backup(val version: Int, val people: List<Person>, val identities: List<Identity>, val events: List<Event>,
    val memberships: List<Membership> = emptyList())

/** A tap on Message, and when. */
data class Hello(val id: Long, val at: Long)

class Repository(
    private val context: Context,
    val dao: CloserDao,
    private val addressBook: AddressBook,
    private val sources: List<ContactSource>,
    private val calendar: PhoneCalendar,
    private val clock: Clock,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /** One sync at a time. */
    private val reading = Mutex()
    // A pull can arrive while a different source is still busy. Only reuse reads started after the pull.
    private val readSequence = AtomicLong()
    private val successfulReads = mutableMapOf<String, Long>()
    /** Only ever held briefly: the user may be waiting. */
    private val changing = Mutex()
    private val staging = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    /** Around now, as last read. Titles stay in memory only. */
    val agenda = MutableStateFlow(Agenda())

    /** Birthdays and other dates by person, as last read from the contact cards. Not stored: they are kept there. */
    val dates = MutableStateFlow(emptyMap<Long, List<YearlyDate>>())

    fun today(): LocalDate = LocalDate.now(clock)

    /**
     * Updates contacts, then reads what is new from every source we may read. Calls, texts and Beeper can take long, so
     * they are read without holding up whatever the user does meanwhile.
     */
    suspend fun sync() = withContext(io) {
        reading.withLock {
            changing.withLock {
                val found = mutableMapOf<Long, List<YearlyDate>>()
                if (context.has(READ_CONTACTS)) {
                    val linked = dao.people().filter { it.person.lookupKey.isNotEmpty() }
                    for (batch in linked.chunked(200)) {
                        var cards = emptyMap<Long, ContactCard>()
                        attempt("contacts") { cards = addressBook.current(batch.map { it.person }) }
                        for (w in batch) {
                            val p = w.person
                            dates.value[p.id]?.let { found[p.id] = it }
                            attempt("a contact") {
                                val card = cards[p.contactId]?.takeIf { it.lookupKey == p.lookupKey } ?: addressBook.find(p)
                                found[p.id] = card?.dates.orEmpty()
                                if (card != null) refreshContact(w, card)
                            }
                        }
                    }
                }
                dates.value = found
                dao.mergeLinked()
                if (dao.dropHourlyBeeper() > 0) dao.forgetSync()
                // Before calls and texts, which can take a while the first time.
                readCalendar()
            }
            readActivity()
            changing.withLock {
                forgetOld()
                dao.pruneSenders(clock.millis() - KEEP_UNKNOWN)
                dao.pruneSightings(clock.millis() - KEEP_SIGHTINGS)
            }
        }
    }

    /** A pull uses the people already loaded on resume. Calendar, contacts and retention belong to full sync. */
    suspend fun refreshActivity() {
        val after = readSequence.get()
        withContext(io) { reading.withLock { readActivity(after) } }
    }

    private suspend fun readActivity(after: Long? = null) {
        // Independent providers can read together. Each result is still checked and committed under changing.
        coroutineScope {
            val pending = sources.filter { after == null || (successfulReads[it.id] ?: 0L) <= after }
            for (s in pending) launch {
                if (context.has(s.permission) && !isOff(s.id)) attempt(s.id) { read(s) }
            }
        }
        changing.withLock { dao.dropDuplicateTexts() }
    }

    /** The snapshot is still current under changing. Avoid a Room write and observer updates for unchanged cards. */
    private suspend fun refreshContact(w: Watched, card: ContactCard) {
        val p = w.person
        val updated = p.copy(contactId = card.contactId, lookupKey = card.lookupKey, name = card.name, photoUri = card.photoUri)
        val identities = card.identitiesOf(p)
        val old = w.identities.filter { it.origin == Origin.CONTACTS }
        if (updated != p || old.map(::identityKey).toSet() != identities.map(::identityKey).toSet()) {
            dao.refresh(updated, identities)
        }
    }

    private suspend fun read(s: ContactSource) {
        val key = "sync.${s.id}"
        val last = dao.setting(key)
        val people = recorded()
        val started = clock.millis()
        val sequence = readSequence.incrementAndGet()
        val found = s.read(people, ((last ?: 0) - OVERLAP).coerceAtLeast(yearAgo()))
        // Once, for what earlier versions or an old backup brought in.
        val checked = "$CHECKED${s.id}"
        val attempts = if (dao.setting(checked) == null && dao.hasFrom(s.id)) s.attempts(yearAgo()) else emptyList()
        changing.withLock {
            // Turned off, or someone was added, removed or matched meanwhile, so this may miss or misplace something. The next sync reads it again.
            fun who(w: List<Watched>) = w.associate { it.person.id to it.identities.toSet() }
            if (isOff(s.id) || dao.setting(key) != last || who(recorded()) != who(people)) return
            if (s.id == Event.BEEPER) dao.insertLatest(found) else dao.insertAll(found)
            attempts.chunked(500).forEach { dao.deleteFrom(s.id, it) }
            dao.put(Setting(checked, started))
            dao.put(Setting(key, started))
            successfulReads[s.id] = sequence
        }
    }

    /** The user went off to write to this person. Where they write may be out of sight, so it is asked about afterwards. */
    suspend fun messaging(id: Long) {
        if (states().firstOrNull { it.person.id == id }?.person?.everyday == false) dao.put(Setting("$HELLO$id", clock.millis()))
    }
    suspend fun wentToWrite() = dao.settings("$HELLO%").isNotEmpty()

    /** Whom to ask about, if nothing was seen since. Each is asked about once, and not after two days. */
    suspend fun takeHello(): Hello? {
        val all = dao.settings("$HELLO%").map { Hello(it.key.removePrefix(HELLO).toLong(), it.value) }
        val skip = dao.unrecorded().toSet()
        val open = all.filter { it.at > clock.millis() - 2 * DAY && it.id !in skip && !answered(it) }
        val next = open.maxByOrNull { it.at }
        // The others wait for the next time.
        for (h in all) if (h == next || h !in open) dao.deleteSetting("$HELLO${h.id}")
        return next
    }
    /** Something was seen after all, or there is nobody left to ask about. */
    suspend fun answered(h: Hello) = dao.person(h.id) == null || dao.events(h.id).any { it.time >= h.at }

    private suspend fun recorded() = dao.unrecorded().toSet().let { skip -> dao.people().filterNot { it.person.id in skip } }

    private fun yearAgo() = historyStart(today()).atStartOfDay(clock.zone).toInstant().toEpochMilli()

    /** Contact is kept for a year. Whoever loses their last one that way stays due from the same day, so nothing starts afresh. */
    private suspend fun forgetOld() {
        if (!dao.hasEventsBefore(yearAgo())) return
        val start = historyStart(today())
        for (s in states()) if (s.status.last?.date(clock.zone)?.isBefore(start) == true) dao.edit(s.person.id) {
            copy(created = minOf(created, s.status.due?.let { it.toEpochDay() - goalDays } ?: start.toEpochDay()))
        }
        dao.deleteEventsBefore(yearAgo())
    }

    private suspend fun readCalendar() {
        val now = clock.millis()
        dao.pruneSettings("${Agenda.NOT_MET}%", now - 60 * DAY)
        if (!readsCalendar()) agenda.value = Agenda()
        else attempt("the calendar") {
            val calendars = calendar.calendars(dao.settings("${CalendarChoice.CHOSEN}%").associate { it.key.removePrefix(CalendarChoice.CHOSEN).toLong() to (it.value == 1L) })
            val entries = calendar.read(now - YEAR, now + YEAR, calendars)
            linkNew(entries, now)
            agenda.value = Agenda(entries, answers(), loaded = true, calendars)
        }
    }

    /** Reads this calendar from now on, or no longer. Meetings noted from it stay. */
    suspend fun useCalendar(id: Long, on: Boolean) = withContext(io) {
        changing.withLock { dao.put(Setting(CalendarChoice.key(id), if (on) 1 else 0)); readCalendar() }
    }

    private suspend fun answers() = dao.settings("${Agenda.ANSWERS}%").associate { it.key to it.value }
    private suspend fun answer(key: String, value: Long) { dao.put(Setting(key, value)); val now = answers(); agenda.update { it.copy(answers = now) } }

    /** The user is about to make a calendar entry for this person or group. Stored, since Android may stop the app meanwhile. */
    suspend fun creatingFor(id: Long) = withContext(io) {
        if (readsCalendar()) attempt("the calendar") {
            dao.put(Setting(NEW_AFTER, calendar.lastId())); dao.put(Setting(NEW_AT, clock.millis())); dao.put(Setting(NEW_FOR, id))
        }
    }

    /** The entry that turned up since is the one the user went off to make, whatever they called it. */
    private suspend fun linkNew(entries: List<Entry>, now: Long) {
        val id = dao.setting(NEW_FOR) ?: return
        val after = dao.setting(NEW_AFTER) ?: return
        val made = entries.filter { it.own && it.id > after }.map { it.series }.distinct()
        if (made.isEmpty() && now - (dao.setting(NEW_AT) ?: 0) < GIVE_UP) return
        made.singleOrNull()?.let { dao.put(Setting(Agenda.aboutKey(it, id), 1)) }
        dao.pruneSettings("creating.%", Long.MAX_VALUE)
    }

    /** An entry is, or is not, with this person or group, on all its dates. */
    suspend fun setAbout(e: Entry, id: Long, with: Boolean) = answer(Agenda.aboutKey(e.series, id), if (with) 1 else 0)

    /** It did not happen, or not with them. Later dates of the same entry may. */
    suspend fun notMet(e: Entry, id: Long) = answer(Agenda.notMetKey(e.series, id), e.begin)

    /** A calendar entry became a meeting, or a call, for everyone who was part of it. */
    suspend fun met(e: Entry, people: Collection<Long>, kind: Kind = Kind.MEET) =
        if (kind == Kind.CALL) talked(e.key, e.series, e.begin, e.metAt(clock.zone), people) else met(e.key, e.metAt(clock.zone), people)
    /** Then nobody met, which answers the question for those who are not far away as well. */
    suspend fun talked(key: String, series: Long, begin: Long, time: Long, people: Collection<Long>) {
        met(key, time, people, Kind.CALL)
        // An answer about a later date stands.
        for (id in people) Agenda.notMetKey(series, id).let { key -> if ((dao.setting(key) ?: 0) < begin) answer(key, begin) }
    }
    suspend fun met(key: String, time: Long, people: Collection<Long>, kind: Kind = Kind.MEET) = dao.insertAll(people.map {
        Event(personId = it, kind = kind, channel = Channel.ANY, direction = Direction.UNKNOWN, time = time, source = Event.MANUAL, sourceKey = key) })

    /** Adds the picked contact, or finds it if already watched. Returns the person and whether they are new. */
    suspend fun add(picked: Uri): Pair<Long, Boolean>? = add(picked) { this }
    private suspend fun add(picked: Uri, change: Person.() -> Person): Pair<Long, Boolean>? = withContext(io) {
        val card = addressBook.read(picked) ?: return@withContext null
        changing.withLock {
            dao.people().firstOrNull { card.lookupKey.isNotEmpty() && it.person.lookupKey == card.lookupKey }?.let { return@withLock it.person.id to false }
            val id = dao.add(Person(contactId = card.contactId, lookupKey = card.lookupKey, name = card.name, photoUri = card.photoUri,
                created = today().toEpochDay()).change(), card.identities)
            dates.update { it + (id to card.dates) }
            id to true
        }
    }
    /** Someone to reach others through. New here, they get no goal and no birthday reminder: the user did not ask to be reminded of them. */
    suspend fun addBetween(picked: Uri): Long? = add(picked) { copy(goalMode = GoalMode.NONE, remindDates = false) }?.first
    suspend fun nameOf(picked: Uri): String? = withContext(io) { addressBook.read(picked)?.name }

    /** A child's card often has the number of a parent. A call from there is not from the child. */
    private fun ContactCard.identitiesOf(p: Person) = if (p.through) emptyList() else identities

    /** People without a phone of their own, by name, each a new contact on the phone. Several are a group from the start. Returns the row they got, or null if the contacts could not be saved. */
    suspend fun addThrough(names: List<String>, via: Long): Long? = withContext(io) { changing.withLock {
        val cards = addressBook.create(names) ?: return@withLock null
        val today = today().toEpochDay()
        val ids = cards.map { c -> dao.add(Person(contactId = c.contactId, lookupKey = c.lookupKey, name = c.name, photoUri = c.photoUri, via = via, goalDays = THROUGH_DAYS, counts = Counts.VISITS, created = today), emptyList()) }
        if (ids.size == 1) return@withLock ids.single()
        dao.group(ids[0], ids[1], today)!!.also { g -> for (id in ids.drop(2)) dao.addMember(g, id, today) }
    } }
    /** From now on they are reached through [via], or directly if that is null. For someone reached directly until now, seeing each other becomes the goal. */
    suspend fun reachThrough(id: Long, via: Long?) = changing.withLock {
        val people = dao.memberships().filter { it.groupId == id }.map { it.personId }.ifEmpty { listOf(id) }
        for (p in people) if (p != via) dao.edit(p) { if (through || via == null) copy(via = via) else copy(via = via, counts = Counts.VISITS, goalDays = THROUGH_DAYS, snoozeUntil = null, reminders = 0) }
    }
    /** Whether this person is still in the phone's contacts, as which contact. */
    suspend fun contactOf(id: Long): Uri? = withContext(io) { dao.person(id)?.let(addressBook::find)?.let { Contacts.getLookupUri(it.contactId, it.lookupKey) } }
    /** Saves a birthday on the contact, the one place for it. False if it is not there afterwards: some, such as those on a SIM card, cannot hold one. */
    suspend fun setBirthday(id: Long, day: MonthDay): Boolean = withContext(io) {
        // Not while the contacts are being read, which would bring back the old one.
        changing.withLock {
            val p = dao.person(id) ?: return@withLock false
            val card = addressBook.find(p) ?: return@withLock false
            val saved = addressBook.setBirthday(card.contactId, day)
            val now = addressBook.find(p)?.dates ?: return@withLock false
            dates.update { it + (id to now) }
            saved && now.any { it.label == BIRTHDAY && it.day == day }
        }
    }
    /** A new contact for someone whose contact is gone. What Closer knows about them stays. */
    suspend fun saveContact(id: Long): Boolean = withContext(io) { changing.withLock {
        val p = dao.person(id) ?: return@withLock false
        addressBook.create(listOf(p.name))?.single()?.let { linkTo(p, it) } != null
    } }
    private suspend fun linkTo(p: Person, c: ContactCard) {
        dao.refresh(p.copy(contactId = c.contactId, lookupKey = c.lookupKey, name = c.name, photoUri = c.photoUri), c.identitiesOf(p))
        dates.update { it + (p.id to c.dates) }
    }
    /** The contact of someone whose contact was not found, such as on a new phone. Null if it worked, or else what to say. */
    suspend fun relink(id: Long, picked: Uri): String? = withContext(io) { changing.withLock {
        val c = addressBook.read(picked)
        val p = dao.person(id)
        // Two people with one contact would become one.
        val other = dao.people().map { it.person }.firstOrNull { it.id != id && c != null && c.lookupKey.isNotEmpty() && it.lookupKey == c.lookupKey }
        if (c == null || p == null) say("Could not read that contact.", "Kontakten kunne ikke læses.") else if (other != null) say("${other.name} is in Closer already.", "${other.name} er allerede i Closer.") else { linkTo(p, c); null }
    } }
    /** Whoever is without a phone cannot be the way to reach others, nor to reach themselves. Their name if so. */
    suspend fun cannotBeBetween(picked: Uri, id: Long = 0): String? = withContext(io) {
        val key = addressBook.read(picked)?.lookupKey.orEmpty()
        dao.people().map { it.person }.firstOrNull { key.isNotEmpty() && it.lookupKey == key && (it.through || it.id == id) }?.name
    }
    /**
     * Asking the parent is an answer to an invitation: what comes next is up to them, so it is not asked again tomorrow, also if it is
     * someone else's turn today. On someone's day it is the greeting too. So is writing to someone seen every day, of whom nothing is stored,
     * on a day chosen to say hello to their group. Returns the rows it was about: a child's own page can be part of a shared one.
     */
    suspend fun askedVia(id: Long): List<Long> {
        val all = states()
        val s = all.firstOrNull { it.person.id == id } ?: return emptyList()
        if (!s.person.through) { if (s.lead.person.everyday) settleHello(s); return emptyList() }
        s.near?.takeIf { s.toCongratulate }?.let { greeting(it.person.id) }
        val rows = if (s.listed) listOf(s) else all.filter { row -> row.person.through && s.groups.any { it.id == row.person.id } }
        for (row in (rows + s).distinctBy { it.person.id }) if (!settleHello(row)) changeStage { if (it.id == row.person.id) it.notToday(row) else if (row.status.isDue) it.letRest(row) else it }
        return rows.map { it.person.id }
    }

    suspend fun record(seen: List<Seen>) = withContext(io) { if (seen.isNotEmpty()) changing.withLock { if (!isOff(Event.NOTIFICATION)) dao.record(seen) } }

    private suspend fun isOff(source: String) = Access.entries.any { source in it.sources && dao.setting(it.off) != null }
    suspend fun readsCalendar() = context.has(READ_CALENDAR) && dao.setting(Access.CALENDAR.off) == null

    /** Off, nothing more is read this way, whatever Android allows. On again, the next sync reads what there still is. */
    suspend fun use(a: Access, on: Boolean, delete: Boolean = false) = changing.withLock {
        if (on) { dao.deleteSetting(a.off); dao.forgetSync() }
        else {
            dao.put(Setting(a.off, 1))
            if (delete) {
                val before = states().associate { it.person.id to it.status }
                dao.deleteAll(a)
                // Knowing nothing any more is no reason to remind of everyone at once.
                val today = today().toEpochDay()
                for (s in states()) {
                    val was = before[s.person.id] ?: continue
                    if (was.last != null && s.status.last == null) dao.edit(s.person.id) { copy(created = today) }
                    else if (!was.isDue && s.status.isDue) dao.edit(s.person.id) { copy(lastNotified = today, reminders = 0, snoozeUntil = today + goalDays) }
                }
            }
            if (a == Access.CALENDAR) agenda.value = Agenda()
        }
    }

    /** Everyone and every group, the way the app shows them. */
    suspend fun states() = withOccasions(withPlans(states(dao.people(), dao.memberships(), dao.allEvents(), today(), clock.zone), agenda.value, clock.millis()), dates.value, today(), region(), skipped(dao.settings("$SKIPPED%")))

    /** Where the user lives, for holidays: rather from the SIM card, as many have their phone in another language. */
    fun region(): String = context.getSystemService(TelephonyManager::class.java)?.simCountryIso.orEmpty().ifBlank { Locale.getDefault().country }.uppercase(Locale.ROOT)

    /** For whom today's holiday is done, greeted or not. */
    fun skipped(rows: List<Setting>) = rows.filter { it.value == today().toEpochDay() }.map { it.key.removePrefix(SKIPPED).toLong() }.toSet()
    private suspend fun finishHoliday(o: Occasion) {
        val today = today().toEpochDay()
        dao.pruneSettings("$SKIPPED%", today)
        dao.put(Setting("$SKIPPED${o.person.id}", today))
    }
    /** The user went off to write to or call [id], for their own holiday and nobody else's in the group. Kept is only that this greeting is done, and only for today. */
    suspend fun greeting(id: Long) {
        val all = states()
        val s = all.firstOrNull { it.person.id == id } ?: return
        s.near?.takeIf { it.person.id == id && s.toCongratulate && s.greetedUnseen(it) }?.let { o ->
            finishHoliday(o)
            // If today was chosen to say hello as well, that was it.
            for (row in all) if (row.helloDay == row.status.today && (row.person.id == id || id in row.own)) helloOn(row.person.id, null)
        }
    }
    /** "Not today" to a holiday, on the row of [id]. Others the user chose for it still come, but nobody else is suggested instead. */
    suspend fun skipHoliday(o: Occasion, id: Long) {
        finishHoliday(o)
        // Whose turn it was to be invited stays as it is, unless it was theirs.
        notToday(id)
    }

    /** Whom to invite the user to say hello to today, kept so that it stays the same all day. */
    suspend fun stage(states: List<PersonState>): Stage = staging.withLock {
        val was = Stage.of(dao.settings("${Stage.KEY}%"))
        // Not from what was on screen yesterday.
        if (states.firstOrNull()?.status?.today != today()) was else chooseStage(was, states).also { if (it != was) dao.setStage(it) }
    }
    suspend fun notToday(id: Long) = states().firstOrNull { it.person.id == id }?.let { s -> if (!settleHello(s)) changeStage { if (it.id == id) it.notToday(s) else it } }
    /** The day to say hello, or null for none. Where that was today, it is answered or put off now, and nobody else is suggested instead. */
    suspend fun helloOn(id: Long, day: LocalDate?) {
        val today = today().toEpochDay()
        if (dao.person(id)?.helloOn == today) changeStage { it.copy(day = today, quiet = true) }
        dao.setHelloOn(id, day?.toEpochDay())
    }
    /** Today was chosen for them, and that is answered now. */
    private suspend fun settleHello(s: PersonState): Boolean {
        if (s.helloDay != s.status.today) return false
        changeStage { it.notToday(s) }
        helloOn(s.person.id, null)
        return true
    }
    /** The invitation was on screen. */
    suspend fun shown(id: Long) = changeStage { if (it.id == id) it.shown(today().toEpochDay()) else it }
    /** The ring was seen to close. */
    suspend fun closed(id: Long) = changeStage { if (it.closing == id) it.copy(closing = null) else it }
    private suspend fun changeStage(change: (Stage) -> Stage) = staging.withLock {
        val was = Stage.of(dao.settings("${Stage.KEY}%"))
        change(was).let { if (it != was) dao.setStage(it) }
    }

    suspend fun group(first: Long, second: Long) = changing.withLock { dao.group(first, second, today().toEpochDay()) }
    suspend fun addMember(groupId: Long, personId: Long) = changing.withLock { dao.addMember(groupId, personId, today().toEpochDay()) }
    suspend fun leave(groupId: Long, personId: Long) = changing.withLock { dao.leave(groupId, personId, today().toEpochDay()) }
    suspend fun remove(id: Long) = changing.withLock { dao.remove(id, today().toEpochDay()) }

    /** One moment, kept with everyone who was part of it. Returns its key. */
    suspend fun log(personId: Long, kind: Kind, date: LocalDate, direction: Direction = Direction.UNKNOWN) = log(listOf(personId), kind, date, direction)
    suspend fun log(personIds: List<Long>, kind: Kind, date: LocalDate, direction: Direction = Direction.UNKNOWN): String {
        val now = clock.instant()
        // Something logged for an earlier day gets noon, so time zones cannot move it to another date.
        val time = if (date == today()) now else date.atTime(12, 0).atZone(clock.zone).toInstant()
        val key = UUID.randomUUID().toString()
        dao.insertAll(personIds.map { Event(personId = it, kind = kind, channel = Channel.ANY, direction = direction,
            time = time.toEpochMilli(), source = Event.MANUAL, sourceKey = key) })
        return key
    }

    /** A few words about something done for someone, or none. */
    suspend fun note(key: String, words: String) = dao.setNote(key, words.trim().ifEmpty { null })

    /**
     * From now on nothing about this person is stored, and what there is stays out of sight.
     * Switched off again, the next sync fills in what the phone itself remembers.
     */
    suspend fun setEveryday(personId: Long, on: Boolean) = changing.withLock {
        dao.setEveryday(personId, on, today().toEpochDay())
        for (id in dao.unrecorded()) dao.deleteSetting("$HELLO$id")
    }

    /** The invitation counts from the day it is switched on. */
    suspend fun setTogether(personId: Long, days: Int) = dao.edit(personId) {
        copy(togetherDays = days.coerceIn(0, MAX_GOAL_DAYS), snoozeUntil = null, lastNotified = if (togetherDays == 0) today().toEpochDay() else lastNotified)
    }

    /** Everything from before they were seen every day. */
    suspend fun deleteHistory(personId: Long) {
        val since = dao.person(personId)?.everydaySince ?: return
        val members = dao.memberships().filter { it.groupId == personId }.map { it.personId }
        for (id in members.ifEmpty { listOf(personId) }) dao.deleteHistory(id, LocalDate.ofEpochDay(since).atStartOfDay(clock.zone).toInstant().toEpochMilli())
    }

    suspend fun link(s: Sender, personId: Long) = changing.withLock { dao.link(s, personId) }
    suspend fun unlink(i: Identity) = changing.withLock { dao.unlink(i, clock.millis()) }

    suspend fun relax(personId: Long) {
        val events = states().firstOrNull { it.person.id == personId }?.events ?: return
        dao.edit(personId) { relax(this, events, today(), clock.zone) }
    }

    suspend fun export(): String = json.encodeToString(dao.people().let { p ->
        Backup(3, p.map { it.person }, p.flatMap { it.identities }, dao.allEvents(), dao.memberships()) })

    /** Replaces everything. Throws IllegalArgumentException if the text is not one of our backups. */
    suspend fun import(text: String) {
        val b = json.decodeFromString<Backup>(text)
        require(b.version in 1..3) { "Unknown backup version" }
        // Older ones set every circle to visits only, like the database did.
        val people = b.people.map { if (b.version < 3 && it.isGroup && !it.oneForAll) it.copy(counts = Counts.ANY) else it }
        changing.withLock { dao.replaceAll(people, b.identities, b.events, b.memberships); dates.value = emptyMap(); agenda.update { it.copy(answers = emptyMap()) } }
    }

    private suspend fun attempt(what: String, block: suspend () -> Unit) = try { block() }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        // One unreadable source must not stop the others; it is retried on the next sync.
        catch (e: RuntimeException) { Log.w("Closer", "Could not read $what", e); Unit }

    companion object {
        /** Often enough to know each other, and possible beside everything else in a family. Our judgement. */
        const val THROUGH_DAYS = 90
        const val SKIPPED = "skipped."
        const val CHECKED = "checked."
        private const val DAY = 24 * 3600_000L
        private const val YEAR = 365 * DAY
        private const val GIVE_UP = DAY / 96
        private const val HELLO = "hello."
        private const val NEW_FOR = "creating.for"
        private const val NEW_AFTER = "creating.after"
        private const val NEW_AT = "creating.at"
        private const val OVERLAP = 2 * DAY
        private const val KEEP_UNKNOWN = 90 * DAY
        private const val KEEP_SIGHTINGS = 365 * DAY
    }
}
