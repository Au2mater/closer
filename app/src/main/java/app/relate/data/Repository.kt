package app.relate.data

import android.Manifest.permission.READ_CONTACTS
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import app.relate.domain.Channel
import app.relate.domain.Direction
import app.relate.domain.Event
import app.relate.domain.Identity
import app.relate.domain.Kind
import app.relate.domain.Person
import app.relate.domain.Seen
import app.relate.domain.Setting
import app.relate.domain.relax
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Clock
import java.time.LocalDate
import java.util.UUID

fun Context.has(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

@Serializable
data class Backup(val version: Int, val people: List<Person>, val identities: List<Identity>, val events: List<Event>)

class Repository(
    private val context: Context,
    val dao: RelateDao,
    private val addressBook: AddressBook,
    private val sources: List<ContactSource>,
    private val clock: Clock,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val syncing = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    fun today(): LocalDate = LocalDate.now(clock)

    /** Updates contacts, then reads what is new from every source we may read. */
    suspend fun sync() = withContext(io) {
        syncing.withLock {
            if (context.has(READ_CONTACTS)) for (w in dao.people()) attempt("a contact") {
                addressBook.find(w.person)?.let { c ->
                    dao.refresh(w.person.copy(contactId = c.contactId, lookupKey = c.lookupKey, name = c.name, photoUri = c.photoUri), c.identities)
                }
            }
            dao.mergeLinked()
            val people = dao.people().filterNot { it.person.everyday }
            for (s in sources) if (context.has(s.permission)) attempt(s.id) {
                val key = "sync.${s.id}"
                val started = clock.millis()
                val since = ((dao.setting(key) ?: 0) - OVERLAP).coerceAtLeast(0)
                dao.insertAll(s.read(people, since))
                dao.put(Setting(key, started))
            }
            dao.dropDuplicateTexts()
            val old = clock.millis() - KEEP_UNKNOWN
            dao.pruneSenders(old)
            dao.pruneSightings(old)
        }
    }

    /** Adds the picked contact, or finds it if already watched. Returns the person and whether they are new. */
    suspend fun add(picked: Uri): Pair<Long, Boolean>? = withContext(io) {
        val card = addressBook.read(picked) ?: return@withContext null
        syncing.withLock {
            dao.people().firstOrNull { it.person.lookupKey == card.lookupKey }?.let { return@withLock it.person.id to false }
            dao.add(Person(contactId = card.contactId, lookupKey = card.lookupKey, name = card.name, photoUri = card.photoUri,
                created = today().toEpochDay()), card.identities) to true
        }
    }

    suspend fun record(seen: List<Seen>) = withContext(io) { if (seen.isNotEmpty()) dao.record(seen) }

    suspend fun log(personId: Long, kind: Kind, date: LocalDate, direction: Direction = Direction.UNKNOWN) {
        val now = clock.instant()
        // Something logged for an earlier day gets noon, so time zones cannot move it to another date.
        val time = if (date == today()) now else date.atTime(12, 0).atZone(clock.zone).toInstant()
        dao.insert(Event(personId = personId, kind = kind, channel = Channel.ANY, direction = direction,
            time = time.toEpochMilli(), source = Event.MANUAL, sourceKey = UUID.randomUUID().toString()))
    }

    /**
     * From now on nothing about this person is stored, and what there is stays out of sight.
     * Switched off again, the next sync fills in what the phone itself remembers.
     */
    suspend fun setEveryday(personId: Long, on: Boolean) = syncing.withLock {
        dao.edit(personId) {
            copy(everydaySince = if (on) everydaySince ?: today().toEpochDay() else null, lastNotified = null, reminders = 0, snoozeUntil = null)
        }
        if (!on) dao.forgetSync()
    }

    /** The invitation counts from the day it is switched on. */
    suspend fun setTogether(personId: Long, days: Int) = dao.edit(personId) {
        copy(togetherDays = days.coerceIn(0, 999), snoozeUntil = null, lastNotified = if (togetherDays == 0) today().toEpochDay() else lastNotified)
    }

    /** Everything from before they were seen every day. */
    suspend fun deleteHistory(personId: Long) {
        val since = dao.person(personId)?.everydaySince ?: return
        dao.deleteHistory(personId, LocalDate.ofEpochDay(since).atStartOfDay(clock.zone).toInstant().toEpochMilli())
    }

    suspend fun relax(personId: Long) {
        val events = dao.events(personId)
        dao.edit(personId) { relax(this, events, today(), clock.zone) }
    }

    suspend fun export(): String = json.encodeToString(Backup(1, dao.people().map { it.person }, dao.people().flatMap { it.identities }, dao.allEvents()))

    /** Replaces everything. Throws IllegalArgumentException if the text is not one of our backups. */
    suspend fun import(text: String) {
        val b = json.decodeFromString<Backup>(text)
        require(b.version == 1) { "Unknown backup version" }
        syncing.withLock { dao.replaceAll(b.people, b.identities, b.events) }
    }

    private suspend fun attempt(what: String, block: suspend () -> Unit) = try { block() }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        // One unreadable source must not stop the others; it is retried on the next sync.
        catch (e: RuntimeException) { Log.w("Closer", "Could not read $what", e); Unit }

    private companion object {
        const val DAY = 24 * 3600_000L
        const val OVERLAP = 2 * DAY
        const val KEEP_UNKNOWN = 90 * DAY
    }
}
