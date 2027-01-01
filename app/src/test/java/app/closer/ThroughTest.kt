package app.closer

import android.Manifest.permission.READ_CONTACTS
import android.Manifest.permission.WRITE_CONTACTS
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.closer.domain.*
import app.closer.notify.MessageActivity
import app.closer.notify.Reminders
import app.closer.notify.chat
import app.closer.ui.*
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.MonthDay
import java.time.ZoneOffset

private val today = LocalDate.of(2026, 12, 30)
private fun event(id: Long, daysAgo: Long, kind: Kind, key: String = "$daysAgo$kind", direction: Direction = Direction.UNKNOWN) = Event(id = id * 1000 + daysAgo, personId = id, kind = kind, channel = Channel.ANY, direction = direction,
    time = today.minusDays(daysAgo).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli(), source = Event.MANUAL, sourceKey = key)
private val sara = Watched(Person(id = 1, name = "Sara Holm", created = 0), listOf(identity(1, IdentityKind.PHONE, "12345678", Origin.CONTACTS)))
private fun child(id: Long, name: String, change: Person.() -> Person = { this }) = Watched(Person(id = id, name = name, created = today.toEpochDay() - 400, goalDays = 90, counts = Counts.VISITS, via = 1).change(), emptyList())
private val both = Watched(Person(id = 9, name = "", isGroup = true, created = today.toEpochDay() - 400, goalDays = 90, counts = Counts.VISITS), emptyList())
private fun family(vararg events: Event, all: List<Watched> = listOf(sara, child(2, "Emil"), child(3, "Ali"), both)) = states(all, listOf(Membership(9, 2, 0), Membership(9, 3, 0)).filter { m -> all.any { it.person.id == m.groupId } }, events.sortedByDescending { it.time }, today, ZoneOffset.UTC)
private fun List<PersonState>.of(id: Long) = first { it.person.id == id }

/** People reached through someone else: docs/PLAN-children.md. */
class ThroughDomainTest {
    @Test fun theButtonsReachTheParentAndTheCreditStaysWhereItIs() {
        val all = family(event(1, 1, Kind.CALL), event(2, 120, Kind.MEET), event(3, 120, Kind.MEET))
        val boys = all.of(9)
        assertTrue(boys.person.through)
        assertEquals("Message Sara", boys.chatLabel()); assertEquals("Call Sara", boys.callLabel())
        assertEquals(1L, boys.chat.id); assertEquals("12345678", boys.reach.phone)
        assertEquals("Plan something with Ali & Emil", boys.person.reminderTitle())
        // Talking with Sara is not seeing them, and "We met" on a reminder is about them.
        assertTrue(boys.status.isDue)
        assertFalse(boys.lead.person.id == 1L)
        // One of them on their own is reached the same way.
        assertEquals("Call Sara", all.of(2).callLabel())
    }
    @Test fun aGroupIsOnlyReachedThroughSomeoneIfAllOfThemAre() =
        assertFalse(family(all = listOf(sara, child(2, "Emil") { copy(via = null) }, child(3, "Ali"), both)).of(9).person.through)

    @Test fun nobodyChosenOrGoneStillWorks() {
        val s = family(all = listOf(sara, child(2, "Emil") { copy(via = 0) })).of(2)
        assertTrue(s.person.through); assertNull(s.reach.phone); assertNull(s.via)
        assertEquals("An hour or two is a fine start.", s.explain(Step(Kind.DO, false)))
    }

    @Test fun aParcelIsNoVisitButADayOutIs() {
        assertTrue(family(event(2, 1, Kind.TEXT), event(2, 100, Kind.MEET)).of(9).status.isDue)
        assertFalse(family(event(2, 1, Kind.DO), event(2, 100, Kind.MEET)).of(9).status.isDue)
        // Unless they live far away.
        val far = listOf(sara, child(2, "Emil") { copy(afar = true) })
        assertFalse(family(event(2, 1, Kind.TEXT), event(2, 100, Kind.MEET), all = far).of(2).status.isDue)
    }

    @Test fun oneStepAfterAFewVisitsAndNeverTwice() {
        fun step(vararg e: Event, change: Person.() -> Person = { this }) = family(*e, all = listOf(sara, child(2, "Emil", change))).of(2).step()
        val visits = arrayOf(event(2, 30, Kind.MEET), event(2, 120, Kind.MEET), event(2, 210, Kind.MEET))
        assertEquals(Step(Kind.DO, false), step(*visits))
        assertNull(step(*visits.take(2).toTypedArray()))
        assertNull(step(event(2, 1, Kind.MEET), event(2, 20, Kind.MEET), event(2, 40, Kind.MEET)))
        // It happened, and whether it does again is up to them.
        assertNull(step(*visits, event(2, 250, Kind.DO)))
        assertNull(step(*visits) { copy(afar = true) })
        assertNull(step(*visits) { copy(climb = false) })
        // Parcels do not lead to a call, as messages do.
        assertNull(step(*(0..5).map { event(2, 20L + 30 * it, Kind.TEXT) }.toTypedArray()))
        val s = family(*visits, all = listOf(sara, child(2, "Emil"))).of(2)
        assertEquals("You could ask Sara. An hour or two is a fine start.", s.explain(s.step()!!))
        assertEquals("Maybe something, just you and them?", s.step()!!.title(through = true))
    }

    @Test fun theSameThingsInOtherWords() {
        assertEquals("You sent something", event(2, 1, Kind.TEXT, direction = Direction.OUT).describe(true))
        assertEquals("Did something, just you and them", event(2, 1, Kind.DO).describe(true))
        val all = family(event(1, 5, Kind.MEET, "x"), event(2, 5, Kind.MEET, "x"), event(2, 9, Kind.MEET, "y"))
        assertEquals("With Sara", all.of(9).withVia(all.of(9).events.filter { it.sourceKey == "x" }))
        assertNull(all.of(9).withVia(all.of(9).events.filter { it.sourceKey == "y" }))
    }

    @Test fun whoElseMayHaveBeenThere() {
        val all = family()
        assertEquals(listOf(1L), all.of(9).alongside(all).map { it.person.id })
        assertEquals(listOf(9L), all.of(1).alongside(all).map { it.person.id })
        // Nothing is stored about someone seen every day, and an uncle who only passes things on is not asked about.
        for (change in listOf<Person.() -> Person>({ copy(everydaySince = 1) }, { copy(goalMode = GoalMode.NONE) }))
            family(all = listOf(sara.copy(person = sara.person.change()), child(2, "Emil"))).let { assertEquals(emptyList<Long>(), it.of(2).alongside(it).map { s -> s.person.id }) }
    }

    @Test fun aBirthdayShowsTwoWeeksAheadAndAGreetingThroughTheParentIsEnough() {
        fun near(days: Long, skipped: Set<Long> = emptySet()) = MonthDay.from(today.plusDays(days)).let { d ->
            withOccasions(family(all = listOf(sara, child(2, "Emil"), child(3, "Ali"), both)), mapOf(2L to listOf(YearlyDate(BIRTHDAY, d))), today, skipped = skipped).of(9) }
        assertEquals("Emil's birthday · 13 Jan", near(14).note())
        assertNull(near(15).near)
        assertTrue(near(0).toCongratulate)
        assertTrue(near(0).greetedUnseen(near(0).near!!))
        near(0, setOf(2L)).let { assertFalse(it.toCongratulate); assertTrue(it.greetingDone) }
        // Nobody else's birthday comes earlier than it did.
        val card = mapOf(2L to listOf(YearlyDate(BIRTHDAY, MonthDay.of(3, 1))), 1L to listOf(YearlyDate(BIRTHDAY, MonthDay.from(today.plusDays(10)))))
        val all = withOccasions(family(all = listOf(sara, child(2, "Emil"))), card, today)
        assertEquals(LocalDate.of(2027, 3, 1), all.of(2).occasions.single().date)
        assertNull(all.of(1).near)
    }

    @Test fun lunchWithEmilBergIsNotAboutThisEmil() {
        val berg = Watched(Person(id = 5, name = "Emil Berg", created = 0), emptyList())
        val start = today.plusDays(2).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        fun who(title: String, vararg all: Watched) = withPlans(family(all = listOf(sara, child(2, "Emil"), *all)), Agenda(listOf(Entry(1, start, start + 1, title)), loaded = true), start - 86_400_000).filter { it.plans.isNotEmpty() }.map { it.person.id }
        assertEquals(listOf(5L), who("Lunch with Emil Berg", berg))
        assertEquals(listOf(2L), who("Zoo with Emil"))
    }

    @Test fun nobodyIsSentToAChildToWarmUp() {
        val mum = Person(id = 7, name = "Mum", created = 0)
        val s = family(event(2, 1, Kind.MEET)).of(2)
        val due = status(mum, emptyList(), today, ZoneOffset.UTC)
        assertNull(warmUp(mum, listOf(mum to due, s.person to s.status)))
        assertEquals(s.person.id, warmUp(mum, listOf(mum to due, s.person.copy(via = null) to s.status))?.id)
    }
}

@RunWith(RobolectricTestRunner::class)
class ThroughRepositoryTest {
    private val app = ApplicationProvider.getApplicationContext<CloserApp>()
    private val repo get() = app.repository
    private val dao get() = repo.dao
    private var contacts = listOf(FakeContact(1, "Sara Holm", listOf("12345678")), FakeContact(2, "Emil Holm", listOf("87654321")))
    @Before fun setUp() { shadowOf(app).grantPermissions(READ_CONTACTS, WRITE_CONTACTS); fakeContacts({ c -> contacts = contacts.filter { it.id != c.id } + c }) { contacts } }
    /** As the user would in the phone's Contacts. */
    private suspend fun change(name: String, card: FakeContact.() -> FakeContact) { contacts = contacts.map { if (it.name == name) it.card() else it }; repo.sync() }
    private fun FakeContact.born(day: String) = copy(dates = listOf(Triple(day, 3, null)))
    private val dayNow get() = repo.today().toString().drop(5).let { if (it == "02-29") "--02-28" else "--$it" }
    private fun uri(id: Int) = Uri.parse("content://com.android.contacts/contacts/lookup/k$id/$id")
    private suspend fun state(id: Long) = repo.states().first { it.person.id == id }

    @Test fun brothersAndSistersShareARowHoweverMany() = runBlocking {
        val sara = repo.add(uri(1))!!.first
        val g = repo.addThrough(listOf("Emil", "Ali", "Maya"), sara)!!
        repo.sync()
        state(g).let { assertEquals(listOf(true, true, 90, Counts.VISITS, sara), listOf(it.person.through, it.person.oneForAll, it.person.goalDays, it.person.counting, it.via?.person?.id)) }
        val emil = state(g).members.first { it.person.name == "Emil" }.person.id
        // The day at the park is theirs alone; the lunch is everyone's.
        repo.log(listOf(emil), Kind.DO, repo.today())
        assertEquals(0, state(g).status.daysSince); assertNull(state(sara).status.daysSince)
        repo.log(state(g).own.toList() + sara, Kind.MEET, repo.today())
        assertEquals(1, state(sara).events.size)
        // Deleted on their page, it stays on hers.
        dao.deleteFor(dao.events(sara).single().sourceKey, state(g).own)
        assertEquals(1, dao.events(sara).size); assertEquals(listOf(Kind.DO), state(g).events.map { it.kind })
        // One alone is no group.
        assertFalse(state(repo.addThrough(listOf("Noah"), sara)!!).person.isGroup)
    }

    @Test fun withAParentAmongThemOneIsNoLongerEnough() = runBlocking {
        val sara = repo.add(uri(1))!!.first
        val g = repo.addThrough(listOf("Emil", "Ali", "Maya"), sara)!!
        repo.addMember(g, sara)
        assertFalse(dao.person(g)!!.oneForAll)
        repo.log(sara, Kind.MEET, repo.today())
        assertNull(state(g).status.daysSince)
        // Chosen by the user, it stays when one more joins.
        dao.edit(g) { copy(oneForAll = true) }
        repo.addMember(g, repo.add(uri(2))!!.first)
        assertTrue(dao.person(g)!!.oneForAll)
    }

    @Test fun someoneOnlyInBetweenIsNeverDueAndCanBeRemoved() = runBlocking {
        val uncle = repo.addBetween(uri(1))!!
        assertEquals(GoalMode.NONE, dao.person(uncle)!!.goalMode)
        assertFalse(dao.person(uncle)!!.remindDates)
        val child = repo.addThrough(listOf("Emil"), uncle)!!
        repo.remove(uncle)
        assertEquals(0L, dao.person(child)!!.via)
        // Someone already here keeps their goal.
        val sara = repo.add(uri(1))!!.first
        assertEquals(sara, repo.addBetween(uri(1))); assertEquals(GoalMode.MAX, dao.person(sara)!!.goalMode)
    }

    @Test fun aChildIsAContactLikeAnyoneElse() = runBlocking {
        val sara = repo.add(uri(1))!!.first
        val g = repo.addThrough(listOf("Emil", "Ali"), sara)!!
        assertEquals(listOf("Emil", "Ali"), contacts.drop(2).map { it.name })
        assertEquals(contacts.drop(2).map { "k${it.id}" }.toSet(), state(g).members.map { it.person.lookupKey }.toSet())
        // Renamed and given a birthday there, it shows here.
        change("Emil") { copy(name = "Emil Holm Berg").born("--01-12") }
        val emil = state(g).members.first { it.person.name == "Emil Holm Berg" }
        assertEquals(12, state(emil.person.id).occasions.single().date.dayOfMonth)
        // Removed here, the contact stays.
        repo.remove(emil.person.id); assertEquals(4, contacts.size)
    }

    @Test fun aBirthdayTypedHereIsSavedOnTheContact() = runBlocking {
        val emil = repo.addThrough(listOf("Emil"), 0)!!
        assertTrue(repo.setBirthday(emil, MonthDay.of(1, 12)))
        assertEquals(listOf(Triple("--01-12", 3, null)), contacts.last().dates)
        assertEquals(MonthDay.of(1, 12), MonthDay.from(state(emil).occasions.single().date))
        // Changed, not added to, and a year that was there stays.
        change("Emil") { born("2019-01-12") }
        assertTrue(repo.setBirthday(emil, MonthDay.of(3, 4)))
        assertEquals(listOf("2019-03-04"), contacts.last().dates.map { it.first })
        change("Emil") { born("20190112") }
        repo.setBirthday(emil, MonthDay.of(3, 4)); assertEquals("2019-03-04", contacts.last().dates.single().first)
        // Which it cannot on a day that year did not have.
        repo.setBirthday(emil, MonthDay.of(2, 29))
        assertEquals("--02-29", contacts.last().dates.single().first)
        // Shown as it is written, also in years without that day, or saving it again would move it.
        assertEquals(MonthDay.of(2, 29), state(emil).occasions.single().day)
    }

    @Test fun aBirthdayIsSavedOnAnyonesContact() = runBlocking {
        val sara = repo.add(uri(1))!!.first
        assertTrue(repo.setBirthday(sara, MonthDay.of(1, 12)))
        assertEquals("--01-12", contacts.first { it.name == "Sara Holm" }.dates.single().first)
        assertEquals(MonthDay.of(1, 12), state(sara).occasions.single().day)
        // Written in a way we do not read, its year still stays. So it does under a label of its own.
        change("Sara Holm") { copy(dates = listOf(Triple("14.03.1980", 3, null))) }
        assertTrue(repo.setBirthday(sara, MonthDay.of(3, 14)))
        assertEquals("1980-03-14", contacts.first { it.name == "Sara Holm" }.dates.single().first)
        change("Sara Holm") { copy(dates = listOf(Triple("1980-03-14", 0, "birthday"))) }
        assertEquals("Birthday", state(sara).occasions.single().label)
        assertTrue(repo.setBirthday(sara, MonthDay.of(1, 12)))
        assertEquals("1980-01-12", contacts.first { it.name == "Sara Holm" }.dates.single().first)
        change("Sara Holm") { copy(dates = listOf(Triple("1980-03-14", 0, "Fødselsdag"))) }
        assertTrue(repo.setBirthday(sara, MonthDay.of(1, 12)))
        assertEquals(listOf("1980-01-12"), contacts.first { it.name == "Sara Holm" }.dates.map { it.first })
        // Taken, but not kept, as with a contact on a SIM card.
        fakeContacts({}) { contacts }
        assertFalse(repo.setBirthday(sara, MonthDay.of(3, 4)))
        assertEquals(MonthDay.of(1, 12), state(sara).occasions.single().day)
    }

    @Test fun someoneWhoseContactIsGoneGetsANewOne() = runBlocking {
        val emil = repo.addThrough(listOf("Emil"), 0)!!
        repo.log(emil, Kind.MEET, repo.today())
        contacts = contacts.filter { it.name != "Emil" }
        assertNull(repo.contactOf(emil)); assertFalse(repo.setBirthday(emil, MonthDay.of(1, 12)))
        assertTrue(repo.saveContact(emil))
        assertEquals("Emil", contacts.last().name); assertNotNull(repo.contactOf(emil))
        assertTrue(repo.setBirthday(emil, MonthDay.of(1, 12)))
        assertEquals(1, state(emil).occasions.size); assertEquals(1, state(emil).events.size)
    }

    @Test fun theirContactCanBeChosenAgainButNotSomeoneElses() = runBlocking {
        val sara = repo.add(uri(1))!!.first
        val emil = repo.addThrough(listOf("Emil"), sara)!!
        contacts = contacts.filter { it.name != "Emil" }
        assertEquals("Sara Holm is in Closer already.", repo.relink(emil, uri(1)))
        assertNull(repo.relink(emil, uri(2)))
        repo.sync()
        state(emil).let { assertEquals("Emil Holm", it.person.name); assertEquals(sara, it.person.via); assertNull(it.phone) }
        assertEquals(2, dao.people().size)
    }

    @Test fun someoneWithoutAPhoneIsNoWayToReachOthers() = runBlocking {
        val emil = repo.add(uri(2))!!.first
        assertNull(repo.cannotBeBetween(uri(2))); assertEquals("Emil Holm", repo.cannotBeBetween(uri(2), emil))
        repo.reachThrough(emil, 0)
        assertEquals("Emil Holm", repo.cannotBeBetween(uri(2))); assertNull(repo.cannotBeBetween(uri(1)))
    }

    @Test fun whoeverWritesFromAChildsCardIsNotTheChild() = runBlocking {
        val emil = repo.addThrough(listOf("Emil"), 0)!!
        val key = dao.person(emil)!!.lookupKey
        val seen = Seen(Channel.WHATSAPP, "Mum", "content://com.android.contacts/contacts/lookup/$key/3", Kind.TEXT, Direction.IN, 0)
        assertNull(match(dao.people(), seen))
        repo.reachThrough(emil, null)
        assertEquals(emil, match(dao.people(), seen)?.person?.id)
    }

    @Test fun nobodyIsAddedIfTheContactCannotBeSaved() = runBlocking {
        val sara = repo.add(uri(1))!!.first
        fakeContacts { contacts }
        assertNull(repo.addThrough(listOf("Emil"), sara))
        assertEquals(listOf(sara), dao.people().map { it.person.id })
    }

    @Test fun theParentsNumberOnAChildsCardCreditsOnlyTheParent() = runBlocking {
        val sara = repo.add(uri(1))!!.first
        val emil = repo.addThrough(listOf("Emil"), sara)!!
        change("Emil") { copy(phones = listOf("12345678")) }
        assertEquals(emptyList<Identity>(), dao.people().first { it.person.id == emil }.identities)
        // The same for one who was here before.
        val holm = repo.add(uri(2))!!.first
        repo.reachThrough(holm, sara); repo.sync()
        assertEquals(emptyList<Identity>(), dao.people().first { it.person.id == holm }.identities)
    }

    @Test fun oneOfThemGetsAPhone() = runBlocking {
        val sara = repo.add(uri(1))!!.first
        val g = repo.addThrough(listOf("Emil", "Ali"), sara)!!
        val emil = state(g).members.first { it.person.name == "Emil" }.person.id
        repo.log(state(g).own.toList(), Kind.MEET, repo.today())
        repo.reachThrough(emil, null); repo.sync(); assertNull(state(emil).phone)
        change("Emil") { copy(phones = listOf("55555555")) }
        state(emil).let { assertEquals("55555555", it.phone); assertNull(it.person.via); assertEquals(1, it.events.size) }
        assertTrue(state(g).members.first { it.person.id != emil }.person.through)
        val ali = state(g).members.first { it.person.id != emil }.person.id
        change("Ali") { copy(phones = listOf("66666666")) }
        repo.reachThrough(ali, null); repo.sync(); assertEquals("66666666", state(ali).phone)
    }

    @Test fun reachingAContactThroughSomeoneAndBack() = runBlocking {
        val sara = repo.add(uri(1))!!.first; val emil = repo.add(uri(2))!!.first
        repo.reachThrough(emil, sara)
        dao.person(emil)!!.let { assertEquals(listOf(sara, Counts.VISITS, 90), listOf(it.via, it.counts, it.goalDays)) }
        repo.reachThrough(emil, null)
        assertNull(dao.person(emil)!!.via)
        // Nobody is reached through themselves.
        repo.reachThrough(emil, emil)
        assertNull(dao.person(emil)!!.via)
    }

    @Test fun askingTheParentIsAnAnswerForNow() = runBlocking {
        val sara = repo.add(uri(1))!!.first
        repo.log(sara, Kind.CALL, repo.today().minusDays(1))
        val emil = repo.addThrough(listOf("Emil"), sara)!!
        dao.edit(emil) { copy(created = created - 100) }
        assertEquals(emil, repo.stage(repo.states()).id)
        repo.askedVia(emil)
        val stage = repo.stage(repo.states())
        assertTrue(stage.quiet); assertTrue(emil in stage.aside)
        // Nothing is noted, so the ring stays open.
        assertTrue(state(emil).status.isDue)
    }

    @Test fun greetedOnTheDayThroughTheParent() = runBlocking {
        val sara = repo.add(uri(1))!!.first
        val emil = repo.addThrough(listOf("Emil"), sara)!!
        change("Emil") { born(dayNow) }
        assertTrue(state(emil).toCongratulate)
        repo.greeting(emil)
        assertFalse(state(emil).toCongratulate)
    }

    @Test fun askingOnASharedPageIsTheGreetingToo() = runBlocking {
        val sara = repo.add(uri(1))!!.first
        val g = repo.addThrough(listOf("Emil", "Ali"), sara)!!
        val emil = state(g).members.first { it.person.name == "Emil" }.person.id
        change("Emil") { born(dayNow) }
        assertTrue(state(g).toCongratulate)
        assertEquals(listOf(g), repo.askedVia(g))
        assertFalse(state(g).toCongratulate)
    }

    @Test fun askingRestsTheRowAlsoOnSomeoneElsesTurnAndFromAChildsOwnPage() = runBlocking {
        val sara = repo.add(uri(1))!!.first
        val g = repo.addThrough(listOf("Emil", "Ali"), sara)!!
        for (id in listOf(g, sara)) dao.edit(id) { copy(created = created - 200) }
        val day = repo.today().toEpochDay()
        dao.setStage(Stage(day, sara, day))
        assertEquals(listOf(g), repo.askedVia(state(g).members.first().person.id))
        val stage = repo.stage(repo.states())
        assertEquals(sara, stage.id); assertFalse(stage.quiet); assertTrue(g in stage.aside)
        // Someone reached directly is not put off by it.
        assertEquals(emptyList<Long>(), repo.askedVia(sara))
    }

    @Test fun callingTheParentFromAReminderIsAnAnswerToo() = runBlocking {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val sara = repo.add(uri(1))!!.first
        repo.log(sara, Kind.CALL, repo.today().minusDays(1))
        // From afar there is a call next to the message.
        val emil = repo.addThrough(listOf("Emil"), sara)!!
        dao.edit(emil) { copy(created = created - 100, afar = true) }
        Reminders(app).update(repo, app.clock.zone)
        val manager = app.getSystemService(android.app.NotificationManager::class.java)
        val call = manager.activeNotifications.single().notification.actions.first { it.title == "Call Sara" }
        org.robolectric.Robolectric.buildActivity(MessageActivity::class.java, shadowOf(call.actionIntent).savedIntent).create()
        assertEquals(android.content.Intent.ACTION_DIAL, shadowOf(app).nextStartedActivity.action)
        repeat(100) { if (manager.activeNotifications.isNotEmpty()) Thread.sleep(50) }
        assertEquals(0, manager.activeNotifications.size)
        assertTrue(emil in repo.stage(repo.states()).aside)
    }

    @Test fun aBackupKeepsWhoIsInBetween() = runBlocking {
        val sara = repo.add(uri(1))!!.first
        val emil = repo.addThrough(listOf("Emil"), sara)!!
        repo.import(repo.export())
        assertEquals(sara, dao.person(emil)!!.via)
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w384dp-h780dp-xhdpi")
class ThroughScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private fun show(name: String, content: @Composable () -> Unit) { rule.setContent { CloserTheme(false, content) }; shot(name) }
    private fun shot(name: String) { rule.waitForIdle(); captureScreenRoboImage("build/screens/through-$name.png") }
    private val seen = arrayOf(event(1, 102, Kind.MEET, "x"), event(2, 102, Kind.MEET, "x"), event(3, 102, Kind.MEET, "x"), event(2, 148, Kind.TEXT, direction = Direction.OUT), event(3, 190, Kind.MEET), event(2, 280, Kind.MEET), event(1, 12, Kind.CALL))
    private val boys = child(2, "Emil")
    private fun all(vararg e: Event = seen) = withOccasions(family(*e, all = listOf(sara, boys, child(3, "Ali"), both)), mapOf(2L to listOf(YearlyDate(BIRTHDAY, MonthDay.of(1, 12)))), today)

    @Test fun home() {
        var rested: Long? = null
        val people = all().filter { it.listed && it.person.id == 9L } + all().of(1)
        show("home") { HomeContent(people, card(chooseStage(Stage(), people), people), true, true, {}, {}, {}, {}, false, {}, HomeActions(message = { _, then -> then() }, notToday = { rested = it })) }
        rule.onNodeWithText("Plan something with Ali & Emil?").assertExists()
        rule.onNodeWithText("Call Sara").assertDoesNotExist()
        rule.onNodeWithText("Message Sara").performClick()
        assertEquals(9L, rested)
    }
    @Test fun birthdayAhead() {
        val people = all(event(2, 1, Kind.MEET), event(1, 1, Kind.CALL)).filter { it.listed }
        show("birthday") { HomeContent(people, card(chooseStage(Stage(), people), people), true, true, {}, {}, {}, {}, false, {}) }
        rule.onNodeWithText("You saw Emil yesterday").assertExists()
        rule.onNodeWithContentDescription("Emil's birthday · 12 Jan", substring = true).assertExists()
    }
    @Composable private fun Page(id: Long, onLog: (Kind, List<Long>) -> Unit = { _, _ -> }) = all().let { all ->
        PersonContent(all.of(id), {}, null, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, { k, _, who -> onLog(k, who) }, {}, {}, {}, alongside = all.of(id).alongside(all)) }
    @Test fun theirPage() {
        var logged: Pair<Kind, List<Long>>? = null
        show("page") { Page(9) { k, who -> logged = k to who } }
        for (t in listOf("Every 3 months", "Contact via Sara", "Maybe something, just you and them?", "You could ask Sara. An hour or two is a fine start.")) rule.onNodeWithText(t).assertExists()
        rule.onNodeWithContentDescription("Note something").performClick()
        shot("log")
        rule.onNodeWithText("Sara too").performClick()
        shot("log-too")
        rule.onNodeWithText("I sent something").assertIsNotEnabled()
        rule.onNodeWithText("We did something, just us").assertIsNotEnabled()
        rule.onNodeWithText("We met").performClick()
        assertEquals(Kind.MEET to setOf(1L, 2L, 3L), logged?.let { it.first to it.second.toSet() })
    }
    @Test fun fromAfarItStillSaysThroughWhom() {
        val far = family(all = listOf(sara, child(2, "Emil") { copy(afar = true) }))
        show("afar") { PersonContent(far.of(2), {}, null, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, { _, _, _ -> }, {}, {}, {}) }
        rule.onNodeWithText("Every 3 months · from afar").assertExists()
        rule.onNodeWithText("Contact via Sara").assertExists()
    }
    @Test fun theParentsPage() {
        var logged: Pair<Kind, List<Long>>? = null
        show("parent") { Page(1) { k, who -> logged = k to who } }
        rule.onNodeWithContentDescription("Note something").performClick()
        rule.onNodeWithText("I wrote").assertIsEnabled()
        rule.onNodeWithText("Ali & Emil too").performClick()
        shot("parent-log")
        rule.onNodeWithText("I did something for them").assertIsNotEnabled()
        rule.onNodeWithText("We talked").performClick()
        assertEquals(Kind.CALL to setOf(1L, 2L, 3L), logged?.let { it.first to it.second.toSet() })
    }
    @Test fun editing() {
        var via: Long? = null
        val all = all()
        show("goal") { GoalContent(all.of(9), emptyList(), listOf(all.of(1)), true, GoalActions(via = { via = it })) }
        rule.onNodeWithText("Birthday 12 Jan").assertExists()
        rule.onNodeWithText("Reach them through").performScrollTo().performClick()
        shot("reach")
        rule.onNode(hasText("Sara Holm") and androidx.compose.ui.test.isSelectable()).performClick()
        assertEquals(1L, via)
    }
    @Test fun aBirthdayIsChosenOnTwoWheels() {
        var saved: MonthDay? = null; var opened: String? = null; var phone: Long? = null
        val all = all()
        show("goal-about") { GoalContent(all.of(9), emptyList(), listOf(all.of(1)), false, GoalActions(birthday = { p, d -> if (p.id == 2L) saved = d }, contact = { opened = it.name }, phoneNow = { phone = it.id })) }
        fun open(line: String) = rule.onNodeWithText(line).performScrollTo().performClick()
        fun turn(wheel: String, to: Int) = rule.onNodeWithContentDescription(wheel).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(to - 1f) }
        open("Birthday 12 Jan"); shot("about")
        rule.onAllNodesWithText("Birthday 12 Jan")[1].performClick()
        shot("wheels")
        rule.onNodeWithContentDescription("Day").assert(androidx.compose.ui.test.hasStateDescription("12"))
        turn("Day", 31); turn("Month", 2); rule.waitForIdle()
        // There is no 31st of February, and a wheel does not leave you there.
        rule.onNodeWithContentDescription("Day").assert(androidx.compose.ui.test.hasStateDescription("29"))
        // Round the end of the year.
        rule.onNodeWithContentDescription("Month").performTouchInput { swipeDown(startY = height * 0.5f, endY = height * 0.85f, durationMillis = 600) }
        rule.waitForIdle(); shot("wheels-turned")
        turn("Day", 25); turn("Month", 9)
        rule.onNodeWithText("Save").performClick()
        assertEquals(MonthDay.of(9, 25), saved)
        open("Add a birthday"); rule.onNodeWithText("Open contact").performClick(); assertEquals("Ali", opened)
        open("Birthday 12 Jan"); rule.onNodeWithText("Emil has a phone now").performClick(); assertEquals(2L, phone)
    }
    @Test fun offersANewContact() {
        var saved = false; var chosen = false
        show("no-contact") { NoContactDialog("Emil", { saved = true }, { chosen = true }, {}) }
        rule.onNodeWithText("Save a new contact").performClick(); assertTrue(saved)
        rule.onNodeWithText("Choose from contacts").performClick(); assertTrue(chosen)
    }
    @Test fun nextIsInSightHoweverManyThereAre() {
        val many = (1L..20).map { n -> all().of(1).let { it.copy(watched = it.watched.copy(person = it.person.copy(id = n, name = "Person $n"))) } }
        show("add-many") { ThroughContent(many, null, {}, {}, {}) { _, _ -> } }
        rule.onNodeWithText("Next").assertIsDisplayed()
        // The last choice is not behind it.
        rule.onNodeWithText("Someone else").performScrollTo().assertIsDisplayed()
        shot("add-many-end")
    }
    @Test fun nobodyHasToBeInBetween() {
        var done: Pair<List<String>, Long>? = null
        show("add-nobody") { ThroughContent(listOf(all().of(1)), null, {}, {}, {}) { n, v -> done = n to v } }
        rule.onNode(hasSetTextAction()).performTextInput("Emil")
        rule.onNodeWithText("Next").performClick()
        assertEquals(listOf("Emil") to 0L, done)
        // Chosen and taken back.
        rule.onNodeWithText("Sara Holm").performClick(); rule.onNodeWithText("Nobody in particular").performClick(); rule.onNodeWithText("Next").performClick()
        assertEquals(0L, done!!.second)
    }
    private val alone = withOccasions(family(*seen, all = listOf(sara, child(2, "Emil") { copy(via = 0) })), mapOf(2L to listOf(YearlyDate(BIRTHDAY, MonthDay.of(1, 12)))), today)
    @Test fun homeWithNobodyInBetween() {
        val people = alone.filter { it.person.id == 2L }
        show("home-nobody") { HomeContent(people, card(chooseStage(Stage(), people), people), true, true, {}, {}, {}, {}, false, {}) }
        rule.onNodeWithText("Plan").assertExists()
        rule.onNodeWithText("Message", substring = true).assertDoesNotExist(); rule.onNodeWithText("Call", substring = true).assertDoesNotExist()
    }
    @Test fun aBirthdayWithNobodyInBetweenCanBeAnswered() {
        var opened: Long? = null
        val people = withOccasions(family(event(2, 30, Kind.MEET), all = listOf(sara, child(2, "Emil") { copy(via = 0) })), mapOf(2L to listOf(YearlyDate(BIRTHDAY, MonthDay.from(today)))), today).filter { it.person.id == 2L }
        show("birthday-nobody") { HomeContent(people, card(chooseStage(Stage(), people), people), true, true, {}, { opened = it }, {}, {}, false, {}) }
        rule.onNodeWithText("It's Emil's birthday").assertExists()
        rule.onNodeWithText("Been in touch").performClick(); assertEquals(2L, opened)
    }
    @Test fun pageWithNobodyInBetween() {
        show("page-nobody") { PersonContent(alone.of(2), {}, null, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, alongside = alone.of(2).alongside(alone)) }
        rule.onNodeWithText("Every 3 months").assertExists()
        rule.onNodeWithText("Message", substring = true).assertDoesNotExist()
        rule.onNodeWithContentDescription("Note something").performClick()
        rule.onNodeWithText("too", substring = true).assertDoesNotExist()
    }
    @Test fun choosingNobodyLater() {
        var via: Long? = null
        show("goal-nobody") { GoalContent(all().of(9), emptyList(), listOf(all().of(1)), false, GoalActions(via = { via = it })) }
        rule.onNodeWithText("Reach them through").performScrollTo().performClick()
        shot("reach-nobody")
        rule.onNodeWithText("Nobody in particular").performClick()
        assertEquals(0L, via)
    }
    @Test fun adding() {
        var done: Pair<List<String>, Long>? = null
        show("add") { ThroughContent(listOf(all().of(1)), null, {}, {}, {}) { n, v -> done = n to v } }
        rule.onNodeWithText("Next").assertIsNotEnabled()
        rule.onNode(hasSetTextAction()).performTextInput("Emil ")
        rule.onNodeWithText("Add another name").performClick()
        rule.onNodeWithText("Sara Holm").performClick()
        shot("add-filled")
        rule.onNodeWithText("Next").performClick()
        // An empty second name is nobody.
        assertEquals(listOf("Emil") to 1L, done)
    }
}

@RunWith(RobolectricTestRunner::class)
class AddThroughTest : LaunchTest() {
    @Test fun addingSomeoneWithoutAPhone() {
        shadowOf(app).grantPermissions(READ_CONTACTS, WRITE_CONTACTS)
        var contacts = emptyList<FakeContact>()
        fakeContacts({ c -> contacts = contacts.filter { it.id != c.id } + c }) { contacts }
        runBlocking { app.repository.dao.add(Person(name = "Sara", created = app.repository.today().toEpochDay()), emptyList()) }
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor(hasContentDescription("Add person"))
            rule.onNodeWithContentDescription("Add person").performClick()
            rule.onNodeWithText("Someone without a phone", substring = true).performClick()
            waitFor(hasText("Who do you reach them through?"))
            rule.onNode(hasSetTextAction()).performTextInput("Emil")
            rule.onNodeWithText("Sara").performClick()
            rule.onNodeWithText("Next").performClick()
            waitFor(hasText("See each other"))
            rule.onNodeWithText("Done").performClick()
            waitFor(hasText("Contact via Sara"))
            assertEquals(listOf("Emil"), contacts.map { it.name })
        }
    }
}
