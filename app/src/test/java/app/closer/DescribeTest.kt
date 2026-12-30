package app.closer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import app.closer.domain.Channel
import app.closer.domain.Direction
import app.closer.domain.Event
import app.closer.domain.Kind
import app.closer.domain.Person
import app.closer.domain.PersonState
import app.closer.domain.Ring
import app.closer.domain.ring
import app.closer.domain.Watched
import app.closer.domain.status
import app.closer.ui.CloserTheme
import app.closer.ui.PersonContent
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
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

/** Apart from the other screens, because under Robolectric a dialog with a text field never comes to rest on a wider screen. */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w320dp-h640dp-xhdpi")
class DescribeTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val today = LocalDate.of(2026, 12, 20)
    private val mum = Person(id = 1, name = "Mum", created = today.toEpochDay() - 100)
    private fun shot(name: String) { rule.waitForIdle(); captureScreenRoboImage("build/screens/$name.png") }

    @Test fun somethingDoneCanBeDescribed() {
        var noted: Pair<Long, String>? = null; var deleted: Event? = null
        fun did(id: Long, daysAgo: Long, note: String?) = Event(id = id, personId = 1, kind = Kind.DO, channel = Channel.ANY, direction = Direction.UNKNOWN, note = note,
            time = today.minusDays(daysAgo).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli(), source = Event.MANUAL, sourceKey = "d$id")
        val events = listOf(did(91, 1, null), did(92, 5, "Helped with the move"), did(93, 9, "Soup"), did(94, 9, null))
        val s = PersonState(Watched(mum, emptyList()), events, status(mum, events, today, ZoneOffset.UTC), ZoneOffset.UTC)
        assertEquals(Ring.CLOSED, s.ring())
        rule.setContent { CloserTheme { PersonContent(s, {}, null, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, { _, _, _ -> }, { deleted = it }, {}, {}, onNote = { e, words -> noted = e.id to words }) } }
        shot("person-did")
        fun open(row: String) { rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(row)); rule.onNodeWithText(row).performClick() }
        open("You did something for them")
        rule.onNode(hasSetTextAction()).performTextReplacement("Brought dinner")
        shot("describe")
        rule.onNodeWithText("Save").performClick()
        assertEquals(91L to "Brought dinner", noted)
        open("Helped with the move")
        shot("describe-again")
        rule.onNodeWithText("Delete").performClick()
        // Asked first, as for any other entry.
        assertEquals(null, deleted)
        rule.onNodeWithText("Delete this entry?").assertExists()
        rule.onNodeWithText("Delete").performClick()
        assertEquals(92L, deleted?.id)
        // Two on one day: the one with words says what the day was, and each can be opened.
        open("Soup")
        shot("day-did")
        rule.onAllNodes(hasText("You did something for them") and hasAnyAncestor(isDialog()))[0].performClick()
        rule.onNodeWithText("Save").performClick()
        assertEquals(94L to "", noted)
    }
}
