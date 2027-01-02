package app.closer

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import app.closer.domain.*
import app.closer.ui.*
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
                source = if (k == Kind.MEET) "manual" else "x", sourceKey = "$id-$i")
        }
        val w = Watched(p, listOf(identity(id, IdentityKind.PHONE, "12345678", Origin.CONTACTS), identity(id, IdentityKind.NAME, "Anne Marie", Origin.USER, Channel.MESSENGER)))
        return PersonState(w, events, status(p, events, today, ZoneOffset.UTC), ZoneOffset.UTC)
    }

    private val mum = state(1, "Mum", listOf(16, 23, 31, 40, 61))
    private val people = listOf(mum, state(2, "Jonas Berg", listOf(41), 30, Counts.VISITS), state(3, "Sofie", listOf(5, 12)),
        state(4, "Granddad", listOf(1), 7), state(5, "Emil Holm", listOf(0), 30), state(6, "Freja", emptyList()))
    private val senders = listOf(Sender(1, Channel.MESSENGER, "Anne Marie Jensen", "anne marie jensen", 0), Sender(2, Channel.WHATSAPP, "Kasper", "kasper", 0))

    private fun show(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        rule.setContent { CloserTheme(dark, content) }
        shot(name)
    }
    private fun shot(name: String) { rule.waitForIdle(); captureScreenRoboImage("build/screens/$name.png") }
    private fun home(people: List<PersonState>, ready: Boolean = true, canAdd: Boolean = ready, open: (Long) -> Unit = {}): @Composable () -> Unit =
        { HomeContent(people, card(chooseStage(Stage(), people), people), ready, canAdd, {}, open, {}, {}, false, {}) }

    @Composable
    private fun page(state: PersonState, onLog: (Kind, LocalDate, List<Long>) -> Unit = { _, _, _ -> }, onDelete: (Event) -> Unit = {}, onGoal: () -> Unit = {}, onBack: () -> Unit = {},
        warmUp: Person? = null, onOpen: (Long) -> Unit = {}, onPause: (Boolean) -> Unit = {}, onRelax: () -> Unit = {}, onAnswer: (Plan, List<Long>?, Kind) -> Unit = { _, _, _ -> }, onNotThem: (Plan) -> Unit = {},
        onStay: () -> Unit = {}, onAfar: () -> Unit = {}) =
        PersonContent(state, {}, warmUp, onOpen, onPause, onRelax, onAnswer, onNotThem, {}, {}, onLog, onDelete, onGoal, onBack, onStay = onStay, onAfar = onAfar)

    private fun PersonState.with(change: Person.() -> Person): PersonState = watched.person.change().let { p ->
        copy(watched = watched.copy(person = p), events = visible(p, events, zone), status = status(p, events, today, zone)) }
    private fun texted(id: Long, name: String, daysAgo: Long, goal: Int = 14, source: String = Event.SMS) = state(id, name, emptyList(), goal).let { s ->
        val e = Event(id = id * 100, personId = id, kind = Kind.TEXT, channel = Channel.SMS, direction = Direction.IN, source = source, sourceKey = "t",
            time = today.minusDays(daysAgo).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli())
        s.copy(events = listOf(e), status = status(s.person, listOf(e), today, s.zone)) }

    @Test fun homeHints() {
        show("home-hints", content = home(listOf(texted(1, "Mum", 16), state(2, "Jonas Berg", listOf(120)), texted(3, "Sofie", 2),
            texted(4, "Emil Holm", 3, source = Event.NOTIFICATION), state(5, "Granddad", listOf(40)).with { copy(paused = true) }, state(6, "Anna", listOf(4)).with { copy(everydaySince = 1) })))
        rule.onNodeWithText("Say hello to Mum?").assertExists()
        rule.onNodeWithText("They wrote last").assertExists()
        rule.onNodeWithContentDescription("Sofie, They wrote last, In touch").assertExists()
        rule.onNodeWithContentDescription("Granddad, Paused").assertExists()
    }
    @Test fun personLongSilence() {
        var opened = 0L
        show("person-warm-up") { page(state(2, "Jonas Berg", listOf(120, 160)), warmUp = people[2].person, onOpen = { opened = it }) }
        rule.onNodeWithText("Last in touch in August").assertExists()
        rule.onNodeWithText("Go to Sofie").performClick()
        assertEquals(3L, opened)
    }
    @Test fun personRemindersRanOut() {
        var relaxed = false
        show("person-relax") { page(mum.with { copy(reminders = 2, lastNotified = today.toEpochDay() - 1) }, onRelax = { relaxed = true }) }
        rule.onNodeWithText("Is every other week too often?").assertExists()
        rule.onNodeWithText("Try every month").performClick()
        assertEquals(true, relaxed)
    }
    @Test fun personPaused() {
        var paused: Boolean? = null
        show("person-paused") { page(mum.with { copy(paused = true) }, onPause = { paused = it }) }
        rule.onNodeWithText("Resume").performClick()
        assertEquals(false, paused)
    }
    @Test fun personTheyWrote() {
        var paused: Boolean? = null
        show("person-they-wrote") { page(texted(1, "Mum", 3), onPause = { paused = it }) }
        rule.onNodeWithText("They wrote 3 days ago").assertExists()
        rule.onNodeWithContentDescription("Pause").performClick()
        assertEquals(true, paused)
    }

    @Test fun home() {
        var opened = 0L
        show("home", content = home(people) { opened = it })
        // Days are a prompt, not a measure.
        rule.onAllNodes(androidx.compose.ui.test.hasText("days", substring = true)).assertCountEquals(0)
        rule.onNodeWithContentDescription("Sofie", substring = true).performClick()
        assertEquals(3L, opened)
    }
    @Test fun homeIsQuietOnceTheRemindersAre() {
        val day = today.toEpochDay()
        show("home-resting", content = home(listOf(mum.with { copy(reminders = 2, lastNotified = day - 1) },
            state(2, "Jonas Berg", listOf(41), 30).with { copy(snoozeUntil = day + 2, lastNotified = day - 1, reminders = 1) },
            texted(3, "Sofie", 16).with { copy(reminders = 2, lastNotified = day - 1) }, state(4, "Freja", emptyList()).with { copy(created = day - 400) })))
        rule.onNodeWithText("Say hello to Freja?").assertExists()
        rule.onNodeWithText("You ", substring = true).assertDoesNotExist()
        rule.onNodeWithContentDescription("Sofie, They wrote last, Reminder set aside").assertExists()
    }
    @Test fun homeAllQuiet() {
        show("home-quiet", content = home(listOf(state(1, "Mum", listOf(1)), state(3, "Sofie", listOf(2)))))
        rule.onNodeWithText("You talked with Mum yesterday").assertExists()
        rule.onNodeWithText("Not today").assertDoesNotExist()
    }
    /** Something true, or only the sky. */
    private fun saysNothing(name: String, dark: Boolean) {
        show(name, dark, home(listOf(state(1, "Mum", listOf(8)), state(2, "Jonas Berg", listOf(9)), texted(3, "Sofie", 1))))
        rule.onNodeWithContentDescription("All quiet today").assertExists()
        rule.onNodeWithText("You ", substring = true).assertDoesNotExist()
    }
    @Test fun homeSaysNothing() = saysNothing("home-silent", false)
    @Test fun homeSaysNothingDark() = saysNothing("home-silent-dark", true)
    @Test fun homeTellsOfAPlan() {
        show("home-quiet-plan", content = home(listOf(state(1, "Mum", listOf(5)).copy(plans = listOf(plan("Dinner with Mum", 3, 1))), state(3, "Sofie", listOf(9)))))
        rule.onNodeWithText("Dinner with Mum on Wednesday").assertExists()
    }
    private val names = listOf("Mum", "Jonas Berg", "Sofie", "Granddad", "Emil Holm", "Freja", "Anna Kristine Lund", "Kasper", "Ida", "Noah", "Clara", "Oscar", "Alma", "Viggo", "Karla", "Malthe", "Ella")
    private fun some(count: Int) = names.take(count).mapIndexed { i, name -> state(i + 1L, name, listOf(1)) }
    private fun boundsOf(name: String) = rule.onNodeWithContentDescription(name, substring = true).fetchSemanticsNode().boundsInRoot
    @Test fun homeSuitsAnyNumberOfPeople() {
        var people by mutableStateOf(some(1))
        rule.setContent { CloserTheme { HomeContent(people, card(chooseStage(Stage(), people), people), true, true, {}, {}, {}, {}, false, {}) } }
        val middle = rule.onRoot().fetchSemanticsNode().boundsInRoot.center.x
        for (count in listOf(1, 2, 3, 4, 5, 7, 9, 10, 17)) {
            people = some(count)
            shot("home-quiet-$count")
            // Whoever is last, alone or not, is part of a row around the middle.
            val row = names.take(count).filter { count < 10 }.map { boundsOf(it) }.groupBy { it.top }.values
            row.forEach { assertEquals(middle, (it.minOf { b -> b.left } + it.maxOf { b -> b.right }) / 2, 2f) }
        }
    }
    /** From a few stars to a full sky, which looks the same with two people as with sixteen. */
    private fun skies(dark: Boolean) {
        // Kept up all along, or not for long.
        fun kept(id: Int, ago: Long) = steady(id.toLong(), names[id - 1], ago, 14, Kind.CALL to if (ago > 14) 400 else 13).with { copy(created = today.toEpochDay() - 400) }
        var people by mutableStateOf(listOf(kept(1, 1), kept(2, 1)))
        rule.setContent { CloserTheme(dark) { androidx.compose.runtime.key(people) { home(people)() } } }
        val name = if (dark) "sky-dark" else "sky"
        shot("$name-quiet-2")
        people = List(16) { kept(it + 1, 1) }
        shot("$name-quiet-16")
        for (kept in listOf(0, 3, 5)) { people = List(6) { kept(it + 1, if (it < kept) 1 else 120) }; shot("$name-invited-$kept") }
    }
    @Test fun homeSky() = skies(false)
    @Test fun homeSkyDark() = skies(true)
    @Test fun homeInvitesWithFewPeople() {
        var people by mutableStateOf(listOf(mum))
        rule.setContent { CloserTheme { HomeContent(people, card(chooseStage(Stage(), people), people), true, true, {}, {}, {}, {}, false, {}) } }
        for (count in 1..5) {
            people = listOf(mum) + some(count).drop(1)
            shot("home-invited-$count")
            rule.onNodeWithText("Say hello to Mum?").assertIsDisplayed()
            rule.onNodeWithText("Not today").assertIsDisplayed()
        }
    }
    @Test @Config(qualifiers = "w740dp-h360dp-land") fun homeSidewaysWithOne() {
        show("home-sideways-1", content = home(some(1)))
        rule.onNodeWithContentDescription("Mum", substring = true).assertIsDisplayed()
    }
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 1.5f) fun homeSmallWithLargeText() = show("home-small-large-text", content = home(some(3)))
    @Test fun photosAreAsLargeAsTheFaceNeeds() {
        fun jpeg(size: Int) = java.io.ByteArrayOutputStream().also { android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        assertEquals(180, photo(jpeg(720), 146)!!.width)
        assertEquals(720, photo(jpeg(720), 383)!!.width)
        assertEquals(96, photo(jpeg(96), 383)!!.width)
        assertEquals(null, photo(ByteArray(0), 146))
    }
    @Test fun theLastRowsShare() {
        fun sizes(count: Int, columns: Int) = rows((1..count).toList(), columns).also { assertEquals((1..count).toList(), it.flatten()) }.map { it.size }
        assertEquals(listOf(4, 4, 4, 3, 2), sizes(17, 4))
        assertEquals(listOf(4, 4, 4, 4), sizes(16, 4))
        assertEquals(listOf(3, 2, 2), sizes(7, 3))
        assertEquals(listOf(2, 1), sizes(3, 2))
        assertEquals(listOf(3), sizes(3, 4))
        assertEquals(listOf(1, 1), sizes(2, 1))
        assertEquals(emptyList<Int>(), sizes(0, 4))
    }
    @Test fun quietHeaderFollowsTheHomeDate() {
        val person = state(1, "Mum", listOf(1))
        var day by mutableStateOf(today)
        rule.setContent {
            CloserTheme { home(listOf(person.copy(status = person.status.copy(today = day))))() }
        }
        rule.onNodeWithText("You talked with Mum yesterday").assertIsDisplayed()
        rule.runOnIdle { day = today.plusDays(1) }
        rule.onNodeWithText("You talked with Mum on Saturday").assertIsDisplayed()
        rule.onNodeWithText("You talked with Mum yesterday").assertDoesNotExist()
    }
    @Test fun pullingTheHeaderKeepsPeopleInPlace() {
        var updates = 0
        val quiet = listOf(state(1, "Mum", listOf(1)), state(3, "Sofie", listOf(2)))
        rule.setContent { CloserTheme { HomeContent(quiet, Card.Quiet, true, true, {}, {}, {}, {}, false, { updates++ }) } }
        val mum = rule.onNodeWithContentDescription("Mum", substring = true)
        val before = mum.fetchSemanticsNode().boundsInRoot
        rule.onRoot().performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(0f, 420f), 100) }
        shot("home-pulling")
        assertEquals(before, mum.fetchSemanticsNode().boundsInRoot)
        assertEquals(0, updates)
        rule.onRoot().performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(1, updates)
    }

    @Test fun theRingClosesOnceAfterAHello() {
        var closed: Long? = null
        rule.mainClock.autoAdvance = false
        rule.setContent { CloserTheme { HomeContent(people, Card.Closing(state(1, "Mum", listOf(0))), true, true, {}, {}, {}, {}, false, {}, HomeActions(closed = { closed = it })) } }
        rule.mainClock.advanceTimeBy(700)
        captureScreenRoboImage("build/screens/home-closing.png")
        assertEquals(null, closed)
        rule.mainClock.advanceTimeBy(1200)
        captureScreenRoboImage("build/screens/home-closed.png")
        rule.mainClock.advanceTimeBy(1500)
        assertEquals(1L, closed)
    }
    @Test fun personNothingSeenYet() {
        show("person-new") { page(state(6, "Freja", emptyList(), counts = Counts.VISITS)) }
        rule.onNodeWithText("Nothing noted yet").assertExists()
    }
    @Test fun profileAnnouncesAnOpenRingEvenWithoutRecordedContact() {
        val freja = state(6, "Freja", emptyList()).with { copy(created = today.minusDays(14).toEpochDay()) }
        rule.setContent { CloserTheme { page(freja) } }
        rule.onNode(hasStateDescription("Time to say hello")).assertExists()
    }
    @Test fun personJustAdded() {
        var wrote = false
        rule.setContent { CloserTheme { PersonContent(state(6, "Freja", emptyList()), { wrote = true }, null, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, { _, _, _ -> }, {}, {}, {}) } }
        shot("person-just-added")
        rule.onNodeWithContentDescription("Message").performClick()
        assertEquals(true, wrote)
    }
    @Test fun personLongSilenceIsOneLine() {
        show("person-silence") { page(state(2, "Jonas Berg", listOf(120, 160))) }
        rule.onNodeWithText("September to December 2026 · Nothing noted").assertExists()
    }
    @Test fun homeStaysAtTheTopWhenTheOrderChanges() {
        val many = (1L..20).map { state(it, "Person $it", listOf(20)) }
        var shown by mutableStateOf(many)
        rule.setContent { CloserTheme { home(shown)() } }
        rule.onNodeWithContentDescription("Person 2", substring = true).assertIsDisplayed()
        shown = many.drop(1) + many.first()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Person 3", substring = true).assertIsDisplayed()
    }
    @Test fun setupPartlyAllowedCanBeTurnedOff() {
        var used: Access? = null
        show("setup-partly") { SetupContent(SetupState(true, true, true, partly = true), emptySet(), true, { a, _, _ -> used = a }, {}, {}, {}) }
        rule.onNodeWithText("Allow the rest").assertExists()
        rule.onNodeWithText("Calls and texts").performClick()
        rule.onNodeWithText("Turn off").performClick()
        assertEquals(Access.PHONE, used)
        assertEquals(true, SetupState(false, false, true).essentialsDone(setOf(Access.PHONE, Access.CHATS)))
    }
    private fun dated(states: List<PersonState>) = withOccasions(states, mapOf(3L to listOf(YearlyDate("Birthday", java.time.MonthDay.from(today))),
        5L to listOf(YearlyDate("Birthday", java.time.MonthDay.from(today.plusDays(4))), YearlyDate("Moved in together", java.time.MonthDay.from(today.plusDays(90)), named = true))), today).sortedWith(byName)
    @Test fun homeBirthdays() = show("home-birthdays", content = home(dated(people)))
    @Test fun homeBirthdaysGroup() {
        val group = Watched(Person(id = 50, name = "", isGroup = true, created = today.toEpochDay()), emptyList())
        val all = states(people.map { it.watched } + group, listOf(Membership(50, 3, 0), Membership(50, 5, 0)), people.flatMap { it.events }, today, ZoneOffset.UTC)
        show("home-birthdays-group", content = home(dated(all).filter { it.listed }))
        rule.onNodeWithText("It's Sofie's birthday").assertExists()
        // Not whoever of the two was in touch last.
        rule.onNodeWithText("Message").assertExists()
        rule.onNodeWithText("Message Emil").assertDoesNotExist()
    }
    @Test @Config(qualifiers = "w740dp-h360dp-land") fun homeSideways() {
        show("home-sideways", content = home(people))
        rule.onNodeWithText("Message").assertIsDisplayed()
    }
    @Test fun homeScrolled() {
        show("home-many", content = home((1L..60).map { state(it, "Person $it", listOf(20)) }))
        rule.onNodeWithContentDescription("Person 30", substring = true).assertDoesNotExist()
        rule.onNode(androidx.compose.ui.test.hasScrollToIndexAction()).performTouchInput { swipeUp() }
        shot("home-scrolled")
    }
    @Test fun personBirthday() = show("person-birthday") { page(dated(people).first { it.person.id == 5L }) }
    @Test fun goalBirthday() {
        val saved = goalScreen("goal-birthday", dated(people).first { it.person.id == 5L }, true)
        rule.onNodeWithText("Birthday reminder").performScrollTo().performClick()
        assertEquals(false, saved().remindDates)
        shot("goal-birthday-off")
    }
    @Test fun aSecondBirthdayIsNotHidden() {
        val days = listOf(4L, 30L).map { java.time.MonthDay.from(today.plusDays(it)) }
        goalScreen("goal-two-birthdays", withOccasions(listOf(people.first { it.person.id == 5L }), mapOf(5L to days.map { YearlyDate(BIRTHDAY, it) }), today).single(), true)
        rule.onNodeWithText(app.closer.domain.dayAndMonth(days[0])).assertExists()
        rule.onNodeWithText("Birthday ${app.closer.domain.dayAndMonth(days[1])}").assertExists()
    }
    @Test fun aBirthdayIsAddedForAnyone() {
        var now by mutableStateOf(people.first { it.person.id == 5L })
        show("goal-no-birthday") { GoalContent(now, senders, people.drop(1), true, GoalActions(birthday = { p, d -> now = withOccasions(listOf(now), mapOf(p.id to listOf(YearlyDate(BIRTHDAY, d))), today).single() })) }
        // Nothing to remind of yet.
        rule.onNodeWithText("Birthday reminder").assertDoesNotExist()
        rule.onNodeWithText("Add a birthday").performScrollTo().performClick()
        shot("goal-birthday-wheels")
        rule.onNodeWithText("Save").performClick()
        rule.onNodeWithText("Add a birthday").assertDoesNotExist()
        rule.onNodeWithText("Birthday").assertExists()
        rule.onNodeWithText("Birthday reminder").performScrollTo().assertIsDisplayed()
        shot("goal-birthday-added")
    }
    @Test fun homeHoliday() {
        var skipped: Long? = null
        val christmas = LocalDate.of(2026, 12, 25)
        val all = withOccasions(people.map { s -> s.copy(status = s.status.copy(today = christmas)).let { it.copy(watched = it.watched.copy(person = it.person.greetOn(Holiday.CHRISTMAS, it.person.id in 1L..3L))) } }, emptyMap(), christmas).sortedWith(byName)
        show("home-holiday") { HomeContent(all, card(Stage(), all), true, true, {}, {}, {}, {}, false, {}, HomeActions(skip = { _, id -> skipped = id })) }
        rule.onNodeWithText("It's Christmas. Say hello to Jonas Berg?").assertExists()
        // Also for someone whose goal is to meet.
        rule.onNodeWithText("Message").assertExists()
        rule.onNodeWithText("Plan").assertDoesNotExist()
        rule.onNodeWithText("Not today").performClick()
        assertEquals(2L, skipped)
    }
    @Test fun goalHolidays() {
        val saved = goalScreen("goal-holidays", mum, false)
        rule.onNodeWithText("None").performScrollTo().performClick()
        rule.onNodeWithText("Christmas").performClick(); rule.onNodeWithText("Eid al-Fitr").performScrollTo().performClick()
        shot("holidays")
        rule.onNodeWithText("Done").performClick()
        assertEquals(setOf(Holiday.CHRISTMAS, Holiday.EID_AL_FITR), saved().greetedOn)
        rule.onNodeWithText("Christmas, Eid al-Fitr").assertExists()
    }
    @Test fun holidaysFromTheSettings() {
        var opened: Holiday? = null
        show("settings-holidays") { HolidaysContent(people.map { p -> p.with { greetOn(Holiday.CHRISTMAS, p.person.id < 5) } }, today, "DK", { opened = it }, {}) }
        rule.onNodeWithText("Mum, Jonas, Sofie & 1 more").assertDoesNotExist()
        rule.onNodeWithText("Mum, Jonas Berg & 2 more").assertExists()
        rule.onNodeWithText("Christmas").performClick()
        assertEquals(Holiday.CHRISTMAS, opened)
    }
    @Test fun holidayForManyAtOnce() {
        var all by mutableStateOf(states(people.map { it.watched }.map { w -> if (w.person.id == 3L) w.copy(person = w.person.greetOn(Holiday.CHRISTMAS, true)) else w } +
            Watched(Person(id = 50, name = "", isGroup = true, created = 0), emptyList()), listOf(Membership(50, 3, 0), Membership(50, 5, 0)), emptyList(), today, ZoneOffset.UTC).sortedWith(byName))
        var holiday by mutableStateOf(Holiday.CHRISTMAS)
        fun chosen() = all.filter { holiday in it.person.greetedOn }.map { it.person.id }.toSet()
        show("holiday") { HolidayContent(holiday, all, { id, on -> all = all.map { if (it.person.id == id) it.with { greetOn(holiday, on) } else it } }, {}) }
        // Emil comes with Sofie; she was also chosen alone, and stays in reach after a slip.
        rule.onNodeWithText("Emil Holm").assertDoesNotExist()
        for (name in listOf("Mum", "Emil Holm & Sofie", "Sofie")) rule.onNodeWithText(name).performClick()
        assertEquals(setOf(1L, 50L), chosen())
        rule.onNodeWithText("Sofie").performClick()
        assertEquals(setOf(1L, 3L, 50L), chosen())
        // About one of them, so not for both.
        holiday = Holiday.MOTHERS_DAY
        rule.onNodeWithText("Emil Holm & Sofie").assertDoesNotExist()
        rule.onNodeWithText("Emil Holm").performClick()
        assertEquals(setOf(5L), chosen())
    }
    @Test fun goalHolidaysForSomeoneNew() {
        var now by mutableStateOf(state(6, "Freja", emptyList()))
        show("goal-new-holidays") { GoalContent(now, senders, emptyList(), true, GoalActions(edit = { change -> now = now.with(change) }), "DK", listOf(Holiday.CHRISTMAS, Holiday.NEW_YEAR)) }
        rule.onNodeWithText("Christmas").performScrollTo().performClick()
        assertEquals(setOf(Holiday.CHRISTMAS), now.person.greetedOn)
        shot("goal-new-holidays-picked")
        rule.onNodeWithText("More").performScrollTo().performClick()
        rule.onNodeWithText("24 Dec").assertExists()
    }
    @Test fun personHoliday() {
        var now by mutableStateOf(withOccasions(listOf(mum.with { greetOn(Holiday.CHRISTMAS, true).greetOn(Holiday.EASTER, true) }), emptyMap(), today, "DK").single())
        show("person-holiday") { PersonContent(now, {}, null, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, "DK", { change -> now = now.with(change) }) }
        rule.onNodeWithText("Easter").assertDoesNotExist()
        rule.onNodeWithText("Christmas").performClick()
        rule.onNodeWithText("Easter").performClick()
        assertEquals(setOf(Holiday.CHRISTMAS), now.person.greetedOn)
    }
    @Test fun homePulledDown() {
        var updating by mutableStateOf(false)
        rule.setContent { CloserTheme { HomeContent(people, Card.Quiet, true, true, {}, {}, {}, {}, updating, { updating = true }) } }
        rule.onNodeWithContentDescription("Mum", substring = true).performTouchInput { swipeDown(startY = 0f, endY = 700f) }
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(500)
        captureScreenRoboImage("build/screens/home-updating.png")
        assertEquals(true, updating)
        updating = false
        rule.mainClock.autoAdvance = true
        shot("home-updated")
    }
    @Test fun homeDark() = show("home-dark", true, home(people))
    @Test fun empty() = show("empty", content = home(emptyList(), ready = false))

    @Test fun contactsAloneAreEnoughToBegin() {
        show("empty-contacts-only", content = home(emptyList(), ready = false, canAdd = true))
        rule.onNodeWithText("Add person").assertExists()
    }

    @Test fun person() {
        var logged: Pair<Kind, LocalDate>? = null
        var deleted: Event? = null
        show("person") { page(mum, { k, d, _ -> logged = k to d }, { deleted = it }, {}, {}) }
        rule.onNodeWithText("Met up").performClick()
        rule.onNodeWithText("Delete").performClick()
        assertEquals(Kind.MEET, deleted?.kind)
        rule.onNodeWithContentDescription("Note something").performClick()
        shot("log")
        val choices = listOf("I did something for them", "We met", "We talked", "I wrote")
        val tops = choices.map { rule.onNodeWithText(it).fetchSemanticsNode().boundsInRoot.top }
        org.junit.Assert.assertTrue(tops.zipWithNext().all { (a, b) -> a < b })
        rule.onNodeWithText("We met").performClick()
        assertEquals(Kind.MEET to today, logged)
    }

    @Test fun personHistory() {
        var deleted: Event? = null
        // In turn a call, a message from them, a meeting and a message to them.
        show("person-history") { page(state(1, "Mum", listOf(2, 2, 2, 9, 15, 15, 100, 100, 130, 500)), onDelete = { deleted = it }) }
        rule.onNodeWithText("Messenger").assertDoesNotExist()
        rule.onAllNodes(androidx.compose.ui.test.hasText("Met up"))[0].performClick()
        shot("day")
        rule.onNodeWithText("Messenger").assertExists()
        rule.onNodeWithContentDescription("Delete Met up").performClick()
        rule.onNodeWithText("Delete").performClick()
        assertEquals(Kind.MEET, deleted?.kind)
    }

    /** The name in the bar, which takes you back up. */
    private fun inBar(name: String) = rule.onNode(hasText(name) and hasClickAction())
    private fun scroll(dp: Int) { rule.onNode(hasScrollToIndexAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, dp * 2f) }; rule.waitForIdle() }

    @Test fun nameStaysInTheBarOnceScrolledPast() {
        show("person-top") { page(state(1, "Emil Holm", (2L..350 step 16).toList())) }
        inBar("Emil Holm").assertDoesNotExist()
        // The name is still on the page, and is not said twice.
        scroll(100)
        inBar("Emil Holm").assertDoesNotExist()
        rule.onNodeWithText("Emil Holm").assertIsDisplayed()
        scroll(200)
        inBar("Emil Holm").assertIsDisplayed()
        scroll(600)
        shot("person-scrolled")
        inBar("Emil Holm").performClick()
        rule.waitForIdle()
        inBar("Emil Holm").assertDoesNotExist()
        rule.onNodeWithText("Emil Holm").assertIsDisplayed()
    }
    @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 2f)
    @Test fun longNameLeavesRoomInTheBar() {
        val name = "Christoffer Mikkelsen-Andersen & Anne Marie"
        show("person-top-large") { page(state(1, name, (2L..350 step 16).toList())) }
        scroll(1500)
        shot("person-scrolled-large")
        inBar(name).assertIsDisplayed()
        rule.onNodeWithContentDescription("Pause").assertIsDisplayed()
        rule.onNodeWithContentDescription("Edit").assertIsDisplayed()
    }

    /** Someone you do everything with, and someone you only write with. */
    private fun dots(name: String, dark: Boolean, vararg every: Pair<Kind, Int>) {
        val s = steady(1, "Mum", 5, 14, *every)
        rule.setContent { CloserTheme(dark) { page(s.copy(events = s.events.map { if (it.kind == Kind.TEXT) it.copy(channel = Channel.SMS) else it })) } }
        rule.onNode(androidx.compose.ui.test.hasScrollToIndexAction()).performTouchInput { swipeUp(durationMillis = 2000) }
        shot(name)
    }
    @Test fun personDots() = dots("person-dots", false, Kind.DO to 55, Kind.MEET to 40, Kind.CALL to 17, Kind.TEXT to 7)
    @Test fun personDotsDark() = dots("person-dots-dark", true, Kind.DO to 55, Kind.MEET to 40, Kind.CALL to 17, Kind.TEXT to 7)
    @Test fun personDotsWriting() = dots("person-dots-writing", true, Kind.TEXT to 9)
    @Test fun caughtUpGoesBackAYearAtMost() {
        val logged = mutableListOf<LocalDate>()
        rule.setContent { CloserTheme { page(mum, { _, d, _ -> logged += d }) } }
        fun log(typed: String) {
            rule.onNodeWithContentDescription("Note something").performClick()
            rule.onNodeWithText("Today ▾").performClick()
            rule.onNodeWithContentDescription("Switch to text input mode").performClick()
            rule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextReplacement(typed)
            rule.onNodeWithText("OK").performClick()
            rule.onNodeWithText("We met").performClick()
        }
        log("12202025"); log("12192025")
        // A day further back is not taken, so it stays at today.
        assertEquals(listOf(LocalDate.of(2025, 12, 20), today), logged)
    }

    @Test fun personDark() = show("person-dark", true) { page(mum) }
    @Test fun personInTouch() = show("person-in-touch") { page(state(1, "Mum", listOf(0, 16))) }

    /** The goal screen on top of a stored person, as in the app. */
    private fun goalScreen(name: String, start: PersonState, isNew: Boolean): () -> Person {
        var now by mutableStateOf(start)
        show(name) { GoalContent(now, senders, people.drop(1), isNew, GoalActions(edit = { change -> now = now.with(change) },
            everyday = { on -> now = now.with { copy(everydaySince = if (on) today.toEpochDay() - 9 else null) } }, together = { n -> now = now.with { copy(togetherDays = n) } })) }
        return { now.person }
    }
    @Test fun goal() {
        val saved = goalScreen("goal-new", state(6, "Freja", emptyList()), true)
        rule.onNodeWithText("Monthly").performClick()
        assertEquals(30, saved().goalDays)
        shot("goal-new-picked")
        rule.onNodeWithText("Remove Freja").assertDoesNotExist()
        rule.onNodeWithText("More options").performScrollTo().performClick()
        rule.onNodeWithContentDescription("More days").performScrollTo().performClick()
        rule.onNodeWithText("Every 31 days").assertExists()
        assertEquals(31, saved().goalDays)
    }
    @Test fun goalMore() {
        val saved = goalScreen("goal", mum.with { copy(snoozeUntil = 5, reminders = 2) }, false)
        rule.onNodeWithText("More options").performClick()
        shot("goal-more")
        rule.onNodeWithText("Count messages I receive").performScrollTo().performClick()
        assertEquals(null, saved().snoozeUntil)
        rule.onNodeWithText("Remind me to be in touch").performScrollTo().performClick()
        assertEquals(GoalMode.NONE, saved().goalMode)
        shot("goal-no-reminders")
        rule.onNodeWithText("Remind me to be in touch").performScrollTo().performClick()
        assertEquals(GoalMode.MAX, saved().goalMode)
        assertEquals(0, saved().reminders)
    }

    @Test fun goalEveryday() {
        val saved = goalScreen("goal-with-everyday", mum, false)
        rule.onNodeWithText("See every day").performClick()
        rule.onNodeWithText("Remind me to make time").performClick()
        shot("goal-everyday")
        assertEquals(30, saved().togetherDays)
        rule.onNodeWithText("Weekly").performClick()
        assertEquals(false to 7, saved().let { it.everyday to it.goalDays })
    }
    @Test fun personEveryday() {
        var logged: Kind? = null
        show("person-everyday") { page(mum.with { copy(everydaySince = today.toEpochDay() - 40, togetherDays = 30) }, onLog = { k, _, _ -> logged = k }) }
        rule.onNodeWithText("You called").assertDoesNotExist()
        rule.onNodeWithContentDescription("Note something").performClick()
        shot("log-everyday")
        rule.onNodeWithText("We made time").performClick()
        assertEquals(Kind.MEET, logged)
        rule.onNodeWithContentDescription("Note something").performClick()
        rule.onNodeWithText("I did something for them").performClick()
        assertEquals(Kind.DO, logged)
    }

    private fun grouped(ids: Set<Long>, oneForAll: Boolean, name: String = ""): List<PersonState> {
        val g = Person(id = 50, name = name, isGroup = true, oneForAll = oneForAll, created = today.toEpochDay())
        return states(people.map { it.watched } + Watched(g, emptyList()), ids.map { Membership(50, it, 0) }, people.flatMap { it.events }, today, ZoneOffset.UTC).filter { it.listed }
            .sortedWith(byName)
    }
    @Test fun homeGroups() = show("home-groups", content = home(grouped(setOf(3, 5), true)))
    private fun profileActions(name: String) = listOf("Message $name", "Call $name", "Plan", "Note something").map {
        rule.onNodeWithContentDescription(it).fetchSemanticsNode().boundsInRoot.center
    }

    @Test fun longRecipientProfile() {
        val group = grouped(setOf(3, 5), true, "Alexander & Sofie").first { it.person.isGroup }
        val alex = group.lead.with { copy(name = "Alexander Holm") }
        val pair = group.copy(members = listOf(alex, people[2]))
        val dated = withOccasions(listOf(alex, people[2], pair), mapOf(3L to listOf(
            YearlyDate(BIRTHDAY, java.time.MonthDay.from(today.plusDays(2))))), today).last()
        show("profile-recipient", dark = true) { page(dated.copy(plans = listOf(plan("Lunch", 5, 3, 5)))) }
        rule.onNodeWithText("Contact via Alexander").assertExists()
        val buttons = profileActions("Alexander")
        assertEquals(1, buttons.map { it.y }.distinct().size)
        val gaps = buttons.zipWithNext { a, b -> b.x - a.x }
        assertEquals(gaps.min(), gaps.max(), 1f)
        fun top(label: String) = rule.onNodeWithText(label).fetchSemanticsNode().boundsInRoot.top
        assertEquals(true, top("Upcoming") < top("Sofie's birthday") && top("Sofie's birthday") < top("Lunch") && top("Lunch") < top("People"))
    }

    @Test @Config(qualifiers = "w320dp-h880dp-xhdpi", fontScale = 1.6f)
    fun largeProfileActionsFormPairs() {
        val group = grouped(setOf(3, 5), true).first { it.person.isGroup }
        val via = state(9, "Alexandria", emptyList())
        val pair = group.with { copy(via = 9) }.copy(via = via)
        show("profile-large", dark = true) { page(pair) }
        rule.onNodeWithText("Contact via Alexandria").assertExists()
        val (message, call, plan, note) = profileActions("Alexandria")
        assertEquals(message.y, call.y)
        assertEquals(plan.y, note.y)
        assertEquals(message.x, plan.x)
        assertEquals(call.x, note.x)
        assertEquals(true, plan.y > message.y)
    }

    @Test fun personGroup() {
        var logged = emptyList<Long>()
        val g = grouped(setOf(3, 5), true).first { it.person.isGroup }
        show("person-group") { page(g, onLog = { _, _, who -> logged = who }) }
        rule.onNodeWithContentDescription("Call Emil").assertExists()
        rule.onNodeWithContentDescription("Note something").performClick()
        shot("log-group")
        rule.onAllNodes(androidx.compose.ui.test.hasText("Sofie") and androidx.compose.ui.test.hasAnyAncestor(isDialog()))[0].performClick()
        rule.onNodeWithText("We met").performClick()
        assertEquals(listOf(5L), logged)
    }
    @Test fun aCircleNeedsTwoToMeet() {
        var logged = emptyList<Long>()
        val g = grouped(setOf(3, 5, 6), false).first { it.person.isGroup }
        rule.setContent { CloserTheme { page(g, onLog = { _, _, who -> logged = who }) } }
        rule.onNodeWithContentDescription("Note something").performClick()
        fun untick(name: String) = rule.onAllNodes(androidx.compose.ui.test.hasText(name) and androidx.compose.ui.test.hasAnyAncestor(isDialog()))[0].performClick()
        untick("Sofie"); untick("Freja")
        rule.onNodeWithText("We met").performClick()
        assertEquals(emptyList<Long>(), logged)
        untick("Sofie")
        rule.onNodeWithText("I wrote").assertExists()
        rule.onNodeWithText("We talked").performClick()
        assertEquals(setOf(3L, 5L), logged.toSet())
    }
    @Test fun goalGroup() {
        goalScreen("goal-group", grouped(setOf(3, 5, 6), false, "The old gang").first { it.person.isGroup }, false)
        rule.onNodeWithText("At least two of them have to be part of it").assertExists()
    }
    @Test fun goalMember() {
        val all = states(people.map { it.watched } + Watched(Person(id = 50, name = "", isGroup = true, created = 0), emptyList()), listOf(Membership(50, 3, 0), Membership(50, 5, 0)), emptyList(), today, ZoneOffset.UTC)
        goalScreen("goal-member", all.first { it.person.id == 3L }, false)
        rule.onNodeWithText("Emil Holm").assertExists()
    }

    private fun plan(title: String, inDays: Long, vararg with: Long) = today.plusDays(inDays).let { d ->
        Plan(Entry(1, d.atTime(18, 0).toInstant(ZoneOffset.UTC).toEpochMilli(), 0, title), people.filter { it.person.id in with }.map { it.person }, d) }
    @Test fun homePlans() {
        show("home-plans", content = home(listOf(people[2].copy(toConfirm = plan("Lunch", -1, 3)), mum.copy(plans = listOf(plan("Dinner with Mum", 6, 1))), people[1], people[3], people[4]).sortedWith(byName)))
        rule.onNodeWithText("Did you meet Sofie?").assertExists()
        rule.onNodeWithContentDescription("Mum, Planned: 26 Dec").assertExists()
    }
    @Test fun personAsksIfYouMet() {
        var met: List<Long>? = null
        show("person-did-you-meet") { page(mum.copy(toConfirm = plan("Lunch with Mum and Sofie", -1, 1, 3)), onAnswer = { _, who, _ -> met = who }) }
        rule.onNodeWithText("Did you meet yesterday?").assertExists()
        rule.onNodeWithText("Answer").performClick()
        shot("did-you-meet")
        rule.onNodeWithText("Not with", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Sofie").performClick()
        rule.onNodeWithText("We met").performClick()
        assertEquals(listOf(1L), met)
    }
    @Test fun personPlanned() {
        var wrong: Plan? = null
        show("person-planned") { page(people[1].copy(plans = listOf(plan("Dinner with Jonas", 6, 2))), onNotThem = { wrong = it }) }
        rule.onNodeWithText("Dinner with Jonas").performClick()
        shot("planned")
        rule.onNodeWithText("Not with Jonas").performClick()
        assertEquals("Dinner with Jonas", wrong?.entry?.title)
    }

    private val agenda = listOf("Dinner" to 6L, "Summer house" to 20L, "Football" to -1L, "Sofie's place" to -8L, "Concert" to -30L).mapIndexed { i, (t, d) ->
        plan(t, d).entry.let { it.copy(id = i.toLong(), end = it.begin, series = i.toLong()) } }
    private val now = today.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    @Test fun calendarPlan() {
        var picked: Entry? = null
        var dropped: Entry? = null
        show("calendar-plan") { CalendarContent(mum.copy(plans = listOf(Plan(agenda[0], emptyList(), today))), agenda, false, now, true, {}, { e, _, _ -> picked = e }, { dropped = it }, {}, {}, {}) }
        rule.onNodeWithText("Summer house").performClick()
        assertEquals("Summer house", picked?.title)
        rule.onNodeWithText("Dinner").performClick()
        assertEquals("Dinner", dropped?.title)
    }
    @Test fun calendarPast() {
        var who = emptyList<Long>()
        val g = grouped(setOf(3, 5, 6), false).first { it.person.isGroup }
        show("calendar-past") { CalendarContent(g, agenda, true, now, true, {}, { _, w, _ -> who = w }, {}, {}, {}, {}) }
        rule.onNodeWithText("Dinner").assertDoesNotExist()
        rule.onNodeWithText("Concert").performClick()
        shot("calendar-who")
        rule.onNodeWithText("Freja").performClick()
        rule.onNodeWithText("We met").performClick()
        assertEquals(setOf(3L, 5L), who.toSet())
    }
    @Test fun calendarNotAllowed() {
        var asked = false
        show("calendar-not-allowed") { CalendarContent(mum, emptyList(), false, now, false, {}, { _, _, _ -> }, {}, { asked = true }, {}, {}) }
        rule.onNodeWithText("Allow access to your calendar").performClick()
        assertEquals(true, asked)
    }

    @Test fun calendarPastFromAfar() {
        var said: Pair<List<Long>, Kind>? = null
        show("calendar-past-afar") { CalendarContent(mum.with { copy(afar = true) }, agenda, true, now, true, {}, { _, who, kind -> said = who to kind }, {}, {}, {}, {}) }
        rule.onNodeWithText("When were you in touch?").assertExists()
        rule.onNodeWithText("Concert").performClick()
        shot("calendar-afar-what")
        rule.onNodeWithText("We met").assertExists()
        rule.onNodeWithText("We talked").performClick()
        assertEquals(listOf(1L) to Kind.CALL, said)
    }

    @Test fun calendars() {
        var used: Pair<Long, Boolean>? = null
        show("calendars") { CalendarsContent(listOf(CalendarChoice(1, "me@example.com", "me@example.com", own = true, on = true), CalendarChoice(2, "Family", "me@example.com", own = false, on = false),
            CalendarChoice(3, "Holidays in Denmark", "me@example.com", own = false, on = false, synced = false)), { id, on -> used = id to on }, {}) }
        rule.onNodeWithText("Family").performClick()
        assertEquals(2L to true, used)
    }

    @Test fun setup() = show("setup") { SetupContent(SetupState(true, false, false, beeper = false), emptySet(), false, { _, _, _ -> }, {}, {}, {}) }
    @Test fun setupAllAllowed() = show("setup-all") { SetupContent(SetupState(true, true, true, calendar = true, beeper = null), emptySet(), false, { _, _, _ -> }, {}, {}, {}) }
    @Test fun setupTurnsThingsOffAndOn() {
        val used = mutableListOf<Triple<Access, Boolean, Boolean>>()
        var off by mutableStateOf(emptySet<Access>())
        show("setup-beeper") { SetupContent(SetupState(true, true, true, calendar = true, beeper = true), off, false, { a, on, delete -> used += Triple(a, on, delete); off = if (on) off - a else off + a }, {}, {}, {}) }
        rule.onNodeWithText("Nothing could be read yet. Is Beeper signed in?").assertExists()
        rule.onNodeWithText("Beeper").performClick()
        rule.onNodeWithText("Also delete what came from it").performClick()
        shot("turn-off")
        rule.onNodeWithText("Turn off").performClick()
        rule.onNodeWithText("Calendar").performClick()
        rule.onNodeWithText("Cancel").performClick()
        rule.onNodeWithText("Chat apps").performClick()
        rule.onNodeWithText("Turn off").performClick()
        shot("setup-off")
        // On again without asking Android.
        rule.onNodeWithText("Beeper").performClick()
        assertEquals(listOf(Triple(Access.BEEPER, false, true), Triple(Access.CHATS, false, false), Triple(Access.BEEPER, true, false)), used)
        assertEquals(null, org.robolectric.Shadows.shadowOf(rule.activity).nextStartedActivity)
    }
    @Test fun setupExplainsBeforeAndroidAsks() {
        val used = mutableListOf<Access>()
        show("setup-explain") { SetupContent(SetupState(false, false, false), setOf(Access.CHATS), true, { a, _, _ -> used += a }, {}, {}, {}) }
        val next = { org.robolectric.Shadows.shadowOf(rule.activity).nextStartedActivity }
        rule.onNodeWithText("Calls and texts").performClick()
        shot("explain-phone")
        rule.onNodeWithText("Not now").performClick()
        rule.onNodeWithText("Chat apps").performClick()
        shot("explain-chats")
        assertEquals(null, next())
        assertEquals(emptyList<Access>(), used)
        rule.onNodeWithText("Continue").performClick()
        assertEquals(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS, next().action)
        assertEquals(listOf(Access.CHATS), used)
    }
    @Test fun settings() {
        show("settings") { SettingsContent(18, {}, {}, {}, {}, {}) }
        val version = rule.activity.run { packageManager.getPackageInfo(packageName, 0).versionName }
        rule.onNodeWithText("Closer $version").assertExists()
        rule.onNodeWithText("Privacy policy").performClick()
        shot("privacy")
        rule.onNodeWithText("no internet permission", substring = true).assertExists()
    }

    @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.5f)
    @Test fun personLargeText() = show("person-large") { page(mum) }

    /** Every so many days for a year, starting some days ago. */
    private fun steady(id: Long, name: String, from: Long, goal: Int, vararg every: Pair<Kind, Int>) = state(id, name, emptyList(), goal).let { s ->
        val all = every.flatMap { (kind, n) -> (from..350 step n.toLong()).map { d -> Event(id = id * 10000 + kind.ordinal * 1000 + d, personId = id, kind = kind, channel = Channel.ANY, direction = Direction.UNKNOWN,
            time = today.minusDays(d).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli(), source = "manual", sourceKey = "$id-$kind-$d") } }.sortedByDescending { it.time }
        s.copy(events = all, status = status(s.person, all, today, s.zone)) }

    @Test fun personNextStep() {
        var stayed = false
        show("person-step") { page(steady(1, "Mum", 3, 14, Kind.TEXT to 12), onStay = { stayed = true }) }
        rule.onNodeWithText("Maybe a call?").assertExists()
        rule.onNodeWithText("Call").assertExists()
        rule.onNodeWithText("Fine as it is").performClick()
        assertEquals(true, stayed)
    }
    /** Closer has no opinion on how much is much. */
    @Test fun personWithALotGetsNoSuggestion() {
        show("person-often") { page(steady(1, "Mum", 3, 14, Kind.TEXT to 2, Kind.MEET to 5)) }
        rule.onNodeWithText("Maybe", substring = true).assertDoesNotExist()
    }
    @Test fun homeStep() {
        show("home-step", content = home(listOf(steady(1, "Mum", 15, 14, Kind.TEXT to 20, Kind.CALL to 30), state(3, "Sofie", listOf(2)))))
        rule.onNodeWithText("Say hello to Mum?").assertExists()
        rule.onNodeWithText("Maybe meet up this time").assertExists()
        rule.onNodeWithText("Plan").assertExists()
        rule.onNodeWithText("Call").assertDoesNotExist()
    }
    @Test fun homeFromAfar() {
        show("home-afar", content = home(listOf(steady(1, "Mum", 15, 14, Kind.TEXT to 20, Kind.CALL to 30).with { copy(afar = true) }, state(3, "Sofie", listOf(2)))))
        rule.onNodeWithText("Say hello to Mum?").assertExists()
        rule.onNodeWithText("Call").assertExists()
        rule.onNodeWithText("meet", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Plan").assertDoesNotExist()
    }
    @Test fun homeFromAfarWithoutAPhone() {
        var opened = 0L
        val mum = steady(1, "Mum", 15, 14, Kind.MEET to 30).with { copy(afar = true) }.let { it.copy(watched = it.watched.copy(identities = emptyList())) }
        show("home-afar-no-phone", content = home(listOf(mum)) { opened = it })
        rule.onNodeWithText("Plan").assertDoesNotExist()
        rule.onNodeWithText("Been in touch").performClick()
        assertEquals(1L, opened)
    }
    @Test fun homeAsksIfYouWereInTouch() {
        var said: Pair<List<Long>?, Kind>? = null
        val asked = listOf(people[2].with { copy(afar = true) }.copy(toConfirm = plan("Sofie", -1, 3)))
        show("home-afar-asks") { HomeContent(asked, card(Stage(), asked), true, true, {}, {}, {}, {}, false, {}, HomeActions(answer = { _, _, who, kind -> said = who to kind })) }
        rule.onNodeWithText("Were you in touch with Sofie?").assertExists()
        rule.onNodeWithText("We met").assertExists()
        rule.onNodeWithText("We talked").performClick()
        assertEquals(listOf(3L) to Kind.CALL, said)
    }
    @Test fun personFromAfar() {
        var logged: Kind? = null
        show("person-afar") { page(steady(1, "Mum", 3, 14, Kind.TEXT to 20, Kind.CALL to 30).with { copy(afar = true) }, onLog = { kind, _, _ -> logged = kind }) }
        rule.onNodeWithText("Every other week · from afar").assertExists()
        rule.onNodeWithText("Maybe do something for them?").assertExists()
        rule.onNodeWithText("It could be a letter", substring = true).assertExists()
        // For a visit, if there is one. It is not suggested.
        rule.onNodeWithContentDescription("Plan").assertExists()
        rule.onNodeWithText("I did").performClick()
        shot("person-afar-did")
        rule.onNodeWithText("I did something for them").performClick()
        assertEquals(Kind.DO, logged)
    }
    @Test fun personFromAfarAsksIfYouWereInTouch() {
        var said: Kind? = null
        show("person-afar-asks") { page(mum.with { copy(afar = true) }.copy(toConfirm = plan("Mum", -1, 1)), onAnswer = { _, _, kind -> said = kind }) }
        rule.onNodeWithText("Were you in touch yesterday?").assertExists()
        rule.onNodeWithText("Answer").performClick()
        shot("were-you-in-touch")
        rule.onNodeWithText("We talked").performClick()
        assertEquals(Kind.CALL, said)
    }
    /** The answer where the need shows. Nothing else is suggested right away. */
    @Test fun personNotMeetingUp() {
        var now by mutableStateOf(steady(1, "Mum", 3, 14, Kind.TEXT to 20, Kind.CALL to 30))
        show("person-meet-step") { page(now, onAfar = { now = now.with { copy(afar = true) } }) }
        rule.onNodeWithText("Maybe meet up?").assertExists()
        rule.onNodeWithText("Fine as it is").assertDoesNotExist()
        rule.onNodeWithText("Not meeting up").performClick()
        shot("person-meet-step-answered")
        assertEquals(true to true, now.person.let { it.afar to it.climb })
        rule.onNodeWithText("Maybe", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Every other week · from afar").assertExists()
    }
    @Test fun goalFromAfar() {
        val saved = goalScreen("goal-visits", mum.with { copy(counts = Counts.VISITS) }, false)
        rule.onNodeWithText("Stay close from afar").performScrollTo().performClick()
        assertEquals(Counts.ANY, saved().counting)
        rule.onNodeWithText("Be in touch").assertExists()
        rule.onNodeWithText("More options").performScrollTo().performClick()
        rule.onNodeWithText("Meeting up").assertDoesNotExist()
        shot("goal-afar")
        rule.onNodeWithText("Stay close from afar").performScrollTo().performClick()
        // Back home, the goal is what it was.
        assertEquals(Counts.VISITS, saved().counting)
        rule.onNodeWithText("Meeting up").assertExists()
    }
    /** A reply is what is asked for then, so nothing else is suggested and the call stays. */
    @Test fun homeStepWaitsForTheReply() {
        val mum = steady(1, "Mum", 20, 14, Kind.TEXT to 20, Kind.CALL to 30).let { s ->
            val all = listOf(s.events.first().copy(id = 1, direction = Direction.IN, channel = Channel.SMS, source = Event.SMS, sourceKey = "sms",
                time = today.minusDays(15).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli())) + s.events
            s.copy(events = all, status = status(s.person, all, today, s.zone)) }
        show("home-step-reply", content = home(listOf(mum)))
        rule.onNodeWithText("They wrote last").assertExists()
        rule.onNodeWithText("Call").assertExists()
        rule.onNodeWithText("Plan").assertDoesNotExist()
    }
    /** Only with the first person of all, on the day they are added. */
    @Test fun personFirst() {
        show("person-first") { PersonContent(state(6, "Freja", emptyList()), {}, null, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, explainRing = true) }
        rule.onNodeWithText("The ring closes", substring = true).assertExists()
    }

    @Test fun planADayToSayHello() {
        var day: LocalDate? = null
        show("plan-say-hello") { CalendarContent(mum, emptyList(), false, 0, false, {}, { _, _, _ -> }, {}, {}, {}, {}, onHello = { day = it }) }
        rule.onNodeWithText("Say hello").performClick()
        shot("plan-say-hello-day")
        // Tomorrow unless another day is chosen.
        rule.onNodeWithText("OK").performClick()
        assertEquals(today.plusDays(1), day)
    }
    @Test fun noDayForWhoeverCannotBeGreeted() {
        rule.setContent { CloserTheme { CalendarContent(mum.with { copy(everydaySince = 1) }, emptyList(), false, 0, true, {}, { _, _, _ -> }, {}, {}, {}, {}) } }
        rule.onNodeWithText("New event").assertExists()
        rule.onNodeWithText("Say hello").assertDoesNotExist()
    }
    @Test fun homeOnAChosenDay() {
        // Not due, and the goal asks for visits: the day was chosen all the same.
        show("home-chosen", content = home(listOf(mum, state(2, "Jonas Berg", listOf(3), 30, Counts.VISITS).with { copy(helloOn = today.toEpochDay()) }, people[2])))
        rule.onNodeWithText("Say hello to Jonas Berg?").assertExists()
        rule.onNodeWithText("As you planned").assertExists()
        rule.onNodeWithText("Call").assertExists()
        rule.onNodeWithText("Plan").assertDoesNotExist()
        rule.onNodeWithText("Not today").assertExists()
    }
    @Test fun personWithAChosenDay() {
        var removed = false
        show("person-chosen") { PersonContent(mum.with { copy(helloOn = today.plusDays(4).toEpochDay()) }, {}, null, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, onNoHello = { removed = true }) }
        rule.onNodeWithText("Say hello").performClick()
        rule.onNodeWithText("Closer won't remind you before then.", substring = true).assertExists()
        rule.onNodeWithText("Remove").performClick()
        assertEquals(true, removed)
    }
    @Test fun aPlanCanHaveBeenACall() {
        var said: Kind? = null
        val asked = listOf(people[2].copy(toConfirm = plan("Call Sofie", -1, 3)))
        rule.setContent { CloserTheme { HomeContent(asked, card(Stage(), asked), true, true, {}, {}, {}, {}, false, {}, HomeActions(answer = { _, _, _, kind -> said = kind })) } }
        shot("home-did-you-meet")
        rule.onNodeWithText("We talked").performClick()
        assertEquals(Kind.CALL, said)
    }
}
