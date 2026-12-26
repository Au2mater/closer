package app.relate

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import app.relate.domain.*
import app.relate.ui.*
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.ZoneOffset

/** Renders each screen to app/build/screens and checks the main taps. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w384dp-h780dp-xhdpi")
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val today = LocalDate.of(2026, 12, 20)

    private fun state(id: Long, name: String, daysAgo: List<Long>, goal: Int = 14, counts: Counts = Counts.ANY, mode: GoalMode = GoalMode.MAX): PersonState {
        val p = Person(id = id, name = name, goalDays = goal, counts = counts, goalMode = mode, created = today.toEpochDay())
        val kinds = listOf(Triple(Kind.CALL, Channel.PHONE, Direction.OUT), Triple(Kind.TEXT, Channel.MESSENGER, Direction.IN),
            Triple(Kind.MEET, Channel.ANY, Direction.UNKNOWN), Triple(Kind.TEXT, Channel.SMS, Direction.OUT))
        val events = daysAgo.mapIndexed { i, d ->
            val (k, c, dir) = kinds[i % kinds.size]
            Event(id = id * 100 + i, personId = id, kind = k, channel = c, direction = dir, time = today.minusDays(d).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli(),
                source = if (k == Kind.MEET) "manual" else "x", sourceKey = "$i")
        }
        val w = Watched(p, listOf(identity(id, IdentityKind.PHONE, "12345678", Origin.CONTACTS), identity(id, IdentityKind.NAME, "Anne Marie", Origin.USER, Channel.MESSENGER)))
        return PersonState(w, events, status(p, events, today, ZoneOffset.UTC), ZoneOffset.UTC)
    }

    private val mum = state(1, "Mum", listOf(16, 23, 31, 40, 61))
    private val people = listOf(mum, state(2, "Jonas Berg", listOf(41), 30, Counts.VISITS), state(3, "Sofie", listOf(5, 12)),
        state(4, "Granddad", listOf(1), 7), state(5, "Emil Holm", listOf(0), 30), state(6, "Freja", emptyList()))
    private val senders = listOf(Sender(1, Channel.MESSENGER, "Anne Marie Jensen", "anne marie jensen", 0), Sender(2, Channel.WHATSAPP, "Kasper", "kasper", 0))

    private fun show(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        rule.setContent { RelateTheme(dark, content) }
        shot(name)
    }
    private fun shot(name: String) { rule.waitForIdle(); captureScreenRoboImage("build/screens/$name.png") }
    private fun home(people: List<PersonState>, ready: Boolean = true, open: (Long) -> Unit = {}): @Composable () -> Unit =
        { HomeContent(people, senders.size, ready, {}, open, {}, {}, {}) }

    @Test fun home() {
        var opened = 0L
        show("home", content = home(people) { opened = it })
        rule.onNodeWithText("Sofie").performClick()
        assertEquals(3L, opened)
    }
    @Test fun homeDark() = show("home-dark", true, home(people))
    @Test fun empty() = show("empty", content = home(emptyList(), ready = false))

    @Test fun person() {
        var logged: Pair<Kind, LocalDate>? = null
        var deleted: Event? = null
        show("person") { PersonContent(mum, { k, d -> logged = k to d }, { deleted = it }, {}, {}) }
        rule.onNodeWithText("Met up").performClick()
        rule.onNodeWithText("Delete").performClick()
        assertEquals(Kind.MEET, deleted?.kind)
        rule.onNodeWithContentDescription("Caught up").performClick()
        shot("log")
        rule.onNodeWithText("We met").performClick()
        assertEquals(Kind.MEET to today, logged)
    }

    @Test fun personDark() = show("person-dark", true) { PersonContent(mum, { _, _ -> }, {}, {}, {}) }
    @Test fun personInTouch() = show("person-in-touch") { PersonContent(state(1, "Mum", listOf(0, 16)), { _, _ -> }, {}, {}, {}) }

    @Test fun goal() {
        var saved: Person? = null
        show("goal-new") { GoalContent(state(6, "Freja", emptyList()), senders, true, { saved = it }, {}, {}, {}, {}) }
        rule.onNodeWithText("30").performClick()
        assertEquals(30, saved?.goalDays)
        rule.onNodeWithContentDescription("More days").performClick()
        assertEquals(31, saved?.goalDays)
    }
    @Test fun goalMore() {
        var saved: Person? = null
        show("goal") { GoalContent(mum, senders, false, { saved = it }, {}, {}, {}, {}) }
        rule.onNodeWithText("More options").performClick()
        shot("goal-more")
        rule.onNodeWithText("Average").performClick()
        assertEquals(GoalMode.AVERAGE, saved?.goalMode)
    }

    @Test fun setup() = show("setup") { SetupContent(SetupState(true, false, false), {}, {}) }
    @Test fun settings() = show("settings") { SettingsContent(18, {}, {}, {}, {}, {}) }
    @Test fun inbox() {
        var linked: Long? = null
        show("inbox") { InboxContent(senders, people, { _, id -> linked = id }, {}, {}) }
        rule.onNodeWithText("Kasper").performClick()
        rule.onNodeWithText("Sofie").performClick()
        assertEquals(3L, linked)
    }

    @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.5f)
    @Test fun personLargeText() = show("person-large") { PersonContent(mum, { _, _ -> }, {}, {}, {}) }
}
