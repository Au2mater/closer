package app.relate

import android.content.Intent
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import app.relate.domain.*
import app.relate.notify.EXTRA_PERSON
import app.relate.work.DailyCheck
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
    protected val app = ApplicationProvider.getApplicationContext<RelateApp>()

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
            eventually { WorkManager.getInstance(app).getWorkInfosForUniqueWork(DailyCheck.NAME).get().size == 1 }
        }
    }
}

@RunWith(RobolectricTestRunner::class)
class OpenedFromReminderTest : LaunchTest() {
    @Test fun reminderOpensThePersonAndLoggingWorks() {
        val dao = app.repository.dao
        val id = runBlocking { dao.add(Person(name = "Mum", created = app.repository.today().toEpochDay() - 30), emptyList()) }
        ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java).putExtra(EXTRA_PERSON, id)).use {
            waitFor(hasContentDescription("Caught up"))
            rule.onNodeWithContentDescription("Caught up").performClick()
            rule.onNodeWithText("We talked").performClick()
            waitFor(hasText("In touch today"))
            rule.onNodeWithText("Every 14 days").performClick()
            waitFor(hasText("Be in touch every"))
            rule.onNodeWithText("30").performClick()
            eventually { runBlocking { dao.person(id)!!.goalDays == 30 } }
        }
        assertEquals(Kind.CALL, runBlocking { dao.events(id).single().kind })
    }
}
