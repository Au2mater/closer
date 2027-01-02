package app.closer.data

import androidx.room3.AutoMigration
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.RoomDatabase
import androidx.room3.Transaction
import androidx.room3.Update
import androidx.room3.migration.AutoMigrationSpec
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import app.closer.domain.Access
import app.closer.domain.Channel
import app.closer.domain.Event
import app.closer.domain.GoalMode
import app.closer.domain.Identity
import app.closer.domain.IdentityKind
import app.closer.domain.Counts
import app.closer.domain.Membership
import app.closer.domain.Origin
import app.closer.domain.Person
import app.closer.domain.Seen
import app.closer.domain.Sender
import app.closer.domain.Setting
import app.closer.domain.greetAlso
import app.closer.domain.greetOn
import app.closer.domain.greetedOn
import app.closer.domain.Stage
import app.closer.domain.Sighting
import app.closer.domain.Watched
import app.closer.domain.cleanName
import app.closer.domain.displayName
import app.closer.domain.match
import kotlinx.coroutines.flow.Flow

@Database(
    entities = [Person::class, Identity::class, Event::class, Sender::class, Sighting::class, Setting::class, Membership::class],
    version = 13,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5, spec = CirclesCountMoreThanVisits::class), AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7, spec = NoAverageGoals::class), AutoMigration(from = 7, to = 8), AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10), AutoMigration(from = 10, to = 11), AutoMigration(from = 11, to = 12), AutoMigration(from = 12, to = 13)],
)
abstract class Db : RoomDatabase() {
    abstract fun dao(): CloserDao
}

/** Until version 0.8 a circle was always set to visits only, without the user having chosen that. */
class CirclesCountMoreThanVisits : AutoMigrationSpec {
    override suspend fun onPostMigrate(connection: SQLiteConnection) =
        connection.execSQL("UPDATE person SET counts = 'ANY' WHERE isGroup = 1 AND oneForAll = 0 AND counts = 'VISITS'")
}

/** Until version 0.22 a goal could also be an average over the last few times. */
class NoAverageGoals : AutoMigrationSpec {
    override suspend fun onPostMigrate(connection: SQLiteConnection) =
        connection.execSQL("UPDATE person SET goalMode = 'MAX' WHERE goalMode = 'AVERAGE'")
}

@Dao
abstract class CloserDao {
    // People
    @Transaction @Query("SELECT * FROM person ORDER BY name COLLATE NOCASE")
    abstract fun watchPeople(): Flow<List<Watched>>
    @Transaction @Query("SELECT * FROM person")
    abstract suspend fun people(): List<Watched>
    @Query("SELECT * FROM person WHERE id = :id")
    abstract suspend fun person(id: Long): Person?
    @Insert abstract suspend fun insert(p: Person): Long
    @Update abstract suspend fun update(p: Person)
    /** Only what the address book knows, so a sync never undoes a goal changed meanwhile. */
    @Query("UPDATE person SET contactId = :contactId, lookupKey = :lookupKey, name = :name, photoUri = :photoUri WHERE id = :id")
    abstract suspend fun setContact(id: Long, contactId: Long, lookupKey: String, name: String, photoUri: String?)
    @Query("UPDATE person SET lastNotified = :day, reminders = :reminders WHERE id = :id")
    abstract suspend fun setNotified(id: Long, day: Long, reminders: Int)
    @Query("UPDATE person SET paused = :paused, reminders = 0, lastNotified = CASE WHEN everydaySince IS NULL THEN NULL ELSE lastNotified END, snoozeUntil = NULL WHERE id = :id")
    abstract suspend fun setPaused(id: Long, paused: Boolean)
    @Query("UPDATE person SET snoozeUntil = :day WHERE id = :id")
    abstract suspend fun setSnooze(id: Long, day: Long?)
    @Query("UPDATE person SET helloOn = :day WHERE id = :id")
    abstract suspend fun setHelloOn(id: Long, day: Long?)
    /** Whoever was reached through this person is from now on reached through another, or through nobody. */
    @Query("UPDATE person SET via = :to WHERE via = :from")
    abstract suspend fun setVia(from: Long, to: Long)
    @Query("DELETE FROM person WHERE id = :id")
    abstract suspend fun deletePerson(id: Long)

    /** All of it at once, so nobody sees half an invitation. */
    @Transaction
    open suspend fun setStage(s: Stage) {
        pruneSettings("${Stage.KEY}%", Long.MAX_VALUE)
        for ((key, value) in s.rows()) put(Setting(key, value))
    }

    // Groups
    @Query("SELECT * FROM membership")
    abstract fun watchMemberships(): Flow<List<Membership>>
    @Query("SELECT * FROM membership")
    abstract suspend fun memberships(): List<Membership>
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insert(m: Membership)
    @Query("DELETE FROM membership WHERE groupId = :groupId AND personId = :personId")
    abstract suspend fun deleteMembership(groupId: Long, personId: Long)
    @Query("UPDATE OR IGNORE membership SET personId = :to WHERE personId = :from")
    abstract suspend fun moveMemberships(from: Long, to: Long)
    @Query("DELETE FROM person WHERE isGroup = 1 AND (SELECT COUNT(*) FROM membership WHERE groupId = person.id) < 2")
    abstract suspend fun dissolveSmallGroups()
    /** Nothing new is stored about someone seen every day, by themselves or as part of a group. */
    @Query("""SELECT id FROM person WHERE everydaySince IS NOT NULL UNION
        SELECT m.personId FROM membership m JOIN person g ON g.id = m.groupId WHERE g.everydaySince IS NOT NULL""")
    abstract suspend fun unrecorded(): List<Long>

    /** The two as a group, which takes over the first one's goal, rest and Everyday. Finds the group if they already are one. */
    @Transaction
    open suspend fun group(first: Long, second: Long, today: Long): Long? {
        val p = person(first) ?: return null
        val other = person(second) ?: return null
        if (first == second) return null
        val now = memberships()
        now.groupBy({ it.groupId }, { it.personId }).entries.firstOrNull { it.value.toSet() == setOf(first, second) }?.let { return it.key }
        val id = insert(Person(name = "", isGroup = true, goalMode = p.goalMode, goalDays = p.goalDays, counts = p.counts, countIncoming = p.countIncoming,
            paused = p.paused, everydaySince = p.everydaySince?.let { today }, togetherDays = p.togetherDays, seenUntil = p.seenUntil,
            snoozeUntil = p.snoozeUntil, lastNotified = p.lastNotified, reminders = p.reminders, created = today,
            // "Fine as it is", said of either of them, still holds.
            climb = p.climb && other.climb,
            // Nor can they all meet if one of them is far away.
            afar = p.afar || other.afar))
        setting("${Stage.ASIDE}$first")?.let { put(Setting("${Stage.ASIDE}$id", it)) }
        // Moved to the group rather than copied, so that changing the group later changes it for them too.
        if (now.none { it.personId == first }) edit(first) {
            copy(paused = false, everydaySince = null, togetherDays = 0, seenUntil = if (everydaySince != null && everydaySince < today) today else seenUntil)
        }
        // Greeted together from now on, except for what is about one of them.
        for (member in listOf(first, second)) if (now.none { it.personId == member }) person(member)?.let { m ->
            val shared = m.greetedOn.filter { !it.personal }
            edit(id) { shared.fold(this) { g, h -> g.greetOn(h, true) } }
            edit(member) { shared.fold(this) { p, h -> p.greetOn(h, false) } }
        }
        for (member in listOf(first, second)) join(id, member, now, today)
        return id
    }

    /** With a third person it is usually a circle rather than a couple, so one no longer counts for all, until changed. */
    @Transaction
    open suspend fun addMember(groupId: Long, personId: Long, today: Long) {
        val now = memberships()
        val members = now.filter { it.groupId == groupId }
        if (members.any { it.personId == personId }) return
        join(groupId, personId, now, today)
        if (person(personId)?.afar == true) edit(groupId) { copy(afar = true) }
        // Brothers and sisters without a phone are seen together however many they are, until someone else joins them.
        val were = members.all { person(it.personId)?.through == true }
        val through = were && person(personId)?.through == true
        if (!through && (members.size == 2 || members.size > 2 && were)) edit(groupId) { copy(oneForAll = false) }
    }

    /** Someone's own Everyday stays: it is a promise not to store anything, and only the user takes it back. */
    private suspend fun join(groupId: Long, personId: Long, before: List<Membership>, today: Long) {
        if (before.none { it.personId == personId }) edit(personId) { copy(solo = false) }
        insert(Membership(groupId, personId, today))
    }

    /** Takes someone out of a group. A group of one is no group, and two are a couple again. */
    @Transaction
    open suspend fun leave(groupId: Long, personId: Long, today: Long) {
        val members = memberships().filter { it.groupId == groupId }
        release(groupId, if (members.size <= 2) members else members.filter { it.personId == personId }, today)
        deleteMembership(groupId, personId)
        if (person(personId)?.afar == true) nearAgain(groupId)
        dissolveSmallGroups()
        if (members.size == 3 && person(groupId)?.oneForAll == false) edit(groupId) { copy(oneForAll = true) }
    }

    /** Removes a person with their history, or a group without touching its people. */
    @Transaction
    open suspend fun remove(id: Long, today: Long) {
        val all = memberships()
        val far = person(id)?.afar == true
        release(id, all.filter { it.groupId == id }, today)
        for (g in all.filter { it.personId == id }.map { it.groupId }) {
            val members = all.filter { it.groupId == g }
            if (members.size <= 2) release(g, members.filter { it.personId != id }, today)
        }
        setVia(id, 0)
        deletePerson(id)
        if (far) for (m in all) if (m.personId == id) nearAgain(m.groupId)
        dissolveSmallGroups()
    }

    /** Whoever was far away has left, and nobody else in the group is. Otherwise it would be said of the others too, later on. */
    private suspend fun nearAgain(groupId: Long) {
        if (memberships().none { it.groupId == groupId && person(it.personId)?.afar == true }) edit(groupId) { copy(afar = false) }
    }

    /** Before people stand alone again: remember what was true as a group, and ask no more often than it did. */
    private suspend fun release(groupId: Long, leaving: List<Membership>, today: Long) {
        val g = person(groupId) ?: return
        if (g.everyday) markSeen(g, leaving, today)
        // Everyone keeps their own. Said of the group alone, it was about all of them.
        val far = g.afar && memberships().none { it.groupId == groupId && person(it.personId)?.afar == true }
        val others = memberships().filter { it.groupId != groupId }.map { it.personId }.toSet()
        // The holidays also for someone still in another group, as they were chosen for them too.
        for (m in leaving) edit(m.personId) {
            (if (solo || m.personId in others) this else copy(goalDays = maxOf(goalDays, g.goalDays), goalMode = if (g.goalMode == GoalMode.NONE) g.goalMode else goalMode,
                climb = climb && g.climb, afar = afar || far)).greetAlso(g.holidays)
        }
    }

    /** Whoever was seen every day until now was in touch until now, although nothing of it was stored. */
    private suspend fun markSeen(p: Person, members: List<Membership>, today: Long) {
        val since = p.everydaySince ?: return
        forgetSync()
        setSeenUntil(members.filter { maxOf(it.joined, since) < today }.map { it.personId } + listOf(p.id).filter { since < today }, today)
    }

    @Transaction
    open suspend fun setEveryday(id: Long, on: Boolean, today: Long) {
        val p = person(id) ?: return
        if (!on) markSeen(p, memberships().filter { it.groupId == id }, today)
        edit(id) { copy(everydaySince = if (on) everydaySince ?: today else null, lastNotified = null, reminders = 0, snoozeUntil = null) }
    }

    @Query("UPDATE person SET seenUntil = :day WHERE id IN (:ids)")
    abstract suspend fun setSeenUntil(ids: List<Long>, day: Long)
    /** Only for these: someone else who was there too keeps it. */
    @Query("DELETE FROM event WHERE source = 'manual' AND sourceKey = :key AND personId IN (:people)")
    abstract suspend fun deleteFor(key: String, people: Collection<Long>)
    /** One moment, so it says the same for everyone it was for. Only about what the user did, never about a call or a message. */
    @Query("UPDATE event SET note = :note WHERE source = 'manual' AND sourceKey = :key AND kind = 'DO'")
    abstract suspend fun setNote(key: String, note: String?)

    // Identities
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insert(i: Identity): Long
    @Query("DELETE FROM identity WHERE id = :id")
    abstract suspend fun deleteIdentity(id: Long)
    @Query("DELETE FROM identity WHERE kind = 'NAME' AND origin = 'USER' AND channel = :channel AND normalized = :normalized")
    abstract suspend fun deleteUserName(channel: Channel, normalized: String)

    // Events
    @Query("SELECT * FROM event ORDER BY time DESC")
    abstract fun watchEvents(): Flow<List<Event>>
    @Query("SELECT * FROM event WHERE personId = :personId ORDER BY time DESC")
    abstract suspend fun events(personId: Long): List<Event>
    @Query("SELECT * FROM event ORDER BY time DESC")
    abstract suspend fun allEvents(): List<Event>
    @Query("SELECT EXISTS (SELECT 1 FROM event WHERE time < :time)")
    abstract suspend fun hasEventsBefore(time: Long): Boolean
    @Query("DELETE FROM event WHERE time < :time")
    abstract suspend fun deleteEventsBefore(time: Long)
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insert(e: Event): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertAll(e: List<Event>)
    /** For what is kept once a day: the latest takes the place of the one before. */
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun insertLatest(e: List<Event>)
    /** Version 0.14 kept up to one an hour, for a year back. */
    @Query("DELETE FROM event WHERE source = 'beeper' AND sourceKey GLOB '[A-Z]*'")
    abstract suspend fun dropHourlyBeeper(): Int
    @Query("DELETE FROM event WHERE id = :id")
    abstract suspend fun deleteEvent(id: Long)
    @Query("DELETE FROM event WHERE identityId = :identityId")
    abstract suspend fun deleteEventsVia(identityId: Long)
    @Query("""SELECT EXISTS(SELECT 1 FROM event WHERE personId = :personId AND kind = 'CALL' AND channel = :channel
        AND source = 'notification' AND time BETWEEN :from AND :to)""")
    abstract suspend fun hasCall(personId: Long, channel: Channel, from: Long, to: Long): Boolean

    /** A text can arrive both as a notification and through the SMS store, and any message also through Beeper. Keep the original. */
    @Query("""DELETE FROM event WHERE source = 'notification' AND channel IN ('SMS', 'BEEPER') AND EXISTS(
        SELECT 1 FROM event s WHERE s.personId = event.personId AND s.kind = event.kind
        AND (s.source = 'sms' OR event.channel = 'BEEPER' AND s.source = 'notification' AND s.channel != 'BEEPER')
        AND s.direction = event.direction AND ABS(s.time - event.time) < 60000)""")
    abstract suspend fun dropDuplicateTexts()

    @Query("DELETE FROM event WHERE personId = :personId AND (time < :before OR kind NOT IN ('MEET', 'DO'))")
    abstract suspend fun deleteHistory(personId: Long, before: Long)

    // Unknown senders
    @Query("SELECT * FROM sender WHERE ignored = 0 ORDER BY lastSeen DESC")
    abstract fun watchSenders(): Flow<List<Sender>>
    @Query("SELECT * FROM sender")
    abstract suspend fun senders(): List<Sender>
    @Query("SELECT * FROM sender WHERE channel = :channel AND normalized = :normalized")
    abstract suspend fun sender(channel: Channel, normalized: String): Sender?
    @Insert abstract suspend fun insert(s: Sender): Long
    @Query("UPDATE sender SET lastSeen = MAX(lastSeen, :time) WHERE id = :id")
    abstract suspend fun touchSender(id: Long, time: Long)
    @Query("DELETE FROM sender WHERE id = :id")
    abstract suspend fun deleteSender(id: Long)
    @Query("DELETE FROM sender WHERE ignored = 0 AND lastSeen < :before")
    abstract suspend fun pruneSenders(before: Long)
    @Query("DELETE FROM sighting WHERE time < :before")
    abstract suspend fun pruneSightings(before: Long)
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insert(s: Sighting): Long
    @Query("SELECT * FROM sighting WHERE senderId = :id")
    abstract suspend fun sightings(id: Long): List<Sighting>

    // Settings
    @Query("SELECT value FROM setting WHERE `key` = :key")
    abstract suspend fun setting(key: String): Long?
    @Query("SELECT value FROM setting WHERE `key` = :key")
    abstract fun watchSetting(key: String): Flow<Long?>
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun put(s: Setting)
    @Query("SELECT * FROM setting WHERE `key` LIKE :like")
    abstract fun watchSettings(like: String): Flow<List<Setting>>
    @Query("SELECT * FROM setting WHERE `key` LIKE :like")
    abstract suspend fun settings(like: String): List<Setting>
    @Query("DELETE FROM setting WHERE `key` LIKE :like AND value < :before")
    abstract suspend fun pruneSettings(like: String, before: Long)
    @Query("DELETE FROM setting WHERE `key` = :key")
    abstract suspend fun deleteSetting(key: String)
    @Query("SELECT `key` FROM setting WHERE `key` LIKE 'off.%'")
    abstract fun watchOff(): Flow<List<String>>
    @Query("DELETE FROM event WHERE source IN (:sources)")
    abstract suspend fun deleteFrom(sources: List<String>)
    @Query("DELETE FROM event WHERE source = :source AND sourceKey IN (:keys)")
    abstract suspend fun deleteFrom(source: String, keys: List<String>)
    @Query("SELECT EXISTS(SELECT 1 FROM event WHERE source = :source)")
    abstract suspend fun hasFrom(source: String): Boolean
    @Query("DELETE FROM event WHERE sourceKey LIKE 'calendar-%'")
    abstract suspend fun deleteFromCalendar()
    @Query("DELETE FROM sender")
    abstract suspend fun deleteSenders()
    /** Everything that came in this way. Names matched by hand stay, in case it is turned on again. */
    @Transaction
    open suspend fun deleteAll(a: Access) {
        deleteFrom(a.sources.toList())
        if (a == Access.CHATS) deleteSenders()
        if (a == Access.CALENDAR) { deleteFromCalendar(); pruneSettings("calendar.%", Long.MAX_VALUE); pruneSettings("creating.%", Long.MAX_VALUE) }
    }

    /** The next sync reads everything again. */
    @Query("DELETE FROM setting WHERE `key` LIKE 'sync.%'")
    abstract suspend fun forgetSync()

    @Transaction
    open suspend fun add(p: Person, identities: List<Identity>): Long {
        val id = insert(p)
        identities.forEach { insert(it.copy(personId = id)) }
        forgetSync()
        claimSenders()
        return id
    }

    @Query("SELECT * FROM identity WHERE personId = :id AND origin = 'CONTACTS'")
    abstract suspend fun contactIdentities(id: Long): List<Identity>

    /** Takes over what the address book says; names linked by hand stay. */
    @Transaction
    open suspend fun refresh(p: Person, fromContacts: List<Identity>) {
        setContact(p.id, p.contactId, p.lookupKey, p.name, p.photoUri)
        val old = contactIdentities(p.id)
        val oldKeys = old.map(::identityKey).toSet()
        val newKeys = fromContacts.map(::identityKey).toSet()
        if (oldKeys == newKeys) return
        old.filter { identityKey(it) !in newKeys }.forEach { deleteIdentity(it.id) }
        val added = fromContacts.filter { identityKey(it) !in oldKeys }
        added.forEach { insert(it.copy(personId = p.id)) }
        if (added.any { it.kind != IdentityKind.EMAIL }) forgetSync()
        claimSenders()
    }

    @Transaction
    open suspend fun record(seen: List<Seen>) = seen.forEach { recordOne(it) }

    private suspend fun recordOne(s: Seen) {
        val m = match(people(), s)
        if (m != null) { addSeen(m.person.id, m.identity, s); return }
        // The number says it is a namesake. Kept, it would later be credited by name.
        if (s.uri != null && match(people(), s.copy(uri = null)) != null) return
        val normalized = cleanName(s.name)
        if (normalized.isEmpty()) return
        val known = sender(s.channel, normalized)
        if (known?.ignored == true) return
        val id = known?.id ?: insert(Sender(channel = s.channel, name = displayName(s.name), normalized = normalized, lastSeen = s.time))
        touchSender(id, s.time)
        insert(Sighting(senderId = id, kind = s.kind, direction = s.direction, time = s.time, sourceKey = s.key))
    }

    private suspend fun addSeen(personId: Long, via: Identity?, s: Seen) {
        if (personId in unrecorded()) return
        // A call notification refreshes for as long as the call runs; count one per app per few hours.
        if (s.kind == app.closer.domain.Kind.CALL && hasCall(personId, s.channel, s.time - CALL_MERGE, s.time + CALL_MERGE)) return
        insert(Event(personId = personId, kind = s.kind, channel = s.channel, direction = s.direction, time = s.time,
            source = Event.NOTIFICATION, sourceKey = s.key, identityId = via?.takeIf { it.origin == Origin.USER }?.id))
    }

    /** "This Messenger name is Mum": remembers it and credits what was already seen. */
    @Transaction
    open suspend fun link(sender: Sender, personId: Long) {
        deleteUserName(sender.channel, sender.normalized)
        insert(app.closer.domain.identity(personId, IdentityKind.NAME, sender.name, Origin.USER, sender.channel))
        claimSenders()
        forgetSync()
    }

    @Transaction
    open suspend fun unlink(identity: Identity, now: Long) {
        // What came in under this name goes back to the names that can be linked.
        val seen = events(identity.personId).filter { it.identityId == identity.id }
        deleteEventsVia(identity.id)
        deleteIdentity(identity.id)
        if (seen.isEmpty()) return
        val latest = seen.maxOf { it.time }
        val id = sender(identity.channel, identity.normalized)?.id
            ?: insert(Sender(channel = identity.channel, name = identity.value, normalized = identity.normalized, lastSeen = latest))
        // Counted from now, so a slip can be mended before old names are cleared away.
        touchSender(id, now)
        // What Beeper gave lately is read again once the name is linked.
        seen.filter { it.source == Event.NOTIFICATION || it.time < now - BEEPER_LOOK_BACK }.forEach { insert(Sighting(senderId = id, kind = it.kind, direction = it.direction, time = it.time, sourceKey = it.sourceKey)) }
    }

    @Transaction
    open suspend fun edit(id: Long, change: Person.() -> Person) {
        val was = person(id) ?: return
        // Asked for something else from now on, so what went unanswered before does not count.
        val now = was.change().let { if (it.afar != was.afar && it.counting != was.counting) it.copy(reminders = 0, snoozeUntil = null) else it }
        update(now)
        // A new goal starts afresh, also on the home screen.
        fun Person.goal() = listOf(goalMode, goalDays, counting, countIncoming, oneForAll)
        if (was.goal() != now.goal()) deleteSetting("${Stage.ASIDE}$id")
    }

    @Query("UPDATE OR IGNORE event SET personId = :to WHERE personId = :from")
    abstract suspend fun moveEvents(from: Long, to: Long)
    @Query("UPDATE OR IGNORE identity SET personId = :to WHERE personId = :from AND origin = 'USER'")
    abstract suspend fun moveNames(from: Long, to: Long)

    /** Two people linked into one contact on the phone become one here too, keeping the more active goal. */
    @Transaction
    open suspend fun mergeLinked() {
        val same = people().map { it.person }.filter { it.lookupKey.isNotEmpty() }.groupBy { it.lookupKey }.values.filter { it.size > 1 }
        for (rows in same) {
            val order = rows.sortedWith(compareBy({ !it.everyday }, { it.paused }, { it.goalMode == GoalMode.NONE }, { it.goalDays }, { it.id }))
            val grouped = memberships().map { it.personId }.toSet()
            val listed = rows.any { it.solo || it.id !in grouped }
            for (extra in order.drop(1)) {
                moveEvents(extra.id, order.first().id)
                moveNames(extra.id, order.first().id)
                if (listed) edit(order.first().id) { copy(solo = true) }
                edit(order.first().id) { copy(climb = climb && extra.climb, afar = afar || extra.afar, 
                    // Not one that is over instead of one to come.
                    helloOn = listOfNotNull(helloOn, extra.helloOn).maxOrNull(),
                    // With a phone on either card they can be reached there.
                    via = if (extra.through) via else null).greetAlso(extra.holidays) }
                for (s in settings("calendar.%")) if (s.key.endsWith(".${extra.id}")) put(s.copy(key = s.key.removeSuffix("${extra.id}") + order.first().id))
                setVia(extra.id, order.first().id)
                moveMemberships(extra.id, order.first().id)
                deletePerson(extra.id)
            }
        }
        // Both of a couple can turn out to be the same person, who is then greeted as the couple was.
        for ((g, left) in memberships().groupBy { it.groupId }) if (left.size < 2) person(g)?.let { was -> for (m in left) edit(m.personId) { greetAlso(was.holidays) } }
        dissolveSmallGroups()
        if (same.isNotEmpty()) claimSenders()
    }

    /** Moves unknown senders that now match someone over to that person. */
    private suspend fun claimSenders() {
        val people = people()
        for (sender in senders().filterNot { it.ignored }) {
            val probe = Seen(sender.channel, sender.name, null, app.closer.domain.Kind.TEXT, app.closer.domain.Direction.IN, 0)
            val m = match(people, probe) ?: continue
            for (g in sightings(sender.id)) addSeen(m.person.id, m.identity, probe.copy(kind = g.kind, direction = g.direction, time = g.time))
            deleteSender(sender.id)
        }
    }

    @Transaction
    open suspend fun replaceAll(people: List<Person>, identities: List<Identity>, events: List<Event>, memberships: List<Membership>) {
        people().forEach { deletePerson(it.person.id) }
        people.forEach { insert(it) }
        identities.forEach { insert(it) }
        insertAll(events)
        memberships.forEach { insert(it) }
        // Said about other people, whose ids may now belong to someone else.
        pruneSettings("calendar.%", Long.MAX_VALUE)
        pruneSettings("creating.%", Long.MAX_VALUE)
        pruneSettings("hello.%", Long.MAX_VALUE)
        pruneSettings("stage.%", Long.MAX_VALUE)
        pruneSettings("${Repository.SKIPPED}%", Long.MAX_VALUE)
        pruneSettings("${Repository.CHECKED}%", Long.MAX_VALUE)
        claimSenders()
        forgetSync()
    }

    companion object {
        private const val CALL_MERGE = 4 * 3600_000L
    }
}

internal fun identityKey(i: Identity) = Triple(i.kind, i.channel, i.normalized)
