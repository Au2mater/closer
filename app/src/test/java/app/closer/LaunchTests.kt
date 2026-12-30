package app.closer

import android.content.Intent
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import app.closer.ui.MainViewModel
import app.closer.ui.dailyReflection
import java.util.TimeZone
import app.closer.domain.*
import app.closer.notify.EXTRA_PERSON
import app.closer.work.DailyCheck
import app.closer.work.MorningCheck
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The whole app, started the way the phone starts it. One launch per class: a second launch in the
 * same process stays blank under Robolectric, so the build gives every class its own process.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w384dp-h780dp-xhdpi")
abstract class LaunchTest {
    @get:Rule val rule = createEmptyComposeRule()
    protected val app = ApplicationProvider.getApplicationContext<CloserApp>()

    /** Lets background work reach the simulated main thread between looks. */
    protected fun eventually(test: () -> Boolean) {
        repeat(100) { Thread.sleep(50); rule.waitForIdle(); if (test()) return }
        throw AssertionError("Did not happen within five seconds")
    }
    protected fun waitFor(m: SemanticsMatcher) = eventually { rule.onAllNodes(m).fetchSemanticsNodes().isNotEmpty() }

}

@RunWith(RobolectricTestRunner::class)
class FirstStartTest : LaunchTest() {
    @Test fun firstStartLeadsToSetup() {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor(hasText("Get started"))
            rule.onNodeWithText("Get started").performClick()
            waitFor(hasText("Calls and texts"))
            for (name in listOf(DailyCheck.NAME, MorningCheck.NAME)) eventually { WorkManager.getInstance(app).getWorkInfosForUniqueWork(name).get().size == 1 }
            val morning = WorkManager.getInstance(app).getWorkInfosForUniqueWork(MorningCheck.NAME).get().single().nextScheduleTimeMillis
            assertEquals(java.time.LocalTime.of(9, 0), java.time.Instant.ofEpochMilli(morning).atZone(app.clock.zone).toLocalTime())
        }
    }
}

/** On a small phone, for the same reason as [DescribeTest]. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w320dp-h640dp-xhdpi")
class DidSomethingTest : LaunchTest() {
    @Test fun oneTapIsEnoughAndWordsCanFollow() {
        val dao = app.repository.dao
        val id = runBlocking { dao.add(Person(name = "Mum", created = app.repository.today().toEpochDay() - 30), emptyList()) }
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java).putExtra(EXTRA_PERSON, id)).use { scenario ->
            var activity: MainActivity? = null; scenario.onActivity { activity = it }
            waitFor(hasContentDescription("Note something"))
            rule.onNodeWithContentDescription("Note something").performClick()
            rule.onNodeWithText("I did something for them").performClick()
            waitFor(hasText("Add a few words"))
            com.github.takahirom.roborazzi.captureScreenRoboImage("build/screens/noted.png")
            assertEquals(Kind.DO to null, runBlocking { dao.events(id).single().let { it.kind to it.note } })
            rule.onNodeWithText("Add a few words").performClick()
            waitFor(hasText("What did you do?"))
            rule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("Brought soup")
            rule.onNodeWithText("Save").performClick()
            waitFor(hasText("Brought soup"))
            // Described from the history while words are still being offered: nothing is left to offer.
            rule.onNodeWithContentDescription("Note something").performClick()
            rule.onNodeWithText("I did something for them").performClick()
            waitFor(hasText("Add a few words"))
            val second = runBlocking { dao.events(id).first { it.note == null } }
            val model = androidx.lifecycle.ViewModelProvider(activity!!)[MainViewModel::class.java]
            model.note(second.sourceKey, "Helped with the move")
            eventually { rule.onAllNodes(hasText("Add a few words")).fetchSemanticsNodes().isEmpty() }
            model.deleteEvent(second, listOf(id))
            eventually { runBlocking { dao.events(id).size == 1 } }
        }
        assertEquals("Brought soup", runBlocking { dao.events(id).single().note })
    }
}

@RunWith(RobolectricTestRunner::class)
class OpenedFromReminderTest : LaunchTest() {
    @Test fun reminderOpensThePersonAndLoggingWorks() {
        val dao = app.repository.dao
        val id = runBlocking { dao.add(Person(name = "Mum", created = app.repository.today().toEpochDay() - 30), emptyList()) }
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java).putExtra(EXTRA_PERSON, id)).use {
            waitFor(hasContentDescription("Note something"))
            rule.onNodeWithContentDescription("Note something").performClick()
            rule.onNodeWithText("We talked").performClick()
            waitFor(hasText("In touch today"))
            rule.onNodeWithText("Every other week").performClick()
            waitFor(hasText("Be in touch"))
            rule.onNodeWithText("Monthly").performClick()
            eventually { runBlocking { dao.person(id)!!.goalDays == 30 } }
        }
        assertEquals(Kind.CALL, runBlocking { dao.events(id).single().kind })
    }
}

@RunWith(RobolectricTestRunner::class)
class SaidHelloTest : LaunchTest() {
    @Test fun comingBackFromTheChatClosesTheRing() {
        val dao = app.repository.dao
        val day = app.repository.today().toEpochDay()
        val id = runBlocking { dao.add(Person(name = "Mum", created = day - 30), listOf(identity(0, IdentityKind.PHONE, "12345678", Origin.CONTACTS))) }
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java).putExtra(EXTRA_PERSON, id)).use { activity ->
            waitFor(hasContentDescription("Message"))
            rule.onNodeWithContentDescription("Message").performClick()
            eventually { org.robolectric.Shadows.shadowOf(app).nextStartedActivity?.action == Intent.ACTION_SENDTO }
            eventually { runBlocking { app.repository.wentToWrite() } }
            activity.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
            activity.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            waitFor(hasText("Did you say hello to Mum?"))
            rule.onNodeWithText("Yes").performClick()
            waitFor(hasText("In touch today"))
        }
        assertEquals(Kind.TEXT to Direction.OUT, runBlocking { dao.events(id).single().let { it.kind to it.direction } })
    }
}

@RunWith(RobolectricTestRunner::class)
class GroupingTest : LaunchTest() {
    @Test fun twoPeopleBecomeOneRowAndSeparateAgain() {
        val dao = app.repository.dao
        val day = app.repository.today().toEpochDay()
        val sofie = runBlocking { dao.add(Person(name = "Sofie", created = day), emptyList()).also { dao.add(Person(name = "Jonas", goalDays = 30, created = day), emptyList()) } }
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java).putExtra(EXTRA_PERSON, sofie)).use {
            waitFor(hasText("Every other week"))
            rule.onNodeWithText("Every other week").performClick()
            waitFor(hasText("Together with"))
            rule.onNodeWithText("Together with").performClick()
            rule.onNodeWithText("Jonas").performClick()
            waitFor(hasText("One of them is enough"))
            rule.onNodeWithContentDescription("Back").performClick()
            waitFor(hasText("Jonas & Sofie"))
            rule.onNodeWithContentDescription("Note something").performClick()
            rule.onNodeWithText("We met").performClick()
            waitFor(hasText("In touch today"))
            rule.onNodeWithContentDescription("Back").performClick()
            waitFor(hasContentDescription("Settings"))
            assertEquals(1, rule.onAllNodes(hasContentDescription("Jonas & Sofie", substring = true)).fetchSemanticsNodes().size)
            assertEquals(0, rule.onAllNodes(hasContentDescription("Jonas")).fetchSemanticsNodes().size)
            rule.onNodeWithContentDescription("Jonas & Sofie", substring = true).performClick()
            waitFor(hasText("Every other week"))
            rule.onNodeWithText("Every other week").performClick()
            waitFor(hasText("Show them separately"))
            rule.onNodeWithText("Show them separately").performScrollTo().performClick()
            rule.onNodeWithText("Show separately").performClick()
            waitFor(hasContentDescription("Jonas, In touch"))
        }
        assertEquals(listOf("Jonas" to 30, "Sofie" to 14), runBlocking { dao.people() }.map { it.person.name to it.person.goalDays }.sortedBy { it.first })
        assertEquals(1, runBlocking { dao.events(sofie) }.size)
    }
}

@RunWith(RobolectricTestRunner::class)
class RemovingTest : LaunchTest() {
    /** Also while paused, when the goal itself is not shown. */
    @Test fun aPausedPersonCanBeRemoved() {
        val dao = app.repository.dao
        val id = runBlocking { dao.add(Person(name = "Sofie", paused = true, created = app.repository.today().toEpochDay()), emptyList()) }
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java).putExtra(EXTRA_PERSON, id)).use {
            waitFor(hasContentDescription("Edit"))
            rule.onNodeWithContentDescription("Edit").performClick()
            waitFor(hasText("Remove Sofie"))
            rule.onNodeWithText("Remove Sofie").performScrollTo().performClick()
            rule.onNodeWithText("Remove").performClick()
            waitFor(hasText("Who do you want to stay close to?"))
        }
        assertEquals(0, runBlocking { dao.people() }.size)
    }
}

@RunWith(RobolectricTestRunner::class)
class CalendarTest : LaunchTest() {
    /** New event, back with it made, then changed your mind. */
    @Test fun aNewEventBecomesTheirPlan() {
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.READ_CALENDAR)
        var ids = listOf(1L)
        fake("com.android.calendar") { uri, _, _ ->
            val at = System.currentTimeMillis() + 3 * 86_400_000L
            when (uri.pathSegments[0]) {
                "events" -> ids.map { mapOf("_id" to it) }
                "attendees" -> emptyList()
                "calendars" -> listOf(fakeCalendar())
                else -> ids.map { mapOf("event_id" to it, "begin" to at, "end" to at + 3_600_000, "title" to "Event $it", "allDay" to 0, "eventStatus" to 1,
                    "selfAttendeeStatus" to 0, "calendar_id" to 1L, "original_id" to null) }
            }
        }
        val id = runBlocking { app.repository.dao.add(Person(name = "Sofie", created = app.repository.today().toEpochDay()), emptyList()) }
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java).putExtra(EXTRA_PERSON, id)).use { activity ->
            waitFor(hasContentDescription("Plan"))
            rule.onNodeWithContentDescription("Plan").performClick()
            waitFor(hasText("Event 1"))
            rule.onNodeWithText("New event").performClick()
            rule.waitUntil(5000) { rule.runOnIdle { org.robolectric.Shadows.shadowOf(app).nextStartedActivity }?.action == Intent.ACTION_INSERT }
            ids = listOf(1L, 2L)
            activity.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
            activity.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            waitFor(hasText("Event 2"))
            rule.onNodeWithText("Event 2").performClick()
            rule.onNodeWithText("Not with Sofie").performClick()
            rule.waitUntil(5000) { rule.onAllNodes(hasText("Event 2")).fetchSemanticsNodes().isEmpty() }
        }
    }
}

@RunWith(RobolectricTestRunner::class)
class SharedCalendarTest : LaunchTest() {
    /** From the list without the event to choosing it, by way of the calendar it is on. */
    @Test fun anEventOnASharedCalendarCanBePicked() {
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.READ_CALENDAR)
        val at = System.currentTimeMillis() + 3 * 86_400_000L
        fake("com.android.calendar") { uri, _, _ -> when (uri.pathSegments[0]) {
            "attendees" -> emptyList()
            "calendars" -> listOf(fakeCalendar(), fakeCalendar(2, "Family", access = 200))
            else -> listOf(mapOf("event_id" to 1L, "begin" to at, "end" to at + 3_600_000, "title" to "Friends visit", "allDay" to 0, "eventStatus" to 1,
                "selfAttendeeStatus" to 0, "calendar_id" to 2L, "original_id" to null))
        } }
        val id = runBlocking { app.repository.dao.add(Person(name = "Sofie", created = app.repository.today().toEpochDay()), emptyList()) }
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java).putExtra(EXTRA_PERSON, id)).use {
            waitFor(hasContentDescription("Plan"))
            rule.onNodeWithContentDescription("Plan").performClick()
            waitFor(hasText("Nothing coming up in your calendar"))
            rule.onNodeWithText("Calendars").performClick()
            waitFor(hasText("Family"))
            rule.onNodeWithText("Family").performClick()
            eventually { app.repository.agenda.value.entries.size == 1 }
            rule.onNodeWithContentDescription("Back").performClick()
            waitFor(hasText("Friends visit"))
            rule.onNodeWithText("Friends visit").performClick()
            eventually { runBlocking { app.repository.states().single().plans.size == 1 } }
        }
    }
}

@RunWith(RobolectricTestRunner::class)
class DidYouMeetTest : LaunchTest() {
    /** Whoever is unticked has answered as well, and is not asked again. */
    @Test fun answeringSettlesItForEveryone() {
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.READ_CALENDAR)
        val at = System.currentTimeMillis() - 2 * 86_400_000L
        fake("com.android.calendar") { uri, _, _ ->
            if (uri.pathSegments[0] == "attendees") emptyList() else if (uri.pathSegments[0] == "calendars") listOf(fakeCalendar()) else listOf(mapOf("event_id" to 1L, "begin" to at, "end" to at + 3_600_000, "title" to "Lunch Sofie Bo", "allDay" to 0, "eventStatus" to 1,
                "selfAttendeeStatus" to 0, "calendar_id" to 1L, "original_id" to null))
        }
        val dao = app.repository.dao
        fun add(name: String) = runBlocking { dao.add(Person(name = name, created = 0), listOf(identity(0, IdentityKind.NAME, name, Origin.CONTACTS))) }
        val sofie = add("Sofie"); val bo = add("Bo")
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java).putExtra(EXTRA_PERSON, sofie)).use {
            waitFor(hasText("Did you meet", substring = true))
            rule.onNodeWithText("Answer").performClick()
            rule.onNodeWithText("Bo").performClick()
            rule.onNodeWithText("We met").performClick()
            eventually { runBlocking { app.repository.states().all { it.toConfirm == null } } }
        }
        assertEquals(listOf(sofie), runBlocking { dao.allEvents().map { it.personId } })
    }
}

@RunWith(RobolectricTestRunner::class)
class InvitationSeenTest : LaunchTest() {
    @Test fun openingCloserCountsAsSeeingIt() {
        val day = app.repository.today().toEpochDay()
        runBlocking { app.repository.dao.add(Person(name = "Sofie", created = day - 30), emptyList()) }
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor(hasText("Say hello to Sofie?"))
            eventually { runBlocking { app.repository.dao.setting("stage.seen") == 1L } }
        }
    }
}

@RunWith(RobolectricTestRunner::class)
class PullDownTest : LaunchTest() {
    @Test fun pullingDownReadsWhatIsNew() {
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.READ_CALL_LOG)
        var calls = emptyList<Map<String, Any?>>()
        val reads = java.util.concurrent.atomic.AtomicInteger()
        fake("call_log") { _, _, _ -> reads.incrementAndGet(); calls }
        runBlocking { app.repository.dao.add(Person(name = "Sofie", created = app.repository.today().toEpochDay()),
            listOf(identity(0, IdentityKind.PHONE, "12345678", Origin.CONTACTS))) }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var model: MainViewModel
            scenario.onActivity { model = androidx.lifecycle.ViewModelProvider(it)[MainViewModel::class.java] }
            waitFor(hasContentDescription("Sofie, No reminder due"))
            eventually { runBlocking { app.repository.dao.setting("sync.calls") != null } }
            calls = listOf(mapOf("number" to "12345678", "date" to System.currentTimeMillis() - 60_000, "duration" to 60, "type" to 2))
            rule.onNodeWithContentDescription("Sofie, No reminder due").performTouchInput { swipeDown(startY = 0f, endY = 700f) }
            eventually { runBlocking { app.repository.dao.allEvents().size == 1 } }
            waitFor(hasContentDescription("Sofie, In touch"))
            eventually { !model.updating.value }

            // Hold the opening update just before it reads calls. Both pulls should share that read.
            val before = reads.get()
            val calendar = java.util.concurrent.CountDownLatch(1)
            val release = java.util.concurrent.CountDownLatch(1)
            org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.READ_CALENDAR)
            fake("com.android.calendar") { _, _, _ ->
                calendar.countDown()
                release.await()
                emptyList()
            }
            try {
                scenario.onActivity { model.refresh() }
                eventually { calendar.count == 0L }
                scenario.onActivity { model.update(); model.update() }
            } finally { release.countDown() }
            eventually { !model.updating.value }
            assertEquals(before + 1, reads.get())
        }
    }
}

@RunWith(RobolectricTestRunner::class)
class HolidaysTest : LaunchTest() {
    @Test fun choosingSomeoneForAHolidayIsKept() {
        val dao = app.repository.dao
        val id = runBlocking { dao.insert(Person(name = "Mum", created = app.repository.today().toEpochDay())) }
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor(hasContentDescription("Settings"))
            rule.onNodeWithContentDescription("Settings").performClick()
            for (step in listOf("Holidays", "Christmas", "Mum")) { waitFor(hasText(step)); rule.onNodeWithText(step).performClick(); rule.waitForIdle() }
            eventually { runBlocking { dao.person(id)!!.greetedOn == setOf(Holiday.CHRISTMAS) } }
        }
    }
}

@RunWith(RobolectricTestRunner::class)
class QuietDayTest : LaunchTest() {
    @Test fun dateChangesWhileHomeStaysOpen() {
        val original = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("GMT-12:00"))
            val today = app.repository.today()
            runBlocking { app.repository.dao.add(Person(name = "Mum", paused = true, created = today.toEpochDay()), emptyList()) }
            ActivityScenario.launch(MainActivity::class.java).use {
                waitFor(hasText(dailyReflection(today)))
                TimeZone.setDefault(TimeZone.getTimeZone("GMT+14:00"))
                app.sendBroadcast(Intent(Intent.ACTION_TIMEZONE_CHANGED))
                val next = app.repository.today()
                check(next > today)
                waitFor(hasText(dailyReflection(next)))
            }
        } finally {
            TimeZone.setDefault(original)
        }
    }
}
