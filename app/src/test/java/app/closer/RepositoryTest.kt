package app.closer

import android.Manifest.permission.*
import android.app.Notification
import android.app.NotificationManager
import android.app.Person as AndroidPerson
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import app.closer.data.AddressBook
import app.closer.data.Db
import app.closer.data.PhoneCalendar
import app.closer.data.Repository
import app.closer.data.READ_BEEPER
import app.closer.domain.*
import app.closer.notify.ReminderActions
import app.closer.notify.Reminders
import app.closer.notify.lasted
import app.closer.notify.parseNotification
import app.closer.work.DailyCheck
import app.closer.ui.MainViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import app.closer.notify.MessageActivity
import app.closer.notify.chat
import app.closer.notify.ways
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class RepositoryTest {
    private val app = ApplicationProvider.getApplicationContext<CloserApp>()
    private val repo get() = app.repository
    private val dao get() = repo.dao
    private val now = System.currentTimeMillis()
    private fun ago(days: Int) = now - days * 86_400_000L

    private var contacts = listOf(FakeContact(1, "Mum", listOf("+45 12 34 56 78"), listOf("Mum", "Anne J")), FakeContact(2, "Bo", listOf("87654321")))
    private var calls = listOf<Map<String, Any?>>()
    private var sms = listOf<Map<String, Any?>>()
    private var mms = listOf<Map<String, Any?>>()
    private var addresses = mapOf<String, List<Map<String, Any?>>>()

    private fun call(number: String?, date: Long, seconds: Int, type: Int) = mapOf("number" to number, "date" to date, "duration" to seconds, "type" to type)
    private fun text(address: String, date: Long, type: Int) = mapOf("address" to address, "date" to date, "type" to type)

    @Before fun setUp() {
        shadowOf(app).grantPermissions(READ_CONTACTS, READ_CALL_LOG, READ_SMS, POST_NOTIFICATIONS)
        fakeContacts { contacts }
        fun since(rows: List<Map<String, Any?>>, args: Array<String>?) = rows.filter { (it["date"] as Long) >= args!![0].toLong() }
        fake("call_log") { _, _, a -> since(calls, a) }
        fake("sms") { _, _, a -> since(sms, a) }
        fake("mms") { uri, _, a -> if (uri.lastPathSegment == "addr") addresses[uri.pathSegments[0]].orEmpty() else since(mms, a) }
    }

    private suspend fun add(id: Int) = repo.add(Uri.parse("content://com.android.contacts/contacts/lookup/k$id/$id"))!!.first
    private suspend fun events(id: Long) = dao.events(id)

    @Test(timeout = 20_000) fun slowPullStopsSpinningWithoutLosingLateCalls() = runBlocking {
        val mum = add(1)
        val model = MainViewModel(app)
        val main = shadowOf(android.os.Looper.getMainLooper())
        val queried = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val reads = java.util.concurrent.atomic.AtomicInteger()
        fake("call_log") { _, _, _ ->
            reads.incrementAndGet()
            queried.countDown()
            release.await()
            listOf(call("12345678", now, 60, 2))
        }
        try {
            model.update()
            assertTrue(queried.await(5, java.util.concurrent.TimeUnit.SECONDS))
            main.idleFor(7, java.util.concurrent.TimeUnit.SECONDS)
            assertTrue(model.updating.value)
            main.idleFor(2, java.util.concurrent.TimeUnit.SECONDS)
            assertFalse(model.updating.value)
            assertEquals("Still updating in the background.", model.message.value)
            model.update()
            main.idleFor(1, java.util.concurrent.TimeUnit.SECONDS)
            assertFalse(model.updating.value)
            assertNull(dao.setting("sync.calls"))
        } finally { release.countDown() }
        dao.watchEvents().first { rows -> rows.any { it.personId == mum && it.kind == Kind.CALL } }
        repo.refreshActivity()
        assertEquals(2, reads.get())
        assertEquals(1, events(mum).size)
    }

    @Test fun pullReadsActivityWithoutReopeningContactsOrCalendar() = runBlocking {
        val mum = add(1)
        calendar()
        beeper()
        repo.sync()
        var queries = 0
        fakeContacts(onQuery = { queries++ }) { contacts }
        fake("com.android.calendar") { _, _, _ -> queries++; emptyList() }
        calls = listOf(call("12345678", now - 3000, 60, 2))
        sms = listOf(text("12345678", now - 2000, 1))
        chats = listOf(chat("a", "Mum"))
        messages = mapOf("a" to listOf(now - 1000 to true))
        repeat(2) { repo.refreshActivity() }
        assertEquals(0, queries)
        assertEquals(listOf(Event.BEEPER, Event.SMS, Event.CALLS), events(mum).map { it.source })
        repo.sync()
        assertTrue(queries > 0)
    }

    @Test(timeout = 20_000) fun pullRechecksALogAlreadyReadDuringOpening() = runBlocking {
        val mum = add(1)
        val queried = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        fake("call_log") { _, _, _ ->
            val snapshot = calls
            queried.countDown()
            release.await()
            snapshot
        }
        val opening = launch(Dispatchers.IO) { repo.sync() }
        val pull = try {
            assertTrue(queried.await(5, java.util.concurrent.TimeUnit.SECONDS))
            calls = listOf(call("12345678", now, 60, 2))
            launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { repo.refreshActivity() }
        } finally { release.countDown() }
        opening.join()
        pull.join()
        assertEquals(Kind.CALL, events(mum).single().kind)
    }

    @Test fun readsCallsAndTextsButNotAttempts() = runBlocking {
        calls = listOf(call("12345678", ago(3), 60, 2), call("+4512345678", ago(2), 0, 2), call("12345678", ago(1), 0, 3),
            call("99999999", ago(1), 60, 1), call(null, ago(1), 60, 1))
        sms = listOf(text("+4512345678", ago(5), 1), text("12345678", ago(6), 2), text("BANK", ago(1), 1))
        val mum = add(1)
        repo.sync()
        assertEquals(listOf(Kind.CALL to Direction.OUT, Kind.TEXT to Direction.IN, Kind.TEXT to Direction.OUT), events(mum).map { it.kind to it.direction })
        repo.sync()
        assertEquals(3, events(mum).size)
    }

    @Test fun readsPictureMessagesAndWhatYouSendToGroups() = runBlocking {
        fun row(id: Long, days: Int, box: Int) = mapOf("_id" to id, "date" to ago(days) / 1000, "msg_box" to box)
        fun addr(a: String, type: Int) = mapOf("address" to a, "type" to type)
        mms = listOf(row(1, 2, 1), row(2, 3, 2), row(3, 1, 1), row(4, 1, 2))
        addresses = mapOf(
            "1" to listOf(addr("+4512345678", 137), addr("me", 151)), "2" to listOf(addr("insert-address-token", 137), addr("12345678", 151)),
            "3" to listOf(addr("12345678", 137), addr("me", 151), addr("87654321", 151)), "4" to listOf(addr("me", 137), addr("12345678", 151), addr("87654321", 151)))
        val mum = add(1)
        repo.sync()
        // Newest first: one to several people, one received, one sent.
        assertEquals(listOf(Direction.OUT, Direction.IN, Direction.OUT), events(mum).map { it.direction })
    }

    @Test fun laterAddedPersonGetsFullHistory() = runBlocking {
        calls = listOf(call("87654321", ago(200), 60, 1))
        add(1); repo.sync()
        val bo = add(2); repo.sync()
        assertEquals(1, events(bo).size)
    }

    @Test fun addingTwiceFindsTheSamePerson() = runBlocking {
        assertEquals(add(1), add(1))
        assertEquals(1, dao.people().size)
    }

    @Test fun refreshBatchesContactQueriesAndKeepsDetailsSeparate() = runBlocking {
        val mum = add(1)
        val bo = add(2)
        contacts = contacts.reversed().map { it.copy(phones = listOf("5555555${it.id}")) }
        var queries = 0
        fakeContacts(onQuery = { queries++ }) { contacts }
        repeat(2) {
            queries = 0
            repo.sync()
            assertEquals(5, queries)
            assertEquals(mapOf(mum to listOf("55555551"), bo to listOf("55555552")), dao.people().associate { it.person.id to it.phones })
        }
    }

    @Test fun failedBatchFallsBackToIndividualContacts() = runBlocking {
        val mum = add(1)
        val bo = add(2)
        contacts = contacts.map { it.copy(name = "Updated ${it.name}") }
        var first = true
        fakeContacts(onQuery = {
            if (first) {
                first = false
                throw IllegalArgumentException("Batch query rejected")
            }
        }) { contacts }
        repo.sync()
        assertEquals("Updated Mum", dao.person(mum)!!.name)
        assertEquals("Updated Bo", dao.person(bo)!!.name)
    }

    @Test fun staleContactIdFollowsTheLookupKey() = runBlocking {
        val mum = add(1)
        dao.edit(mum) { copy(contactId = 2) }
        repo.sync()
        assertEquals(1L, dao.person(mum)!!.contactId)
        assertEquals("Mum", dao.person(mum)!!.name)
    }

    @Test fun followsRenamesAndNewNumbers() = runBlocking {
        calls = listOf(call("55555555", ago(50), 60, 1))
        val mum = add(1); repo.sync()
        assertEquals(0, events(mum).size)
        contacts = listOf(FakeContact(1, "Mamma", listOf("55555555")))
        repo.sync()
        assertEquals("Mamma", dao.person(mum)!!.name)
        assertEquals(1, events(mum).size)
    }

    @Test fun mergedContactsDoNotBreakSync() = runBlocking {
        val mum = add(1); val bo = add(2)
        dao.update(dao.person(bo)!!.copy(lookupKey = "k1", contactId = 1))
        dao.put(Setting(Agenda.aboutKey(5, bo), 1))
        calls = listOf(call("12345678", ago(1), 60, 1))
        repo.log(bo, Kind.MEET, repo.today())
        dao.edit(bo) { copy(goalDays = 7) }
        repo.sync(); repo.sync()
        assertEquals(listOf(bo to 7), dao.people().map { it.person.id to it.person.goalDays })
        assertEquals(setOf(Kind.MEET, Kind.CALL), events(bo).map { it.kind }.toSet())
    }

    private fun seen(name: String, time: Long, channel: Channel = Channel.MESSENGER, kind: Kind = Kind.TEXT) = Seen(channel, name, null, kind, Direction.IN, time)

    @Test fun linkingANameCreditsEarlierMessagesAndCanBeUndone() = runBlocking {
        val mum = add(1)
        repo.record(listOf(seen("Anne Marie", ago(4)), seen("Anne Marie", ago(2)), seen("Stranger", ago(1))))
        assertEquals(0, events(mum).size)
        dao.link(dao.senders().first { it.name == "Anne Marie" }, mum)
        assertEquals(2, events(mum).size)
        assertEquals(listOf("Stranger"), dao.senders().map { it.name })
        repo.record(listOf(seen("Anne Marie", ago(0))))
        assertEquals(3, events(mum).size)
        repo.sync()
        repo.unlink(dao.people().single().identities.single { it.origin == Origin.USER })
        assertEquals(0, events(mum).size)
        // Linked to the wrong one? Nothing is lost.
        val bo = add(2)
        dao.link(dao.senders().first { it.name == "Anne Marie" }, bo)
        assertEquals(3, events(bo).size)
    }

    @Test fun contactTakesTheReminderDown() = runBlocking {
        calls = listOf(call("12345678", ago(20), 60, 2))
        val mum = add(1); add(2)
        dailyCheck()
        clearAnswered()
        assertEquals(1, shown.size)
        repo.record(listOf(seen("Mum", now)))
        clearAnswered()
        assertEquals(0, shown.size)
        assertEquals(1, dao.person(mum)!!.reminders)
    }
    private suspend fun clearAnswered() = Reminders(app).clearAnswered(repo, app.clock.zone)

    @Test fun clockFollowsThePhone() {
        val before = java.util.TimeZone.getDefault()
        try {
            repo.today()
            for (zone in listOf("Asia/Tokyo", "America/New_York")) {
                java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(zone))
                assertEquals(java.time.LocalDate.now(java.time.ZoneId.of(zone)), repo.today())
            }
        } finally { java.util.TimeZone.setDefault(before) }
    }

    @Test fun messagesSeenBeforeAddingSomeoneCount() = runBlocking {
        repo.record(listOf(seen("Mum", ago(4), Channel.WHATSAPP), seen("Anne J", ago(3), Channel.VIBER)))
        assertEquals(2, events(add(1)).size)
        assertEquals(0, dao.senders().size)
    }

    @Test fun ignoredNamesStayIgnored() = runBlocking {
        dao.insert(Sender(channel = Channel.MESSENGER, name = "Shop", normalized = "shop", lastSeen = ago(1), ignored = true))
        repo.record(listOf(seen("Shop", ago(0))))
        assertTrue(dao.senders().single().ignored)
        assertEquals(0, dao.sightings(dao.senders().single().id).size)
    }

    @Test fun oneTextSeenTwiceIsOneEvent() = runBlocking {
        val mum = add(1)
        repo.record(listOf(seen("Mum", ago(1) + 900, Channel.SMS)))
        sms = listOf(text("12345678", ago(1), 1))
        repo.sync()
        assertEquals(listOf("sms"), events(mum).map { it.source })
    }

    @Test fun aMessageAlsoSeenThroughBeeperIsOneEvent() = runBlocking {
        val mum = add(1)
        repo.record(listOf(seen("Mum", ago(1) + 900, Channel.BEEPER), seen("Mum", ago(1), Channel.WHATSAPP), seen("Mum", ago(0), Channel.BEEPER)))
        repo.sync()
        assertEquals(listOf(Channel.BEEPER, Channel.WHATSAPP), events(mum).map { it.channel })
    }

    private var chats = listOf<Map<String, Any?>>()
    private var members = mapOf<String, List<String>>()
    private var messages = mapOf<String, List<Pair<Long, Boolean>>>()
    private fun chat(room: String, title: String, protocol: String = "whatsapp", oneToOne: Int = 1) = mapOf("roomId" to room, "title" to title, "protocol" to protocol, "oneToOne" to oneToOne, "timestamp" to now)
    /** Refuses to give rows to anyone who did not say which page they want. */
    private fun beeper(newestFirst: Boolean = true) {
        shadowOf(app).grantPermissions(READ_BEEPER)
        fake("com.beeper.api") { uri, _, _ ->
            val rows = messages[uri.getQueryParameter("roomIds")].orEmpty().sortedBy { if (newestFirst) -it.first else it.first }
            val all = when (uri.path) {
                "/chats" -> chats
                "/contacts" -> members[uri.getQueryParameter("roomIds")].orEmpty().map { mapOf("displayName" to it, "itsMe" to if (it == "Me") 1 else 0) }
                "/messages" -> rows.map { (time, mine) -> mapOf("timestamp" to time, "isSentByMe" to if (mine) 1 else 0, "text_content" to "secret") }
                "/messages/count" -> return@fake listOf(mapOf("count" to rows.size))
                else -> error("Unexpected $uri")
            }
            all.drop(uri.getQueryParameter("offset")!!.toInt()).take(uri.getQueryParameter("limit")!!.toInt())
        }
    }

    @Test fun readsOnlyWhatYouSentThroughBeeper() = runBlocking {
        chats = listOf(chat("a", "Mum"), chat("b", "Family", oneToOne = 0), chat("c", "Stranger"), chat("d", "Bo", "signal"))
        messages = mapOf("a" to listOf(ago(1) to false, ago(3) to true, ago(400) to true), "b" to listOf(ago(1) to true), "c" to listOf(ago(1) to true))
        val mum = add(1); val bo = add(2)
        repo.sync()
        assertEquals(0, events(mum).size) // Not allowed, or not installed.
        beeper(); repo.sync(); repo.sync()
        events(mum).single().let { assertEquals(listOf(ago(3), Direction.OUT, Channel.WHATSAPP), listOf(it.time, it.direction, it.channel)) }
        assertEquals(0, events(bo).size)
        // People you write to but do not follow are not asked about.
        assertEquals(0, dao.senders().size)
    }

    @Test fun aMessageToASmallGroupCountsForAllInIt() = runBlocking {
        fun strangers(n: Int) = (1..n).map { "Stranger $it" }
        chats = listOf(chat("ten", "Family", oneToOne = 0), chat("eleven", "Football", oneToOne = 0))
        members = mapOf("ten" to listOf("Me", "Mum", "Bo") + strangers(7), "eleven" to listOf("Me", "Mum", "Bo") + strangers(8))
        messages = mapOf("ten" to listOf(ago(4) to true, ago(3) to false), "eleven" to listOf(ago(1) to true))
        val mum = add(1); val bo = add(2)
        val g = repo.group(mum, bo)!!
        dao.edit(g) { copy(oneForAll = false) }
        beeper(); repo.sync()
        for (id in listOf(mum, bo)) assertEquals(listOf(ago(4)), events(id).map { it.time })
        // Also for a group where one does not count for all.
        assertEquals(4, state(g).status.daysSince)
    }

    @Test fun readsLittleFromBeeperInEitherOrder() = runBlocking {
        chats = listOf(chat("a", "Mum"), chat("b", "Bo"), chat("old", "Mum", "signal") + ("timestamp" to ago(40)))
        // Hundreds in a row, a few old ones, and a chat without anything lately.
        messages = mapOf("a" to (0..400).map { ago(0) - it * 3_600_000L to true }, "b" to listOf(ago(29) to true, ago(31) to true), "old" to listOf(ago(1) to true))
        val mum = add(1); val bo = add(2)
        for (newestFirst in listOf(true, false)) {
            beeper(newestFirst); dao.forgetSync(); repo.sync()
            // Fifty messages an hour apart, one entry a day.
            assertTrue("${events(mum).size}", events(mum).size in 3..4)
            assertEquals(ago(0), events(mum).first().time)
            assertEquals(listOf(ago(29)), events(bo).map { it.time })
            (events(mum) + events(bo)).forEach { dao.deleteEvent(it.id) }
        }
    }

    @Test(timeout = 20_000) fun addingSomeoneDoesNotWaitForASlowRead() = runBlocking {
        val asked = java.util.concurrent.CountDownLatch(1); val answer = java.util.concurrent.CountDownLatch(1)
        calls = listOf(call("87654321", ago(5), 60, 1))
        add(1)
        shadowOf(app).grantPermissions(READ_BEEPER)
        fake("com.beeper.api") { _, _, _ -> asked.countDown(); answer.await(); emptyList() }
        val sync = launch(Dispatchers.IO) { repo.sync() }
        withContext(Dispatchers.IO) { asked.await() }
        val bo = try { withTimeoutOrNull(3000) { add(2) } } finally { answer.countDown() }
        assertNotNull("Waited for the sync", bo)
        sync.join(); repo.sync()
        // Added halfway through a sync, and still nothing is missed.
        assertEquals(1, events(bo!!).size)
    }

    @Test(timeout = 20_000) fun endsWhenBeeperKeepsGivingTheSamePage() = runBlocking {
        val mum = add(1)
        shadowOf(app).grantPermissions(READ_BEEPER)
        var asked = 0
        fake("com.beeper.api") { uri, _, _ ->
            check(++asked < 50) { "Still asking" }
            if (uri.path == "/chats") listOf(chat("a", "Mum")) else listOf(mapOf("timestamp" to ago(3), "isSentByMe" to 1))
        }
        repo.sync()
        assertEquals(1, events(mum).size)
    }

    @Test fun alternatingBeeperPagesCannotKeepAPullRunning() = runBlocking {
        val mum = add(1)
        val bo = add(2)
        shadowOf(app).grantPermissions(READ_BEEPER)
        var pages = 0
        fake("com.beeper.api") { uri, _, _ ->
            when (uri.path) {
                "/chats" -> {
                    check(++pages <= 4) { "Still cycling" }
                    if (pages % 2 == 1) listOf(chat("a", "Mum")) else listOf(chat("b", "Bo"))
                }
                else -> listOf(mapOf("timestamp" to ago(1), "isSentByMe" to 1))
            }
        }
        repo.refreshActivity()
        assertEquals(3, pages)
        assertEquals(1, events(mum).size)
        assertEquals(1, events(bo).size)
    }

    @Test fun keepsOneEntryADayFromBeeper() = runBlocking {
        val day = 86_400_000L
        val noon = repo.today().minusDays(1).atTime(12, 0).atZone(app.clock.zone).toInstant().toEpochMilli()
        chats = listOf(chat("a", "Mum")); messages = mapOf("a" to listOf(noon to true, noon + 1000 to true, noon - day to true))
        val mum = add(1)
        // Left by version 0.14.
        dao.insertAll(listOf(Event(personId = mum, kind = Kind.TEXT, channel = Channel.WHATSAPP, direction = Direction.OUT, time = ago(200), source = "beeper", sourceKey = "WHATSAPP-1")))
        beeper(); repo.sync()
        assertEquals(listOf(noon + 1000, noon - day), events(mum).map { it.time })
        messages = mapOf("a" to listOf(noon + 5000 to true)); repo.sync()
        assertEquals(listOf(noon + 5000, noon - day), events(mum).map { it.time })
        // Nothing of what the chat is called or holds.
        assertFalse(events(mum).any { "secret" in it.toString() || "Mum" in it.toString() })
    }

    @Test fun whatIsTurnedOffIsNotReadUntilTurnedOn() = runBlocking {
        chats = listOf(chat("a", "Mum")); messages = mapOf("a" to listOf(ago(3) to true)); beeper()
        calls = listOf(call("12345678", ago(5), 60, 1)); sms = listOf(text("12345678", ago(6), 1))
        val mum = add(1)
        repo.record(listOf(seen("Mum", ago(4)), seen("Stranger", ago(4)))); repo.log(mum, Kind.MEET, repo.today().minusDays(9))
        repo.sync()
        fun sources() = runBlocking { events(mum).map { it.source } }
        assertEquals(listOf("beeper", "notification", "calls", "sms", "manual"), sources())
        // Kept, but nothing is added.
        repo.use(Access.BEEPER, false); repo.use(Access.CHATS, false)
        messages = mapOf("a" to listOf(ago(1) to true)); repo.record(listOf(seen("Mum", ago(1)))); repo.sync()
        assertEquals(5, events(mum).size)
        // Or deleted, and only what came that way.
        repo.use(Access.CHATS, false, delete = true); repo.use(Access.PHONE, false, delete = true); repo.sync()
        assertEquals(listOf("beeper", "manual"), sources())
        assertEquals(0, dao.senders().size)
        // On again: what the phone still has comes back.
        repo.use(Access.PHONE, true); repo.use(Access.BEEPER, true); repo.sync()
        assertEquals(listOf("beeper", "beeper", "calls", "sms", "manual"), sources())
    }

    @Test fun deletingWhatWasReadDoesNotMakeEveryoneDue() = runBlocking {
        calls = listOf(call("12345678", ago(1), 60, 1))
        val mum = add(1); dao.edit(mum) { copy(created = 0) }; repo.sync()
        repo.use(Access.PHONE, false, delete = true); repo.sync()
        assertEquals(0, events(mum).size)
        assertFalse(state(mum).status.isDue)
        // Nor when something old is left.
        repo.use(Access.PHONE, true); repo.log(mum, Kind.MEET, repo.today().minusDays(200)); repo.sync()
        assertFalse(state(mum).status.isDue)
        repo.use(Access.PHONE, false, delete = true); dailyCheck()
        assertEquals(200, state(mum).status.daysSince)
        assertEquals(0, shown.size)
    }

    @Test fun turningTheCalendarOffForgetsPlans() = runBlocking {
        val mum = add(1)
        instances = listOf(instance(1, "Mum", 3), instance(2, "Mum", -3))
        calendar(); repo.sync()
        repo.met(state(mum).toConfirm!!.entry, listOf(mum))
        assertEquals(1, state(mum).plans.size)
        repo.use(Access.CALENDAR, false, delete = true); repo.sync()
        assertEquals(0 to 0, state(mum).let { it.plans.size to it.events.size })
        repo.use(Access.CALENDAR, true); repo.sync()
        assertEquals(1, state(mum).plans.size)
    }

    @Test fun beeperSignedOutIsReadLater() = runBlocking {
        messages = mapOf("a" to listOf(ago(20) to true))
        val mum = add(1)
        beeper(); repo.sync()
        chats = listOf(chat("a", "Mum")); repo.sync()
        assertEquals(1, events(mum).size)
    }

    @Test fun aLinkedNameAlsoFindsWhatYouSentThroughBeeper() = runBlocking {
        val mum = add(1)
        chats = listOf(chat("a", "Mummy")); messages = mapOf("a" to listOf(ago(5) to true)); beeper()
        repo.record(listOf(seen("Mummy", ago(2), Channel.BEEPER))); repo.sync()
        assertEquals(0, events(mum).size)
        dao.link(dao.senders().single(), mum); repo.sync()
        assertEquals(listOf(Direction.IN, Direction.OUT), events(mum).map { it.direction })
        // Sent longer ago than Beeper is asked about.
        val name = dao.people().single().identities.single { it.origin == Origin.USER }
        dao.insertAll(listOf(events(mum).last().let { it.copy(id = 0, time = ago(90), sourceKey = "90", identityId = name.id) }))
        repo.unlink(dao.people().single().identities.single { it.origin == Origin.USER }); repo.sync()
        assertEquals(0, events(mum).size)
        dao.link(dao.senders().single(), mum); repo.sync()
        assertEquals(listOf(ago(2), ago(5), ago(90)), events(mum).map { it.time })
        // Linked by hand comes before a contact who is really called that.
        contacts = contacts + FakeContact(3, "Mummy")
        val other = add(3); repo.sync()
        assertEquals(0, events(other).size)
    }

    @Test fun aCallCountsAfterTwentySeconds() = runBlocking {
        calls = listOf(call("12345678", ago(1), 20, 2), call("12345678", ago(2), 21, 2), call("12345678", ago(3), 20, 1), call("12345678", ago(4), 21, 1))
        val mum = add(1); repo.sync()
        assertEquals(listOf(ago(2), ago(4)), events(mum).map { it.time })
    }

    @Test fun shortCallsFromEarlierVersionsAreTakenOutOnce() = runBlocking {
        val mum = add(1); repo.sync()
        fun stored(time: Long, source: String = Event.CALLS, key: String = "$time", kind: Kind = Kind.CALL) =
            Event(personId = mum, kind = kind, channel = Channel.PHONE, direction = Direction.OUT, time = time, source = source, sourceKey = key)
        // What 0.46 left behind: a short call read long ago, a long one, one the phone no longer knows, and a call noted by hand.
        suspend fun before() { dao.insertAll(listOf(stored(ago(40)), stored(ago(41)), stored(ago(42)), stored(ago(40), Event.MANUAL, "note"))); dao.deleteSetting("checked.calls") }
        val kept = listOf(ago(40) to Event.MANUAL, ago(41) to Event.CALLS, ago(42) to Event.CALLS)
        calls = listOf(call("12345678", ago(40), 7, 2), call("12345678", ago(41), 60, 2))
        before()
        val old = repo.export()
        // Pulling down is enough, though it only looks for new calls otherwise.
        repo.refreshActivity()
        assertEquals(kept, events(mum).map { it.time to it.source })
        // It does not look again, except after an old backup.
        var queries = 0
        fake("call_log") { _, _, a -> queries++; calls.filter { (it["date"] as Long) >= a!![0].toLong() } }
        repo.sync()
        assertEquals(1, queries)
        repo.import(old); repo.sync()
        assertEquals(kept, events(mum).map { it.time to it.source })
    }

    @Test fun aLongChatCallIsOneCall() = runBlocking {
        val mum = add(1)
        repo.record((0..5).map { seen("Mum", now + it * 60_000, Channel.WHATSAPP, Kind.CALL) })
        assertEquals(1, events(mum).size)
    }

    @Test fun backupRoundTrip() = runBlocking {
        calls = listOf(call("12345678", ago(3), 60, 2))
        val mum = add(1); repo.sync()
        repo.log(mum, Kind.MEET, repo.today().minusDays(9))
        val text = repo.export(); val before = events(mum); val people = dao.people()
        dao.deletePerson(mum); add(2)
        repo.import(text)
        assertEquals(before, events(mum)); assertEquals(people, dao.people())
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.import("hello") } }
        assertEquals(people, dao.people())
    }

    // Notifications from chat apps

    private fun chat(vararg messages: Pair<String?, Long>, group: Boolean = false, title: String? = null): Notification {
        val style = Notification.MessagingStyle(AndroidPerson.Builder().setName("Me").build()).setGroupConversation(group)
        if (title != null) style.conversationTitle = title
        for ((from, time) in messages) style.addMessage("secret", time, from?.let { AndroidPerson.Builder().setName(it).build() })
        return Notification.Builder(app, "c").setSmallIcon(R.drawable.ic_chat).setStyle(style).build()
    }

    @Test fun readsWhoAndWhenFromChatNotifications() {
        val s = parseNotification(Channel.WHATSAPP, chat("Mum" to 10L, null to 20L), 99)
        assertEquals(listOf(Direction.IN to 10L, Direction.OUT to 20L), s.map { it.direction to it.time })
        assertEquals(setOf("Mum"), s.map { it.name }.toSet())
    }

    @Test fun readsBeeperButNotItsGroups() {
        assertEquals(Channel.BEEPER, Channel.ofPackage("com.beeper.android"))
        fun names(n: Notification) = parseNotification(Channel.BEEPER, n, 99).map { it.name }
        assertEquals(listOf("Mum"), names(chat("Mum" to 10L)))
        assertEquals(listOf("Mum"), names(chat("Mum" to 10L, title = "Mum (2 messages)")))
        assertEquals(emptyList<String>(), names(chat("Mum" to 10L, title = "Family")))
    }

    @Test fun skipsGroupsAndSummaries() {
        assertEquals(0, parseNotification(Channel.WHATSAPP, chat("Mum" to 10L, group = true, title = "Family"), 99).size)
        assertEquals(0, parseNotification(Channel.WHATSAPP, chat("Mum" to 10L, "Bo" to 11L), 99).size)
        val summary = Notification.Builder(app, "c").setContentTitle("Mum").setCategory(Notification.CATEGORY_MESSAGE).setGroup("g").setGroupSummary(true).build()
        assertEquals(0, parseNotification(Channel.WHATSAPP, summary, 99).size)
    }

    @Test fun countsChatCallsOnlyOnceAnswered() {
        fun n(timer: Boolean) = Notification.Builder(app, "c").setContentTitle("Mum").setCategory(Notification.CATEGORY_CALL).setUsesChronometer(timer).build()
        assertEquals(0, parseNotification(Channel.WHATSAPP, n(false), 99).size)
        assertEquals(Kind.CALL, parseNotification(Channel.WHATSAPP, n(true), 99).single().kind)
    }

    @Test fun countsChatCallsOnlyIfStillGoingAfterTwentySeconds() = kotlinx.coroutines.test.runTest {
        val call = listOf(seen("Mum", now, Channel.WHATSAPP, Kind.CALL))
        assertTrue(lasted(call) { call })
        assertEquals(20_000L, testScheduler.currentTime)
        // Hung up, or by then a call with someone else.
        assertFalse(lasted(call) { emptyList() })
        assertFalse(lasted(call) { listOf(seen("Bo", now, Channel.WHATSAPP, Kind.CALL)) })
        // Messages do not wait.
        val before = testScheduler.currentTime
        assertTrue(lasted(listOf(seen("Mum", now, Channel.WHATSAPP, Kind.TEXT))) { emptyList() })
        assertEquals(before, testScheduler.currentTime)
    }

    // Reminders

    private val shown get() = shadowOf(app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).allNotifications

    private suspend fun dailyCheck() = assertEquals(ListenableWorker.Result.success(), TestListenableWorkerBuilder<DailyCheck>(app).build().doWork())

    @Test fun dailyCheckRemindsOnceAndClearsAfterContact() = runBlocking {
        calls = listOf(call("12345678", ago(20), 60, 2))
        val mum = add(1); add(2)
        dailyCheck()
        assertEquals("Say hello to Mum", shown.single().extras.getString(Notification.EXTRA_TITLE))
        assertEquals(repo.today().toEpochDay(), dao.person(mum)!!.lastNotified)
        calls = calls + call("12345678", now - 1000, 60, 1)
        dailyCheck()
        assertEquals(0, shown.size)
    }

    /** As if everything about reminders had happened a day earlier. */
    private suspend fun nextDay() {
        for (w in dao.people()) dao.edit(w.person.id) { copy(lastNotified = lastNotified?.minus(1), snoozeUntil = snoozeUntil?.minus(1)) }
        for (s in dao.settings("reminded.%")) dao.put(s.copy(value = s.value - 1))
        for (s in dao.settings("stage.%")) if (s.key in setOf("stage.day", "stage.since", "stage.seenOn") || "aside" in s.key) dao.put(s.copy(value = s.value - 1))
        app.getSystemService(NotificationManager::class.java).cancelAll()
    }

    @Test fun remindsOfOnePersonADay() = runBlocking {
        calls = listOf(call("12345678", ago(20), 60, 2), call("87654321", ago(30), 60, 2))
        val mum = add(1); val bo = add(2)
        suspend fun reminded(): List<String?> { dailyCheck(); dailyCheck(); return shown.map { it.extras.getString(Notification.EXTRA_TITLE) } }
        // The one on the home screen, and nobody else that day, however often it runs.
        assertEquals(listOf("Say hello to Mum"), reminded())
        assertEquals(mum, repo.stage(repo.states()).id)
        // Asked once and still invited to, for three days. Then the other has their turn.
        repo.shown(mum); repo.shown(mum)
        nextDay(); assertEquals(emptyList<String>(), reminded()); repo.shown(mum)
        nextDay(); assertEquals(emptyList<String>(), reminded()); repo.shown(mum)
        nextDay(); assertEquals(listOf("Say hello to Bo"), reminded())
        // The user asked for this one, today.
        nextDay(); dao.setSnooze(mum, repo.today().toEpochDay()); repo.notToday(bo)
        nextDay(); dao.setSnooze(mum, repo.today().toEpochDay())
        assertEquals(listOf("Say hello to Mum"), reminded())
        // After a hello nobody else moves up, and "Not today" is no for the reminder too.
        repo.log(mum, Kind.CALL, repo.today()); assertEquals(emptyList<String>(), reminded())
        repo.closed(mum)
        assertEquals(null, repo.stage(repo.states()).closing)
    }

    @Test fun whileCloserStaysClosedTheTurnPassesWithTheLastReminder() = runBlocking {
        calls = listOf(call("12345678", ago(20), 60, 2), call("87654321", ago(30), 60, 2))
        add(1); add(2)
        val titles = (0..8).map { if (it > 0) nextDay(); dailyCheck(); shown.singleOrNull()?.extras?.getString(Notification.EXTRA_TITLE)?.substringAfterLast(' ') }
        assertEquals(listOf("Mum", null, null, "Mum", "Bo", null, null, "Bo", null), titles)
    }

    @Test fun aNewGoalEndsThePauseAndAGroupTakesItOver() = runBlocking {
        calls = listOf(call("12345678", ago(100), 60, 2), call("87654321", ago(90), 60, 2))
        val mum = add(1); val bo = add(2); repo.sync()
        val day = repo.today().toEpochDay()
        for (id in listOf(mum, bo)) { dao.edit(id) { copy(goalDays = 30, reminders = 2, lastNotified = day - 40) }; dao.put(Setting("stage.aside.$id", day + 20)) }
        // Someone back after a pause is on the home screen, never in a reminder.
        dailyCheck(); assertEquals(null, repo.stage(repo.states()).id); assertEquals(0, shown.size)
        dao.edit(mum) { copy(name = "Mum") }; assertEquals(day + 20, dao.setting("stage.aside.$mum"))
        dao.deleteSetting("stage.aside.$bo"); dailyCheck()
        assertEquals(bo, repo.stage(repo.states()).id); assertEquals(0, shown.size)
        val both = repo.group(mum, bo)!!
        assertEquals(day + 20, dao.setting("stage.aside.$both"))
        dao.edit(both) { copy(goalDays = 45, reminders = 0) }
        assertNull(dao.setting("stage.aside.$both"))
        nextDay(); dailyCheck()
        assertEquals(1, shown.size)
    }

    /** What the check at nine does, at whatever hour the tests run. */
    private suspend fun morningCheck() { repo.sync(); Reminders(app).occasions(repo, app.clock.zone) }

    @Test fun remindsOfABirthdayOnTheDay() = runBlocking {
        fun on(days: Long, type: Int, label: String? = null) = Triple("1980" + repo.today().plusDays(days).toString().drop(4).replace("-02-29", "-02-28"), type, label)
        // Twice, as linked accounts do.
        contacts = listOf(FakeContact(1, "Mum", listOf("12345678"), dates = listOf(on(0, 3), on(0, 3), on(5, 0, "Moved in"), Triple(null, 1, null))), FakeContact(2, "Bo", dates = listOf(on(0, 3))))
        calls = listOf(call("12345678", ago(20), 60, 2))
        val mum = add(1); val bo = add(2)
        assertEquals(listOf("Birthday", "Moved in"), state(mum).occasions.map { it.label })
        dao.edit(bo) { copy(remindDates = false) }
        repo.setEveryday(mum, true)
        morningCheck()
        assertEquals("It's Mum's birthday", shown.single().extras.getString(Notification.EXTRA_TITLE))
        // Once is enough, also when the check runs again.
        app.getSystemService(NotificationManager::class.java).cancelAll()
        morningCheck(); dailyCheck()
        assertEquals(0, shown.size)
        // Instead of a goal reminder that day, and only for whoever it is wanted for.
        repo.setEveryday(mum, false); dao.edit(mum) { copy(seenUntil = null, created = 0) }; dao.deleteSetting("occasion.$mum.Birthday"); repo.sync()
        assertTrue(state(mum).status.isDue)
        // One from the day before makes way.
        dao.edit(mum) { copy(remindDates = false) }; dailyCheck()
        assertEquals("Say hello to Mum", shown.single().extras.getString(Notification.EXTRA_TITLE))
        dao.edit(mum) { copy(remindDates = true) }
        morningCheck(); dailyCheck()
        assertEquals("It's Mum's birthday", shown.single().extras.getString(Notification.EXTRA_TITLE))
        clearAnswered()
        assertEquals(1, shown.size)
        // Before contacts were read again, nothing is known, and it stays.
        repo.dates.value = emptyMap(); clearAnswered()
        assertEquals(1, shown.size)
        repo.sync(); dao.edit(mum) { copy(remindDates = false) }; clearAnswered()
        assertEquals(0, shown.size)
        // Taken off the contact card.
        contacts = contacts.map { it.copy(dates = emptyList()) }; repo.sync()
        assertEquals(0, state(mum).occasions.size)
    }

    @Test fun aPausedGroupSilencesItsBirthdays() = runBlocking {
        contacts = contacts.map { it.copy(dates = listOf(Triple("--" + repo.today().toString().drop(5), 3, null))) }
        val mum = add(1); val bo = add(2); val g = repo.group(mum, bo)!!
        assertEquals(listOf("Bo", "Mum"), state(g).occasions.map { it.person.name }.sorted())
        dao.setPaused(g, true); morningCheck()
        assertEquals(0, shown.size)
        dao.setPaused(g, false); morningCheck()
        assertEquals(2, shown.size)
    }

    /** The same data on Christmas Day, whatever day the tests run. */
    private fun onChristmas() = Repository(app, dao, AddressBook(app.contentResolver), emptyList(), PhoneCalendar(app.contentResolver),
        java.time.Clock.fixed(java.time.LocalDate.of(2026, 12, 25).atTime(10, 0).atZone(app.clock.zone).toInstant(), app.clock.zone))
    private val titles get() = shown.map { it.extras.getString(Notification.EXTRA_TITLE) to it.extras.getString(Notification.EXTRA_TEXT) }

    @Test fun invitesToGreetSomeoneOnAHoliday() = runBlocking {
        val mum = add(1); add(2)
        val then = onChristmas(); val reminders = Reminders(app)
        reminders.occasions(then, app.clock.zone)
        assertEquals(0, shown.size)
        dao.edit(mum) { greetOn(Holiday.CHRISTMAS, true) }
        reminders.occasions(then, app.clock.zone); reminders.clearAnswered(then, app.clock.zone)
        assertEquals("It's Christmas. Say hello to Mum", titles.single().first)
        assertEquals(listOf("Message", "Call"), shown.single().actions.map { it.title })
        then.log(mum, Kind.CALL, then.today())
        reminders.clearAnswered(then, app.clock.zone); reminders.occasions(then, app.clock.zone)
        assertEquals(0, shown.size)
    }

    @Test fun greetingWhereCloserDoesNotLookIsEnough() = runBlocking {
        val mum = add(1); val bo = add(2)
        for (id in listOf(mum, bo)) dao.edit(id) { greetOn(Holiday.CHRISTMAS, true) }
        repo.setEveryday(mum, true)
        val then = onChristmas()
        suspend fun left() = toGreet(then.states()).values.flatten().map { it.person.id }
        then.greeting(mum)
        assertEquals(listOf(bo), left())
        // Nothing is kept about the contact itself.
        assertEquals(0, events(mum).size)
        // Here it would be seen, so it waits for that.
        then.greeting(bo)
        assertEquals(listOf(bo), left())
        // One of a circle is enough for a holiday, though not for the goal.
        val g = repo.group(mum, bo)!!; dao.edit(g) { copy(oneForAll = false, everydaySince = null) }; dao.edit(mum) { copy(everydaySince = null) }
        dao.deleteSetting("${Repository.SKIPPED}$mum")
        then.log(bo, Kind.CALL, then.today())
        assertEquals(listOf(g), left())
        then.greeting(g)
        assertEquals(emptyList<Long>(), left())
    }

    @Test fun greetingSomeoneSeenEveryDayIsEnoughForTheDay() = runBlocking {
        val mum = add(1)
        val then = onChristmas(); val day = then.today().toEpochDay(); val reminders = Reminders(app)
        repo.setEveryday(mum, true); repo.setTogether(mum, 30)
        dao.edit(mum) { greetOn(Holiday.CHRISTMAS, true).copy(everydaySince = day - 40, lastNotified = day - 40) }
        then.greeting(mum)
        reminders.update(then, app.clock.zone)
        assertEquals(0, shown.size)
        // Without the greeting it was time.
        dao.edit(mum) { greetOn(Holiday.CHRISTMAS, false) }; dao.deleteSetting("${Repository.SKIPPED}$mum")
        reminders.update(then, app.clock.zone)
        assertEquals("Make time for Mum?", titles.single().first)
    }

    @Test fun greetingAGroupThroughSomeoneSeenEveryDayIsEnough() = runBlocking {
        contacts = listOf(FakeContact(1, "Mum", listOf("12345678")), FakeContact(2, "Bo", emptyList()))
        val mum = add(1); val bo = add(2)
        val g = repo.group(bo, mum)!!; repo.setEveryday(mum, true)
        dao.edit(g) { greetOn(Holiday.CHRISTMAS, true) }
        val then = onChristmas()
        // Also where the same day was chosen to say hello.
        then.helloOn(g, then.today())
        then.greeting(g)
        assertEquals(emptyMap<Holiday, Any>(), toGreet(then.states()))
        assertEquals(Card.Quiet, card(then.stage(then.states()), then.states()))
    }

    @Test fun callingFromAHolidayReminderIsItsOwnButton() = runBlocking {
        val mum = add(1)
        dao.edit(mum) { greetOn(Holiday.CHRISTMAS, true) }
        Reminders(app).occasions(onChristmas(), app.clock.zone)
        val (write, call) = shown.single().actions.map { shadowOf(it.actionIntent).savedIntent }
        for ((tap, opens) in listOf(write to Intent.ACTION_SENDTO, call to Intent.ACTION_DIAL)) {
            org.robolectric.Robolectric.buildActivity(MessageActivity::class.java, tap).create().get().let { assertTrue(it.isFinishing) }
            assertEquals(opens, shadowOf(app).nextStartedActivity.action)
        }
    }

    @Test fun greetingOneOfAGroupTwiceLeavesTheOther() = runBlocking {
        val mum = add(1); val bo = add(2)
        val g = repo.group(mum, bo)!!; repo.setEveryday(g, true)
        for (id in listOf(mum, bo)) dao.edit(id) { greetOn(Holiday.CHRISTMAS, true) }
        val then = onChristmas()
        val first = (card(Stage(), then.states()) as Card.Congratulate).occasion.person.id
        repeat(2) { then.greeting(first) }
        assertEquals(listOf(mum, bo) - first, toGreet(then.states()).values.flatten().map { it.person.id })
    }

    @Test fun notTodayStaysTheAnswerOnceTheHolidayIsTurnedOff() = runBlocking {
        val mum = add(1); val bo = add(2)
        val then = onChristmas(); val day = then.today().toEpochDay()
        for (id in listOf(mum, bo)) dao.edit(id) { copy(created = day - 100) }
        dao.edit(mum) { greetOn(Holiday.CHRISTMAS, true) }
        dao.setStage(Stage(day, bo, day))
        then.skipHoliday(then.states().first { it.person.id == mum }.near!!, mum)
        dao.edit(mum) { greetOn(Holiday.CHRISTMAS, false) }
        assertEquals(Card.Quiet, card(then.stage(then.states()), then.states()))
    }

    @Test fun severalToGreetAreOneReminder() = runBlocking {
        contacts = contacts + FakeContact(3, "Sofie", listOf("11112222"))
        val mum = add(1); val bo = add(2)
        val then = onChristmas(); val reminders = Reminders(app)
        dao.edit(mum) { greetOn(Holiday.CHRISTMAS, true) }
        reminders.occasions(then, app.clock.zone)
        // Chosen later that day: one reminder for them all takes its place.
        val sofie = add(3)
        for (id in listOf(bo, sofie)) dao.edit(id) { greetOn(Holiday.CHRISTMAS, true) }
        reminders.occasions(then, app.clock.zone)
        assertEquals("It's Christmas" to "Say hello to Bo, Mum & Sofie", titles.single())
        then.log(bo, Kind.CALL, then.today()); reminders.clearAnswered(then, app.clock.zone)
        assertEquals("Say hello to Mum & Sofie", titles.single().second)
        // Not today: the others are still asked about, and nobody is suggested instead.
        then.stage(then.states())
        val card = card(then.stage(then.states()), then.states()) as Card.Congratulate
        assertEquals(mum, card.state.person.id)
        then.skipHoliday(card.occasion, mum); reminders.clearAnswered(then, app.clock.zone)
        assertEquals("Say hello to Sofie", titles.single().second)
        then.skipHoliday(then.states().first { it.person.id == sofie }.near!!, sofie); reminders.clearAnswered(then, app.clock.zone)
        assertEquals(0, shown.size)
        assertEquals(Card.Quiet, card(then.stage(then.states()), then.states()))
    }

    @Test fun aReminderForSeveralMakesRoomForOneAboutWhoeverIsLeft() = runBlocking {
        contacts = contacts + FakeContact(3, "Sofie", listOf("11112222"))
        val mum = add(1); val bo = add(2); val sofie = add(3)
        val then = onChristmas(); val reminders = Reminders(app)
        for (id in listOf(mum, bo)) dao.edit(id) { greetOn(Holiday.CHRISTMAS, true) }
        reminders.occasions(then, app.clock.zone)
        dao.edit(sofie) { greetOn(Holiday.CHRISTMAS, true) }; reminders.clearAnswered(then, app.clock.zone)
        for (id in listOf(mum, bo)) then.log(id, Kind.CALL, then.today())
        reminders.clearAnswered(then, app.clock.zone); reminders.occasions(then, app.clock.zone)
        assertEquals("It's Christmas. Say hello to Sofie", titles.single().first)
    }

    @Test fun aCoupleThatIsOnePersonKeepsItsHolidays() = runBlocking {
        val mum = add(1); val bo = add(2)
        dao.edit(mum) { greetOn(Holiday.CHRISTMAS, true) }
        repo.group(mum, bo)!!
        dao.edit(bo) { copy(lookupKey = "k1", contactId = 1) }; repo.sync()
        assertEquals(setOf(Holiday.CHRISTMAS), dao.people().single().person.greetedOn)
    }

    @Test fun leavingOneOfTwoGroupsKeepsTheHolidays() = runBlocking {
        contacts = contacts + FakeContact(3, "Sofie", listOf("11112222"))
        val mum = add(1); val bo = add(2); val sofie = add(3)
        dao.edit(mum) { greetOn(Holiday.CHRISTMAS, true) }
        val g = repo.group(mum, bo)!!; repo.group(mum, sofie)
        repo.remove(g)
        assertEquals(setOf(Holiday.CHRISTMAS), dao.person(mum)!!.greetedOn)
    }

    @Test fun notTodayToAHolidayDoesNotTakeSomeoneElsesTurn() = runBlocking {
        val mum = add(1); val bo = add(2)
        val then = onChristmas(); val day = then.today().toEpochDay()
        for (id in listOf(mum, bo)) dao.edit(id) { copy(created = day - if (id == bo) 200 else 100) }
        dao.edit(mum) { greetOn(Holiday.CHRISTMAS, true) }
        // Bo has waited longest, and it is his turn after a hello yesterday.
        dao.setStage(Stage(day, bo, day, hard = true))
        then.skipHoliday(then.states().first { it.person.id == mum }.near!!, mum)
        assertEquals(Card.Quiet, card(then.stage(then.states()), then.states()))
        val tomorrow = then.states().map { it.copy(status = status(it.person, it.events, then.today().plusDays(1), it.zone)) }
        assertEquals(bo to true, chooseStage(Stage.of(dao.settings("${Stage.KEY}%")), tomorrow).let { it.id to it.hard })
    }

    @Test fun updatingFromBeforeHolidaysKeepsEveryone() = runBlocking {
        // The database as version 7 made it. Not under the name the app opens, as it may be doing so already.
        val made = org.json.JSONObject(java.io.File("schemas/app.closer.data.Db/7.json").readText()).getJSONObject("database")
        val file = app.getDatabasePath("version7.db").also { it.parentFile!!.mkdirs() }
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            fun org.json.JSONArray.objects() = (0 until length()).map(::getJSONObject)
            for (e in made.getJSONArray("entities").objects()) {
                fun run(sql: String) = db.execSQL(sql.replace("\${TABLE_NAME}", e.getString("tableName")))
                run(e.getString("createSql")); e.optJSONArray("indices")?.objects()?.forEach { run(it.getString("createSql")) }
            }
            made.getJSONArray("setupQueries").let { q -> for (i in 0 until q.length()) db.execSQL(q.getString(i)) }
            db.execSQL("INSERT INTO person (id, contactId, lookupKey, name, goalMode, goalDays, counts, countIncoming, created) VALUES (4, 1, 'k1', 'Mum', 'MAX', 21, 'ANY', 1, 20000)")
            db.version = 7
        }
        val db = androidx.room3.Room.databaseBuilder(app, Db::class.java, file.name).setDriver(androidx.sqlite.driver.AndroidSQLiteDriver()).build()
        val dao = db.dao()
        assertEquals(listOf(Triple(4L, "Mum", 21)), dao.people().map { it.person }.map { Triple(it.id, it.name, it.goalDays) })
        assertEquals("", dao.person(4)!!.holidays)
        db.close()
    }

    @Test fun holidaysGoWithTheGroupAndTheBackup() = runBlocking {
        val mum = add(1); val bo = add(2)
        dao.edit(mum) { greetOn(Holiday.CHRISTMAS, true).greetOn(Holiday.MOTHERS_DAY, true) }
        dao.edit(bo) { greetOn(Holiday.EASTER, true) }
        val g = repo.group(mum, bo)!!
        assertEquals(setOf(Holiday.CHRISTMAS, Holiday.EASTER), dao.person(g)!!.greetedOn)
        assertEquals(listOf(setOf(Holiday.MOTHERS_DAY), emptySet()), listOf(mum, bo).map { dao.person(it)!!.greetedOn })
        val text = repo.export(); repo.import(text)
        assertEquals(setOf(Holiday.CHRISTMAS, Holiday.EASTER), dao.person(g)!!.greetedOn)
        repo.remove(g)
        assertEquals(listOf(setOf(Holiday.CHRISTMAS, Holiday.EASTER, Holiday.MOTHERS_DAY), setOf(Holiday.CHRISTMAS, Holiday.EASTER)), listOf(mum, bo).map { dao.person(it)!!.greetedOn })
        // Two contacts linked on the phone.
        dao.edit(bo) { copy(lookupKey = "k1", contactId = 1, holidays = "NEW_YEAR") }; repo.sync()
        assertTrue(Holiday.NEW_YEAR in dao.people().single().person.greetedOn && Holiday.MOTHERS_DAY in dao.people().single().person.greetedOn)
    }

    @Test fun doneAndSnoozeButtons() = runBlocking {
        calls = listOf(call("12345678", ago(20), 60, 2))
        val mum = add(1)
        // Writing would not count, so there is room to be asked later.
        dao.edit(mum) { copy(counts = Counts.CALLS) }
        dailyCheck()
        assertEquals(listOf("Call", "Been in touch", "In 3 days"), shown.single().actions.map { it.title })
        fun press(label: String) {
            shadowOf(shown.single().actions.first { it.title == label }.actionIntent).savedIntent
                .let { ReminderActions().onReceive(app, Intent(it)) }
        }
        press("In 3 days")
        eventually { dao.person(mum)!!.snoozeUntil == repo.today().toEpochDay() + 3 && shown.isEmpty() }
        dao.setSnooze(mum, null); dao.setNotified(mum, 0, 0)
        dailyCheck()
        press("Been in touch")
        eventually { events(mum).first().source == Event.MANUAL && shown.isEmpty() }
    }

    @Test fun messageOpensTheChatItself() = runBlocking {
        val type = "vnd.android.cursor.item/vnd.com.whatsapp.profile"
        contacts = listOf(FakeContact(1, "Mum", listOf("+45 12 34 56 78"), chats = mapOf(type to 77)))
        val mum = add(1)
        fun ways() = runBlocking { state(mum).chat.ways(app) }
        assertEquals(listOf("smsto:+45 12 34 56 78"), ways().map { it.data!!.schemeSpecificPart.let { s -> "smsto:$s" } })
        repo.record(listOf(seen("Mum", ago(20), Channel.WHATSAPP)))
        // Not installed (any more), so back to a text message.
        assertEquals(1, ways().size)
        val main = android.content.ComponentName("com.whatsapp", "Main")
        shadowOf(app.packageManager).run { addActivityIfNotPresent(main)
            addIntentFilterForActivity(main, android.content.IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }) }
        assertEquals(listOf("content://com.android.contacts/data/77", "https://wa.me/4512345678", null), ways().take(3).map { it.dataString })
        assertEquals(type, ways().first().type)
        assertEquals(setOf("com.whatsapp"), ways().take(3).map { it.`package` ?: it.component?.packageName }.toSet())
        // Without a country the link would go to someone else.
        contacts = listOf(FakeContact(1, "Mum", listOf("12345678"))); repo.sync()
        dao.people().single().identities.filter { it.value.startsWith("+") }.let { assertEquals(0, it.size) }
        assertFalse(ways().any { it.dataString.orEmpty().startsWith("https") || it.type != null })
    }

    @Test fun asksOnceWhetherYouSaidHello() = runBlocking {
        val mum = add(1); val bo = add(2)
        assertNull(repo.takeHello())
        repo.messaging(mum)
        assertEquals(mum, repo.takeHello()!!.id)
        assertNull(repo.takeHello())
        // Seen after all, too long ago, or nobody's business.
        repo.messaging(mum); repo.log(mum, Kind.TEXT, repo.today()); assertNull(repo.takeHello())
        dao.put(Setting("hello.$mum", ago(3))); assertNull(repo.takeHello())
        repo.setEveryday(bo, true); repo.messaging(bo); assertFalse(repo.wentToWrite())
        // One after the other, the newest first, and someone since heard from is no reason to forget the other.
        repo.setEveryday(bo, false); dao.put(Setting("hello.$mum", ago(1))); dao.put(Setting("hello.$bo", app.clock.millis())); repo.log(bo, Kind.TEXT, repo.today())
        dao.deleteEventsBefore(Long.MAX_VALUE); assertEquals(bo, repo.takeHello()!!.id); assertEquals(mum, repo.takeHello()!!.id); assertNull(repo.takeHello())
        // After it, everything goes on as before.
        repo.setEveryday(bo, false); dao.put(Setting("hello.$bo", ago(1))); assertEquals(bo, repo.takeHello()!!.id)
    }

    @Test fun messageOnAReminderIsRememberedAndTakesItDown() = runBlocking {
        calls = listOf(call("12345678", ago(20), 60, 2))
        val mum = add(1)
        dailyCheck()
        val tap = shadowOf(shown.single().actions.first().actionIntent).savedIntent
        org.robolectric.Robolectric.buildActivity(MessageActivity::class.java, tap).create().get().let { assertTrue(it.isFinishing) }
        assertEquals(Intent.ACTION_SENDTO, shadowOf(app).nextStartedActivity.action)
        eventually { repo.wentToWrite() && shown.isEmpty() }
        assertEquals(mum, repo.takeHello()!!.id)
    }

    @Test fun lastReminderOffersLessOften() = runBlocking {
        calls = listOf(call("12345678", ago(20), 60, 2))
        val mum = add(1)
        dailyCheck()
        assertEquals(listOf("Message", "Call", "Been in touch"), shown.single().actions.map { it.title })
        dao.setNotified(mum, repo.today().toEpochDay() - 3, 1)
        dailyCheck()
        assertEquals(2, dao.person(mum)!!.reminders)
        assertEquals("Last reminder for now.", shown.single().extras.getString(Notification.EXTRA_TEXT))
        val less = shown.single().actions.last()
        assertEquals("Less often", less.title)
        ReminderActions().onReceive(app, Intent(shadowOf(less.actionIntent).savedIntent))
        eventually { dao.person(mum)!!.goalDays == 30 && shown.isEmpty() }
    }

    @Test fun pausingSilencesAndSurvivesSync() = runBlocking {
        calls = listOf(call("12345678", ago(20), 60, 2))
        val mum = add(1)
        dao.setPaused(mum, true)
        dailyCheck()
        assertEquals(0, shown.size)
        assertEquals(1, events(mum).size)
        assertTrue(dao.person(mum)!!.paused)
        dao.setPaused(mum, false)
        dailyCheck()
        assertEquals(1, shown.size)
    }

    @Test fun nothingIsStoredAboutEverydayPeople() = runBlocking {
        calls = listOf(call("12345678", ago(20), 60, 2))
        val mum = add(1); repo.sync()
        repo.setEveryday(mum, true)
        calls = calls + call("12345678", ago(0), 60, 1)
        repo.sync()
        repo.record(listOf(seen("Mum", now)))
        assertEquals(1, events(mum).size)
        assertEquals(0, dao.senders().size)
        repo.setTogether(mum, 30)
        assertEquals(repo.today().toEpochDay(), dao.person(mum)!!.lastNotified)
        dao.edit(mum) { copy(everydaySince = everydaySince!! - 40, lastNotified = everydaySince!! - 30) }
        dailyCheck()
        assertEquals("Make time for Mum?", shown.single().extras.getString(Notification.EXTRA_TITLE))
        assertEquals("", shown.single().extras.getString(Notification.EXTRA_TEXT).orEmpty())
        clearAnswered()
        assertEquals(1, shown.size)
        repo.log(mum, Kind.MEET, repo.today())
        clearAnswered()
        assertEquals(0, shown.size)
        dao.edit(mum) { copy(everydaySince = everydaySince!! + 40) }
        repo.deleteHistory(mum)
        assertEquals(listOf(Kind.MEET), events(mum).map { it.kind })
        repo.setEveryday(mum, false)
        repo.sync()
        assertEquals(3, events(mum).size)
    }

    @Test fun whatWasDoneForSomeoneSeenEveryDayIsKept() = runBlocking {
        val mum = add(1)
        repo.setEveryday(mum, true)
        for (kind in Kind.entries) repo.log(mum, kind, repo.today())
        repo.deleteHistory(mum)
        assertEquals(setOf(Kind.MEET, Kind.DO), events(mum).map { it.kind }.toSet())
    }

    @Test fun wordsAreForWhatWasDoneOnly() = runBlocking {
        val mum = add(1); val bo = add(2)
        val did = repo.log(listOf(mum, bo), Kind.DO, repo.today()); val talked = repo.log(mum, Kind.CALL, repo.today())
        repo.note(did, " Helped with the move "); repo.note(talked, "secret")
        assertEquals(setOf(Kind.DO to "Helped with the move", Kind.CALL to null), events(mum).map { it.kind to it.note }.toSet())
        assertEquals("Helped with the move", events(bo).single().note)
        val text = repo.export(); repo.note(did, "  "); assertNull(events(bo).single().note)
        repo.import(text); assertEquals("Helped with the move", events(bo).single().note)
    }

    @Test fun updatingLeavesWhatWasDoneWithoutWords() = runBlocking {
        val old = old(11, "INSERT INTO person (id, contactId, lookupKey, name, goalMode, goalDays, counts, countIncoming, created) VALUES (7, 1, 'k1', 'Mum', 'MAX', 21, 'ANY', 1, 0)",
            "INSERT INTO event VALUES (1, 7, 'DO', 'ANY', 'UNKNOWN', 5, 'manual', 'x', NULL)")
        assertEquals(Kind.DO to null, old.dao().events(7).single().let { it.kind to it.note })
        old.dao().setNote("x", "Soup"); assertEquals("Soup", old.dao().events(7).single().note)
        old.close()
    }

    // Calendar

    private var instances = listOf<Map<String, Any?>>()
    private var guests = listOf<Map<String, Any?>>()
    /** Whole days run from midnight to midnight in UTC, as the phone gives them. */
    private fun begins(days: Int, allDay: Int) = ago(-days).let { if (allDay == 1) it - it % 86_400_000 else it }
    private fun instance(id: Long, title: String?, days: Int, allDay: Int = 0, status: Int? = 1, mine: Int = 0, calendar: Long = 1, series: Long? = null) = mapOf("event_id" to id, "begin" to begins(days, allDay),
        "end" to begins(days, allDay) + if (allDay == 1) 86_400_000 else 3_600_000, "title" to title, "allDay" to allDay, "eventStatus" to status, "selfAttendeeStatus" to mine, "calendar_id" to calendar, "original_id" to series)
    private var calendars = listOf(fakeCalendar())
    private fun calendar() {
        shadowOf(app).grantPermissions(READ_CALENDAR)
        fake("com.android.calendar") { uri, _, _ -> when (uri.pathSegments[0]) {
            "attendees" -> guests
            "calendars" -> calendars
            "events" -> instances.sortedByDescending { it["event_id"] as Long }.map { mapOf("_id" to it["event_id"]) }
            else -> instances
        } }
    }

    @Test fun readsOnlyEntriesThatCouldBeTimeTogether() = runBlocking {
        contacts = listOf(FakeContact(1, "Mum", emails = listOf("mum@example.com")))
        instances = listOf(instance(1, "Mum all day", 1, allDay = 1), instance(2, "Mum called off", 1, status = 2), instance(3, "Mum declined", 1, mine = 2),
            instance(4, "Mum hidden", 1, calendar = 2), instance(5, "Mum, a colleague's", 1, calendar = 3), instance(6, null, 2), instance(7, "Mum", 3, status = null), instance(8, "Party", 1))
        guests = listOf(mapOf("event_id" to 6L, "attendeeEmail" to "Mum@example.com", "attendeeStatus" to 1)) + (1..11).map { mapOf("event_id" to 8L, "attendeeEmail" to "mum@example.com", "attendeeStatus" to 1) }
        calendars = listOf(fakeCalendar(), fakeCalendar(2, visible = 0), fakeCalendar(3, access = 200))
        val mum = add(1)
        repo.sync()
        assertEquals(0, repo.agenda.value.entries.size)
        calendar()
        repo.sync()
        assertEquals(listOf(1L, 6L, 7L, 8L), repo.agenda.value.entries.map { it.id })
        assertEquals(6L, state(mum).plans.first().entry.id)
        assertEquals(0, dao.allEvents().size)
        repo.setAbout(state(mum).plans.first().entry, mum, false); repo.sync()
        assertEquals(7L, state(mum).plans.first().entry.id)
    }

    @Test fun readsASharedCalendarOnceChosen() = runBlocking {
        contacts = listOf(FakeContact(1, "Mum"), FakeContact(2, "Sofie", emails = listOf("sofie@example.com")))
        calendars = listOf(fakeCalendar(2, "Family", access = 200, owner = "Sofie@example.com"), fakeCalendar(3, "Holidays", access = 200), fakeCalendar())
        instances = listOf(instance(1, "Dentist", 1), instance(2, "Mum visits", 2, calendar = 2), instance(3, "Dentist", 1, calendar = 2), instance(4, "Christmas", 3, calendar = 3))
        guests = listOf(2L, 3L).map { mapOf("event_id" to it, "attendeeEmail" to "sofie@example.com", "attendeeStatus" to 1) }
        val mum = add(1); val sofie = add(2)
        calendar(); repo.sync()
        assertEquals(listOf("Mine" to true, "Family" to false, "Holidays" to false), repo.agenda.value.calendars.map { it.name to it.on })
        assertEquals(listOf(1L), repo.agenda.value.entries.map { it.id })

        repo.useCalendar(2, true)
        // What is on both shows once, and whoever shares it is not taken to be a guest.
        assertEquals(listOf(1L, 2L), repo.agenda.value.entries.map { it.id })
        assertEquals(2L, state(mum).plans.single().entry.id)
        assertEquals(0, state(sofie).plans.size)

        // The choice outlives a sync, a restored backup, and turning the calendar off and on.
        repo.import(repo.export()); repo.use(Access.CALENDAR, false, delete = true); repo.use(Access.CALENDAR, true); repo.sync()
        assertEquals(listOf(1L, 2L), repo.agenda.value.entries.map { it.id })
        repo.useCalendar(2, false); repo.useCalendar(1, false)
        assertEquals(0, repo.agenda.value.entries.size)
    }

    @Test fun aCalendarSharedForEditingIsStillTheirs() = runBlocking {
        contacts = listOf(FakeContact(1, "Bo"), FakeContact(2, "Sofie", emails = listOf("sofie@example.com")))
        calendars = listOf(fakeCalendar(2, "Sofie", access = 600, owner = "sofie@example.com"), fakeCalendar())
        // Her own lunch; a dinner on both; and one with Bo that you said no to.
        instances = listOf(instance(1, "Team lunch", 1, calendar = 2), instance(2, "Dinner", 2, calendar = 2), instance(3, "Dinner", 2),
            instance(4, "Drinks with Bo", 3, calendar = 2), instance(5, "Drinks with Bo", 3, mine = 2))
        guests = listOf(1L, 2L, 3L).map { mapOf("event_id" to it, "attendeeEmail" to "sofie@example.com", "attendeeStatus" to 1) }
        val bo = add(1); val sofie = add(2)
        calendar(); repo.sync()
        assertEquals(listOf(1L, 3L), repo.agenda.value.entries.map { it.id }.sorted())
        assertEquals(listOf(3L), state(sofie).plans.map { it.entry.id })
        assertEquals(0, state(bo).plans.size)
    }

    @Test fun whatSomeoneElseAddsIsNotTheNewEvent() = runBlocking {
        calendars = listOf(fakeCalendar(), fakeCalendar(2, access = 200))
        instances = listOf(instance(1, "Old", 1))
        val mum = add(1)
        calendar(); repo.sync(); repo.useCalendar(2, true)
        repo.creatingFor(mum)
        instances = instances + instance(2, "Theirs", 2, calendar = 2); repo.sync()
        assertEquals(0, state(mum).plans.size)
        instances = instances + instance(3, "Coffee", 3); repo.sync()
        assertEquals(3L, state(mum).plans.single().entry.id)
    }

    @Test fun aPlanQuietsTheReminderAndIsAskedAboutAfterwards() = runBlocking {
        calls = listOf(call("12345678", ago(20), 60, 2))
        val mum = add(1); val bo = add(2)
        dao.edit(bo) { copy(goalMode = GoalMode.NONE) }
        dailyCheck()
        assertEquals(1, shown.size)
        instances = listOf(instance(1, "Dinner Mum and Bo", 2))
        calendar(); repo.sync(); Reminders(app).clearAnswered(repo, app.clock.zone)
        assertEquals(0, shown.size)

        // Reminders had run out before the plan; the question is new all the same.
        dao.edit(mum) { copy(lastNotified = repo.today().toEpochDay() - 5, reminders = 2) }
        repo.log(mum, Kind.MEET, repo.today().minusDays(100))
        instances = listOf(instance(1, "Dinner Mum and Bo", -2))
        dailyCheck()
        shown.single().let {
            assertEquals("Did you meet Mum?", it.extras.getString(Notification.EXTRA_TITLE))
            assertFalse("Dinner" in it.extras.toString())
            // Bo seems to have been there too, so the page asks who was.
            assertFalse(it.actions.any { a -> a.title == "We met" })
        }
        // But no new round of reminders: nobody was in touch yet.
        assertEquals(2, dao.person(mum)!!.reminders)
        repo.setAbout(state(mum).toConfirm!!.entry, bo, false)
        dao.edit(mum) { copy(lastNotified = null, reminders = 0) }
        dailyCheck()
        ReminderActions().onReceive(app, Intent(shadowOf(shown.single().actions.first { it.title == "We met" }.actionIntent).savedIntent))
        eventually { events(mum).size == 3 && shown.isEmpty() }
        assertEquals(0, events(bo).size)
        assertEquals(2, state(mum).status.daysSince)
        assertNull(state(mum).toConfirm); assertNull(state(bo).toConfirm)
    }

    @Test fun aRepeatingPlanStillAsksAboutTheLastTime() = runBlocking {
        val mum = add(1)
        dao.edit(mum) { copy(created = 0) }
        instances = listOf(instance(1, "Mum", -2), instance(1, "Mum", 5))
        calendar(); dailyCheck()
        assertEquals("Did you meet Mum?", shown.single().extras.getString(Notification.EXTRA_TITLE))
        // Moved on its own, a date has its own id but the same answers.
        instances = listOf(instance(7, "Mum", 5, series = 1))
        repo.sync(); repo.setAbout(state(mum).plans.single().entry, mum, false)
        instances = listOf(instance(1, "Mum", 6))
        repo.sync()
        assertEquals(0, state(mum).plans.size)
    }

    @Test fun anEntryMadeForSomeoneIsTheirsWhateverItIsCalled() = runBlocking {
        val mum = add(1)
        instances = listOf(instance(1, "Dentist", 1))
        calendar(); repo.sync()
        repo.creatingFor(mum)
        instances = instances + instance(2, "Dinner", 4)
        repo.sync()
        assertEquals("Dinner", state(mum).plans.first().entry.title)
        // Read once before it was saved, for instance by the daily check.
        repo.creatingFor(mum); repo.sync()
        instances = instances + instance(3, "Lunch", 2)
        repo.sync()
        assertEquals(listOf("Lunch", "Dinner"), state(mum).plans.map { it.entry.title })
        // Backed out without making one, then something else turns up later.
        repo.creatingFor(mum); dao.put(Setting("creating.at", now - 3_600_000)); repo.sync()
        instances = instances + instance(4, "Meeting", 1)
        repo.sync()
        assertEquals(2, state(mum).plans.size)
    }

    @Test fun aPastEntryBecomesAMeetingOnce() = runBlocking {
        val mum = add(1)
        instances = listOf(instance(1, "Weekend away", -200, allDay = 1))
        calendar(); repo.sync()
        val e = repo.agenda.value.entries.single()
        repo.met(e, listOf(mum)); repo.met(e, listOf(mum))
        assertEquals(e.date(app.clock.zone), events(mum).single().date(app.clock.zone))
        assertFalse("Weekend" in repo.export())
    }

    @Test fun sayingNoIsRemembered() = runBlocking {
        val mum = add(1)
        instances = listOf(instance(1, "Mum", -9), instance(2, "Mum", -5), instance(1, "Mum", -2))
        calendar(); repo.sync()
        repo.notMet(state(mum).toConfirm!!.entry, mum); repo.sync()
        assertEquals(2L, state(mum).toConfirm!!.entry.id)
    }

    @Test fun leavingEverydayStartsFromToday() = runBlocking {
        val mum = add(1)
        dao.edit(mum) { copy(everydaySince = everydaySince ?: (repo.today().toEpochDay() - 700), created = 0) }
        repo.setEveryday(mum, false)
        assertEquals(0 to 14, repo.states().single().status.let { it.daysSince to it.daysUntilDue })
    }

    @Test fun aNamesakeIsNotCredited() = runBlocking {
        val mum = add(1)
        repo.record(listOf(seen("Mum", now).copy(uri = "tel:55555555")))
        assertEquals(0, events(mum).size)
        assertEquals(0, dao.senders().size)
    }

    @Test fun groupsFormGrowAndDissolve() = runBlocking {
        contacts = contacts + FakeContact(3, "Emil", listOf("11112222"))
        calls = listOf(call("87654321", ago(20), 60, 2))
        val mum = add(1); val bo = add(2); val emil = add(3)
        dao.edit(mum) { copy(goalDays = 7) }
        repo.sync()
        val g = repo.group(mum, bo)!!
        assertEquals(g, repo.group(bo, mum))
        suspend fun g() = repo.states().firstOrNull { it.person.id == g }
        assertEquals(listOf("Bo & Mum", 7, true), g()!!.person.let { listOf(it.name, it.goalDays, it.oneForAll) })
        // One reminder for both, and "Been in touch" goes to the one last spoken to.
        dailyCheck()
        assertEquals(setOf("Say hello to Bo & Mum"), shown.map { it.extras.getString(Notification.EXTRA_TITLE) }.toSet())
        assertEquals("Call Bo", shown.single().actions[1].title)
        ReminderActions().onReceive(app, Intent(shadowOf(shown.single().actions[2].actionIntent).savedIntent))
        eventually { events(bo).size == 2 && shown.isEmpty() }
        assertEquals(0, events(mum).size)

        repo.addMember(g, emil)
        assertEquals(false to Counts.ANY, g()!!.person.let { it.oneForAll to it.counts })
        assertNull(g()!!.status.daysSince)
        repo.log(listOf(mum, emil), Kind.MEET, repo.today())
        assertEquals(0, g()!!.status.daysSince)
        dao.deleteFor(g()!!.events.single().sourceKey, g()!!.own)
        repo.log(listOf(mum), Kind.CALL, repo.today())
        assertNull(g()!!.status.daysSince)
        repo.log(listOf(mum, emil), Kind.CALL, repo.today())
        assertEquals(0, g()!!.status.daysSince)
        dao.deleteFor(g()!!.events.single().sourceKey, g()!!.own)
        assertEquals(0, events(emil).size)

        val text = repo.export()
        repo.leave(g, emil); repo.leave(g, bo)
        assertNull(g())
        assertEquals(3, repo.states().count { it.listed })
        repo.import(text)
        assertEquals(3, g()!!.members.size)
        repo.remove(g)
        assertEquals(setOf(mum, bo, emil), dao.people().map { it.person.id }.toSet())
    }

    private suspend fun state(id: Long) = repo.states().first { it.person.id == id }

    @Test fun everydayMovesToTheGroupAndBack() = runBlocking {
        val day = repo.today().toEpochDay()
        val mum = add(1); val bo = add(2)
        dao.edit(mum) { copy(everydaySince = day - 300, paused = true) }
        val g = repo.group(mum, bo)!!
        assertEquals(day, dao.person(g)!!.everydaySince)
        assertTrue(dao.person(g)!!.paused); assertFalse(dao.person(mum)!!.paused)
        repo.setEveryday(g, false)
        assertEquals(0, dao.unrecorded().size)
        // Mum was seen every day; Bo only just joined.
        assertEquals(listOf(0, null), listOf(mum, bo).map { state(it).status.daysSince })
    }

    @Test fun fineAsItIsHoldsTogetherAndApart() = runBlocking {
        val mum = add(1); val bo = add(2)
        dao.edit(bo) { copy(climb = false) }
        val g = repo.group(mum, bo)!!
        assertFalse(dao.person(g)!!.climb)
        assertTrue(dao.person(mum)!!.climb)
        repo.remove(g)
        assertFalse(dao.person(mum)!!.climb)
        dao.edit(mum) { copy(climb = true) }
        dao.edit(bo) { copy(lookupKey = "k1", contactId = 1) }; repo.sync()
        assertFalse(dao.people().single().person.climb)
    }

    @Test fun aGroupIsFromAfarOnceSomeoneInItIs() = runBlocking {
        val mum = add(1); val bo = add(2)
        dao.edit(mum) { copy(counts = Counts.VISITS) }
        dao.edit(bo) { copy(afar = true) }
        val g = repo.group(mum, bo)!!
        assertEquals(true to Counts.ANY, dao.person(g)!!.let { it.afar to it.counting })
        // Apart again, Mum is as near as before.
        repo.remove(g)
        assertEquals(listOf(false, true), listOf(mum, bo).map { dao.person(it)!!.afar })
        assertEquals(Counts.VISITS, dao.person(mum)!!.counting)
        // Said of the group alone, it was about both.
        dao.edit(bo) { copy(afar = false) }
        val h = repo.group(mum, bo)!!
        assertFalse(dao.person(h)!!.afar)
        dao.edit(h) { copy(afar = true) }
        repo.remove(h)
        assertEquals(listOf(true, true), listOf(mum, bo).map { dao.person(it)!!.afar })
        dao.edit(mum) { copy(afar = false) }
        dao.edit(bo) { copy(lookupKey = "k1", contactId = 1) }; repo.sync()
        assertTrue(dao.people().single().person.afar)
    }

    @Test fun whoeverJoinsFromAfarBringsItToTheGroup() = runBlocking {
        val mum = add(1); val bo = add(2)
        val far = dao.insert(Person(name = "Eva", afar = true, created = 0))
        val g = repo.group(mum, bo)!!
        repo.addMember(g, far)
        assertTrue(dao.person(g)!!.afar)
        assertFalse(dao.person(mum)!!.afar)
    }

    @Test fun whoeverLeavesTakesTheDistanceAlong() = runBlocking {
        for (leaves in listOf(true, false)) {
            val near = List(2) { dao.insert(Person(name = "N$it", created = 0)) }
            val far = dao.insert(Person(name = "Eva", afar = true, created = 0))
            val g = repo.group(near[0], near[1])!!
            repo.addMember(g, far)
            if (leaves) repo.leave(g, far) else repo.remove(far)
            assertFalse(dao.person(g)!!.afar)
            repo.leave(g, near[0])
            assertEquals(listOf(false, false), near.map { dao.person(it)!!.afar })
        }
    }

    @Test fun nobodyInAGroupFromAfarIsToBeMet() = runBlocking {
        val mum = add(1); val bo = add(2)
        dao.edit(mum) { copy(counts = Counts.VISITS) }
        val g = repo.group(mum, bo)!!
        assertEquals(Counts.VISITS, state(mum).person.counting)
        dao.edit(g) { copy(afar = true) }
        assertEquals(true to Counts.ANY, state(mum).person.let { it.apart to it.counting })
        // With a goal of their own it is their own switch that says so.
        dao.edit(mum) { copy(solo = true) }
        assertEquals(false to Counts.VISITS, state(mum).person.let { it.apart to it.counting })
        assertFalse(dao.person(mum)!!.afar)
    }

    @Test fun anotherGoalFromAfarStartsAfresh() = runBlocking {
        val mum = add(1); val bo = add(2)
        for (id in listOf(mum, bo)) dao.edit(id) { copy(counts = if (id == mum) Counts.VISITS else Counts.ANY, reminders = 2, snoozeUntil = 5) }
        for (id in listOf(mum, bo)) dao.edit(id) { copy(afar = true) }
        assertEquals(0 to null, dao.person(mum)!!.let { it.reminders to it.snoozeUntil })
        // Nothing changed about this one.
        assertEquals(2 to 5L, dao.person(bo)!!.let { it.reminders to it.snoozeUntil })
    }

    @Test fun aCallLongAgoLeavesTheLastAnswerAlone() = runBlocking {
        val mum = add(1)
        dao.edit(mum) { copy(created = 0, afar = true) }
        instances = listOf(instance(1, "Mum", -16), instance(1, "Mum", -2))
        calendar(); repo.sync()
        val asked = state(mum).toConfirm!!.entry
        repo.notMet(asked, mum)
        assertNull(state(mum).toConfirm)
        repo.met(repo.agenda.value.entries.minBy { it.begin }, listOf(mum), Kind.CALL)
        assertEquals(Kind.CALL, events(mum).single().kind)
        assertNull(state(mum).toConfirm)
    }

    @Test fun fromAfarTheReminderAsksIfYouTalked() = runBlocking {
        val mum = add(1)
        dao.edit(mum) { copy(created = 0, afar = true, counts = Counts.VISITS) }
        instances = listOf(instance(1, "Mum", -2))
        calendar(); dailyCheck()
        shown.single().let {
            assertEquals("Were you in touch with Mum?", it.extras.getString(Notification.EXTRA_TITLE))
            assertEquals(listOf("We talked", "We met"), it.actions.map { a -> a.title }.take(2))
        }
        ReminderActions().onReceive(app, Intent(shadowOf(shown.single().actions.first { it.title == "We talked" }.actionIntent).savedIntent))
        eventually { events(mum).size == 1 && shown.isEmpty() }
        assertEquals(Kind.CALL, events(mum).single().kind)
        eventually { state(mum).toConfirm == null }
        // Nobody met, which holds without the switch as well.
        dao.edit(mum) { copy(afar = false) }
        eventually { state(mum).toConfirm == null }
    }

    @Test fun removingOneOfAnEverydayPairKeepsTheOtherInTouch() = runBlocking {
        val day = repo.today().toEpochDay()
        val mum = add(1); val bo = add(2)
        val g = repo.group(mum, bo)!!
        dao.edit(g) { copy(everydaySince = day - 300, goalDays = 90) }
        dao.memberships().forEach { dao.deleteMembership(it.groupId, it.personId); dao.insert(it.copy(joined = day - 300)) }
        repo.remove(bo)
        assertEquals(Triple(0, 90, true), state(mum).let { Triple(it.status.daysSince, it.person.goalDays, it.listed) })
    }

    @Test fun aThirdByMistakeLeavesTheCoupleAsItWas() = runBlocking {
        contacts = contacts + FakeContact(3, "Emil", listOf("11112222"))
        val mum = add(1); val bo = add(2); val emil = add(3)
        val g = repo.group(mum, bo)!!
        repo.addMember(g, emil); repo.leave(g, emil)
        assertEquals(true to Counts.ANY, dao.person(g)!!.let { it.oneForAll to it.counts })
    }

    @Test fun mergingKeepsAnOwnGoalVisible() = runBlocking {
        contacts = contacts + FakeContact(3, "Emil", listOf("11112222"))
        val mum = add(1); val bo = add(2); val emil = add(3)
        dao.edit(mum) { copy(goalDays = 7) }
        repo.group(bo, emil)
        dao.update(dao.person(bo)!!.copy(lookupKey = "k1", contactId = 1))
        dao.put(Setting(Agenda.aboutKey(5, bo), 1))
        repo.sync()
        assertTrue(state(mum).listed)
        assertEquals(7, state(mum).person.goalDays)
        assertEquals(1, state(mum).groups.size)
        assertEquals(1L, dao.setting(Agenda.aboutKey(5, mum)))
    }

    @Test fun nothingIsStoredAboutAnEverydayGroup() = runBlocking {
        val mum = add(1); val bo = add(2)
        val g = repo.group(mum, bo)!!
        repo.setEveryday(g, true)
        calls = listOf(call("12345678", ago(0), 60, 1))
        repo.sync(); repo.record(listOf(seen("Bo", now)))
        assertEquals(0, dao.allEvents().size)
        repo.remove(g); repo.sync()
        assertEquals(1, events(mum).size)
    }

    @Test fun contactIsForgottenAfterAYear() = runBlocking {
        val mum = add(1); val bo = add(2)
        dao.edit(mum) { copy(goalDays = 30) }
        repo.log(mum, Kind.MEET, repo.today().minusDays(400)); repo.log(bo, Kind.CALL, repo.today().minusDays(400)); repo.log(bo, Kind.MEET, repo.today().minusDays(3))
        calls = listOf(call("12345678", ago(500), 60, 2))
        repo.sync()
        assertEquals(0, events(mum).size)
        // Still overdue, not starting afresh.
        state(mum).status.let { assertNull(it.daysSince); assertTrue(it.isDue) }
        // And due since the same day, so reminders that ran out do not start over.
        assertEquals(repo.today().minusDays(400 - 30), state(mum).status.due)
        assertEquals(1, events(bo).size)
        assertEquals(repo.today().toEpochDay(), dao.person(bo)!!.created)
    }

    /** A database as an earlier version left it on the phone, opened by this one. */
    private fun old(version: Int, vararg rows: String): Db {
        val file = app.getDatabasePath("old$version.db").apply { parentFile!!.mkdirs() }
        val schema = org.json.JSONObject(java.io.File("schemas/app.closer.data.Db/$version.json").readText()).getJSONObject("database")
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val tables = schema.getJSONArray("entities")
            for (i in 0 until tables.length()) {
                val t = tables.getJSONObject(i)
                fun run(o: org.json.JSONObject) = db.execSQL(o.getString("createSql").replace("\${TABLE_NAME}", t.getString("tableName")))
                run(t)
                t.optJSONArray("indices")?.let { for (n in 0 until it.length()) run(it.getJSONObject(n)) }
            }
            schema.getJSONArray("setupQueries").let { for (i in 0 until it.length()) db.execSQL(it.getString(i)) }
            rows.forEach(db::execSQL)
            db.version = version
        }
        return androidx.room3.Room.databaseBuilder(app, Db::class.java, file.name).setDriver(androidx.sqlite.driver.AndroidSQLiteDriver()).build()
    }

    @Test fun updatingKeepsPeopleAndHistory() = runBlocking {
        val old = old(1, "INSERT INTO person VALUES (7, 1, 'k1', 'Mum', NULL, 'MAX', 21, 'ANY', 1, NULL, 20000, 19000)",
            "INSERT INTO event VALUES (1, 7, 'MEET', 'ANY', 'UNKNOWN', 5, 'manual', 'x', NULL)")
        val mum = old.dao().person(7)!!
        assertEquals(listOf("Mum", 21, 20000L, 0, false), listOf(mum.name, mum.goalDays, mum.lastNotified, mum.reminders, mum.paused))
        assertEquals(1, old.dao().events(7).size)
        old.close()
    }

    /** Version 0.26 and 0.27 had holidays, but no ladder yet. */
    @Test fun updatingKeepsHolidaysAndSuggestsSteps() = runBlocking {
        val old = old(8, "INSERT INTO person (id, contactId, lookupKey, name, goalMode, goalDays, counts, countIncoming, created, holidays) VALUES (7, 1, 'k1', 'Mum', 'MAX', 21, 'ANY', 1, 0, 'EID')")
        assertEquals("EID" to true, old.dao().person(7)!!.let { it.holidays to it.climb })
        old.close()
    }

    /** Until version 0.29 nobody was from afar. */
    @Test fun updatingLeavesMeetingUpAsItWas() = runBlocking {
        val old = old(9, "INSERT INTO person (id, contactId, lookupKey, name, goalMode, goalDays, counts, countIncoming, created) VALUES (7, 1, 'k1', 'Mum', 'MAX', 21, 'VISITS', 1, 0)")
        assertEquals(false to Counts.VISITS, old.dao().person(7)!!.let { it.afar to it.counts })
        old.close()
    }

    /** Until version 0.34 everyone was reached directly. */
    @Test fun updatingLeavesEveryoneReachedDirectly() = runBlocking {
        val old = old(10, "INSERT INTO person (id, contactId, lookupKey, name, goalMode, goalDays, counts, countIncoming, created) VALUES (7, 1, 'k1', 'Mum', 'MAX', 21, 'ANY', 1, 0)")
        old.dao().person(7)!!.let { assertNull(it.via); assertFalse(it.through); assertEquals(21, it.goalDays) }
        old.close()
    }

    @Test fun updatingLetsCirclesCountMoreThanVisits() = runBlocking {
        fun row(id: Int, isGroup: Int, oneForAll: Int) = "INSERT INTO person (id, contactId, lookupKey, name, goalMode, goalDays, counts, countIncoming, created, isGroup, oneForAll) " +
            "VALUES ($id, 0, '', 'x', 'MAX', 14, 'VISITS', 1, 0, $isGroup, $oneForAll)"
        val old = old(4, row(1, 1, 0), row(2, 1, 1), row(3, 0, 1))
        assertEquals(listOf(Counts.ANY, Counts.VISITS, Counts.VISITS), listOf(1L, 2L, 3L).map { old.dao().person(it)!!.counts })
        old.close()
    }

    @Test fun updatingTurnsAverageGoalsIntoOrdinaryOnes() = runBlocking {
        fun row(id: Int, mode: String) = "INSERT INTO person (id, contactId, lookupKey, name, goalMode, goalDays, counts, countIncoming, created) VALUES ($id, 0, '', 'x', '$mode', 21, 'ANY', 1, 0)"
        val old = old(6, row(1, "AVERAGE"), row(2, "NONE"), row(3, "MAX"))
        assertEquals(listOf(GoalMode.MAX, GoalMode.NONE, GoalMode.MAX), listOf(1L, 2L, 3L).map { old.dao().person(it)!!.goalMode })
        assertEquals(21, old.dao().person(1)!!.goalDays)
        old.close()
    }

    @Test fun anOldBackupWithAnAverageGoalCanBeRestored() = runBlocking {
        repo.import("""{"version":3,"people":[{"id":1,"name":"Mum","goalMode":"AVERAGE","goalDays":21,"created":0},{"id":2,"name":"Bo","goalMode":"NONE","created":0}],"identities":[],"events":[],"memberships":[]}""")
        assertEquals(listOf(GoalMode.MAX to 21, GoalMode.NONE to 14), listOf(1L, 2L).map { dao.person(it)!!.let { p -> p.goalMode to p.goalDays } })
    }

    private suspend fun eventually(test: suspend () -> Boolean) {
        repeat(100) { if (test()) return; kotlinx.coroutines.delay(20) }
        fail("Did not happen within two seconds")
    }

    private fun title(n: Notification) = n.extras.getString(Notification.EXTRA_TITLE)

    @Test fun aDayToSayHelloRemindsOnceAndIsOver() = runBlocking {
        val mum = add(1); val bo = add(2)
        val today = repo.today()
        // Reminders for Bo had run out, which this has nothing to do with.
        calls = listOf(call("12345678", ago(1), 60, 2), call("87654321", ago(40), 60, 2))
        dao.edit(bo) { copy(reminders = 1, lastNotified = today.toEpochDay() - 9) }
        repo.helloOn(mum, today.plusDays(1))
        repo.helloOn(bo, today.plusDays(1))
        dailyCheck()
        assertEquals(0, shown.size)

        // Both today: one reminder, and the other alone once one is greeted.
        repo.helloOn(mum, today); repo.helloOn(bo, today)
        dailyCheck()
        assertEquals("Say hello to Bo & Mum", title(shown.single()))
        assertEquals(1, dao.person(bo)!!.reminders)
        repo.log(mum, Kind.TEXT, today, Direction.OUT)
        Reminders(app).clearAnswered(repo, app.clock.zone)
        assertEquals("Say hello to Bo", title(shown.single()))
        assertEquals(listOf("Message", "Call"), shown.single().actions.map { it.title })

        // An answer too, and nobody takes the place.
        repo.notToday(bo)
        Reminders(app).clearAnswered(repo, app.clock.zone)
        assertEquals(0, shown.size)
        assertNull(dao.person(bo)!!.helloOn)
        assertEquals(Card.Quiet, card(repo.stage(repo.states()).copy(closing = null), repo.states()))
        dailyCheck()
        assertEquals(0, shown.size)
    }

    @Test fun notTodayToAChosenDayQuietsSomeoneElsesTurn() = runBlocking {
        val mum = add(1); val bo = add(2)
        calls = listOf(call("12345678", ago(1), 60, 2), call("87654321", ago(40), 60, 2))
        repo.sync()
        assertEquals(bo, repo.stage(repo.states()).id)
        repo.helloOn(mum, repo.today())
        assertEquals(mum, (card(repo.stage(repo.states()), repo.states()) as Card.Chosen).state.person.id)
        repo.notToday(mum)
        assertEquals(Card.Quiet, card(repo.stage(repo.states()), repo.states()))
    }

    @Test fun aChosenDayMovedOnceSaidHelloSuggestsNobodyElse() = runBlocking {
        val mum = add(1); val bo = add(2)
        calls = listOf(call("12345678", ago(1), 60, 2), call("87654321", ago(40), 60, 2))
        repo.sync()
        assertEquals(bo, repo.stage(repo.states()).id)
        repo.helloOn(mum, repo.today())
        repo.log(mum, Kind.TEXT, repo.today(), Direction.OUT)
        repo.helloOn(mum, repo.today().plusDays(5))
        assertEquals(Card.Quiet, card(repo.stage(repo.states()).copy(closing = null), repo.states()))
    }

    @Test fun aChosenDayReminderLeavesOutWhoeverIsGreetedForTheDay() = runBlocking {
        contacts = contacts + FakeContact(3, "Sofie", listOf("11112222"))
        val mum = add(1); val bo = add(2); val sofie = add(3)
        val today = repo.today()
        for (id in listOf(mum, bo, sofie)) repo.helloOn(id, today)
        // Greeted for a holiday where Closer does not look.
        dao.put(Setting("${Repository.SKIPPED}$sofie", today.toEpochDay()))
        Reminders(app).update(repo, app.clock.zone)
        val first = title(shown.single())
        Reminders(app).clearAnswered(repo, app.clock.zone)
        assertEquals(first, title(shown.single()))
        // One less is no reason to make a sound again.
        repo.log(mum, Kind.TEXT, today, Direction.OUT)
        Reminders(app).clearAnswered(repo, app.clock.zone)
        assertEquals("Say hello to ${dao.person(bo)!!.name}", title(shown.single()))
        assertEquals(Notification.GROUP_ALERT_SUMMARY, shown.single().groupAlertBehavior)
    }

    @Test fun aChosenDayReminderStillLetsAPlanBeAskedAbout() = runBlocking {
        calls = listOf(call("12345678", ago(40), 60, 2))
        val mum = add(1)
        instances = listOf(instance(1, "Dinner with Mum", -2))
        calendar()
        repo.sync()
        assertNotNull(state(mum).toConfirm)
        repo.helloOn(mum, repo.today())
        Reminders(app).update(repo, app.clock.zone)
        assertEquals("Say hello to Mum", title(shown.single()))
        assertNull(dao.person(mum)!!.lastNotified)
    }

    @Test fun writingToAGroupThroughSomeoneSeenEveryDaySettlesAChosenDay() = runBlocking {
        contacts = listOf(FakeContact(1, "Mum", listOf("12345678")), FakeContact(2, "Bo", emptyList()))
        val mum = add(1); val bo = add(2)
        val g = repo.group(bo, mum)!!; repo.setEveryday(mum, true)
        repo.helloOn(g, repo.today())
        repo.askedVia(g)
        assertNull(dao.person(g)!!.helloOn)
        assertEquals(Card.Quiet, card(repo.stage(repo.states()), repo.states()))
    }

    @Test fun aPlannedCallIsAnAnswerForAnyone() = runBlocking {
        calls = listOf(call("12345678", ago(20), 60, 2))
        val mum = add(1)
        instances = listOf(instance(1, "Call Mum", -2))
        calendar(); dailyCheck()
        assertEquals(listOf("We met", "We talked"), shown.single().actions.map { it.title }.take(2))
        ReminderActions().onReceive(app, Intent(shadowOf(shown.single().actions.first { it.title == "We talked" }.actionIntent).savedIntent))
        eventually { shown.isEmpty() && state(mum).toConfirm == null }
        assertEquals(Kind.CALL, events(mum).first().kind)
    }

    @Test fun linkedIntoOneContactTheDayAheadStays() = runBlocking {
        val mum = add(1); val bo = add(2)
        val ahead = repo.today().plusDays(5)
        repo.helloOn(mum, repo.today().minusDays(30)); repo.helloOn(bo, ahead)
        dao.edit(bo) { copy(lookupKey = "k1", contactId = 1) }; repo.sync()
        assertEquals(ahead, repo.states().single().helloDay)
    }

    @Test fun aChosenDayNeedsAWayToReachThem() = runBlocking {
        val mum = add(1); val bo = add(2)
        dao.edit(bo) { copy(via = mum) }
        repo.helloOn(bo, repo.today())
        assertEquals(repo.today(), state(bo).helloDay)
        repo.remove(mum)
        assertNull(state(bo).helloDay)
    }
}
