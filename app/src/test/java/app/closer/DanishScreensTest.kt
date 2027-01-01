package app.closer

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.closer.domain.*
import app.closer.ui.*
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.ZoneOffset

/** The main screens on a Danish phone, where words are longer. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "da-rDK-w360dp-h780dp-xhdpi")
class DanishScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val today = LocalDate.of(2026, 12, 20)
    private fun state(id: Long, name: String, vararg did: Pair<Long, Kind>, change: Person.() -> Person = { this }): PersonState {
        val p = Person(id = id, name = name, created = today.toEpochDay() - 200).change()
        val events = did.map { (ago, kind) -> Event(id = id * 1000 + ago, personId = id, kind = kind, channel = Channel.PHONE, direction = Direction.IN, source = Event.MANUAL, sourceKey = "$id-$ago",
            time = today.minusDays(ago).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()) }
        return PersonState(Watched(p, listOf(identity(id, IdentityKind.PHONE, "12345678", Origin.CONTACTS))), events, status(p, events, today, ZoneOffset.UTC), ZoneOffset.UTC)
    }
    private val emil = state(1, "Emil Holm", 16L to Kind.CALL, 30L to Kind.MEET, 44L to Kind.TEXT, 130L to Kind.DO)
    private fun show(name: String, content: @Composable () -> Unit) { rule.setContent { CloserTheme(false, content) }; shot(name) }
    private fun shot(name: String) { rule.waitForIdle(); captureScreenRoboImage("build/screens/da-$name.png") }
    private fun sees(vararg texts: String) = texts.forEach { rule.onNodeWithText(it).assertExists() }

    @Test fun home() {
        val people = listOf(emil, state(2, "Sofie", 2L to Kind.CALL), state(3, "Morfar", 1L to Kind.CALL) { copy(paused = true) })
        show("home") { HomeContent(people, card(chooseStage(Stage(), people), people), true, true, {}, {}, {}, {}, false, {}) }
        sees("Vil du sige hej til Emil Holm?", "Ring", "Ikke i dag")
        rule.onNode(hasContentDescription("Morfar, På pause")).assertExists()
    }
    @Test fun quiet() {
        val people = listOf(state(2, "Sofie", 2L to Kind.CALL))
        show("home-quiet") { HomeContent(people, card(chooseStage(Stage(), people), people), true, true, {}, {}, {}, {}, false, {}) }
        sees("Du talte med Sofie i fredags")
    }
    @Test fun empty() {
        show("home-empty") { HomeContent(emptyList(), Card.Quiet, false, false, {}, {}, {}, {}, false, {}) }
        sees("Kom i gang")
    }
    @Test fun person() {
        show("person") { PersonContent(emil, {}, null, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, { _, _, _ -> }, {}, {}, {}) }
        sees("For 16 dage siden", "Hver anden uge", "Emil ringede")
        rule.onNode(hasContentDescription("Notér noget")).performClick()
        shot("person-note")
        sees("Jeg gjorde noget for Emil", "Vi sås", "Vi talte sammen", "Jeg skrev", "Fra kalenderen")
    }
    @Test fun goal() {
        show("goal") { GoalContent(emil, emptyList(), emptyList(), false, GoalActions(), "DK") }
        rule.onNodeWithText("Flere indstillinger").performScrollTo().performClick()
        rule.onNodeWithText("Fjern Emil Holm").performScrollTo()
        shot("goal-more")
        sees("Tilføj en fødselsdag", "Gemmes på kontakten")
        sees("Hvad tæller med", "Alt", "Opkald", "At ses")
    }
    @Test fun settings() {
        show("settings") { SettingsContent(18, {}, {}, {}, {}, {}) }
        rule.onNodeWithText("Privatlivspolitik").performClick()
        shot("privacy")
        rule.onNodeWithText("Closer hjælper dig", substring = true).assertExists()
    }
    @Test fun access() {
        show("access") { SetupContent(SetupState(phone = false, chats = false, battery = false, beeper = false), emptySet(), true, { _, _, _ -> }, {}, {}, {}) }
        rule.onNodeWithText("Opkald og sms’er").performClick()
        shot("access-why")
        sees("Vil du give adgang til opkald og sms’er?", "Fortsæt")
    }
    @Test fun holidays() {
        show("holidays") { HolidaysContent(listOf(emil), today, "DK", {}, {}) }
        sees("Højtider", "Jul", "24. december")
    }
}
