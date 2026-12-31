package app.closer

import app.closer.domain.*
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.MonthDay
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.Locale

/** Danish where the phone is Danish, English everywhere else. */
class LanguageTest {
    private val before = Locale.getDefault()
    /** A Sunday. */
    private val today = LocalDate.of(2026, 12, 20)
    @Before fun danish() = Locale.setDefault(Locale.forLanguageTag("da-DK"))
    @After fun back() = Locale.setDefault(before)

    private fun event(daysAgo: Long, kind: Kind, direction: Direction = Direction.OUT) = Event(id = daysAgo, personId = 1, kind = kind, channel = Channel.PHONE, direction = direction,
        time = today.minusDays(daysAgo).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli(), source = "x", sourceKey = "$daysAgo")
    private fun state(name: String, vararg events: Event, change: Person.() -> Person = { this }): PersonState {
        val p = Person(id = 1, name = name, created = today.toEpochDay() - 200).change()
        return PersonState(Watched(p, emptyList()), events.toList(), status(p, events.toList(), today, ZoneOffset.UTC), ZoneOffset.UTC)
    }

    @Test fun followsThePhone() {
        for ((tag, expected) in listOf("da" to "Sig hej til Emil", "da-GL" to "Sig hej til Emil", "en-GB" to "Say hello to Emil", "de-DE" to "Say hello to Emil", "nb-NO" to "Say hello to Emil")) {
            Locale.setDefault(Locale.forLanguageTag(tag))
            assertEquals(tag, expected, state("Emil").person.reminderTitle())
        }
    }
    @Test fun datesMatchTheWordsAroundThem() {
        Locale.setDefault(Locale.GERMANY)
        assertEquals("December 2025 to March 2026", monthsName(YearMonth.of(2025, 12), YearMonth.of(2026, 3)))
        assertEquals("3 Mar", shortDate(LocalDate.of(2026, 3, 3), today))
        assertEquals("You saw Mum on Friday", quietLine(listOf(state("Mum", event(2, Kind.MEET)))))
    }
    @Test fun danishDates() {
        assertEquals(listOf("I dag", "I går", "I morgen", "3. marts", "3. marts 2025"), listOf(today, today.minusDays(1), today.plusDays(1), LocalDate.of(2026, 3, 3), LocalDate.of(2025, 3, 3)).map { shortDate(it, today) })
        assertEquals("Så du Emil den 3. marts?", state("Emil").person.askedAbout("Emil", onDay(LocalDate.of(2026, 3, 3), today)))
        assertEquals("Så I hinanden i går?", state("Emil").person.askedAbout(day = onDay(today.minusDays(1), today)))
        assertEquals("Marts til juni 2026", monthsName(YearMonth.of(2026, 3), YearMonth.of(2026, 6)))
    }
    @Test fun danishTellsAPastDayFromOneToCome() {
        assertEquals("Du så morfar i fredags", quietLine(listOf(state("morfar", event(2, Kind.MEET)))))
        val begin = today.plusDays(3).atTime(18, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val planned = state("Emil").let { it.copy(plans = listOf(Plan(Entry(1, begin, begin + 1, "Middag med Emil"), listOf(it.person), today.plusDays(3)))) }
        assertEquals("Middag med Emil på onsdag", quietLine(listOf(planned)))
    }
    @Test fun danishSaysTheNameWhereEnglishSaysThey() {
        val emil = state("Emil Holm")
        assertEquals("Emil ringede", event(1, Kind.CALL, Direction.IN).describe(one = emil.one))
        assertEquals("De ringede", event(1, Kind.CALL, Direction.IN).describe(one = emil.copy(watched = Watched(emil.person.copy(isGroup = true), emptyList())).one))
        assertEquals("Du gjorde noget for Emil", event(1, Kind.DO).describe(one = emil.one))
        assertEquals("Emil skrev for 3 dage siden", state("Emil Holm", event(3, Kind.TEXT, Direction.IN)).let { it.lastTime(it.status.daysSince!!) })
        assertEquals("Emil skrev i dag", state("Emil Holm", event(0, Kind.TEXT, Direction.IN)).let { it.lastTime(0) })
        assertEquals("For 1 dag siden", state("Emil Holm", event(1, Kind.CALL)).lastTime(1))
        assertEquals("I talte sidst sammen i november", state("Emil", event(40, Kind.CALL)) { copy(counts = Counts.CALLS) }.lastTime(40))
        assertEquals("I så hinanden i dag", state("Emil", event(0, Kind.MEET)) { copy(counts = Counts.VISITS) }.lastTime(0))
    }
    @Test fun danishOccasions() {
        fun title(name: String, label: String, named: Boolean = false) = Occasion(state(name).person, label, named, today, true).headline()
        assertEquals("Det er Emils fødselsdag", title("Emil", BIRTHDAY))
        assertEquals("Det er Jonas’ årsdag", title("Jonas", ANNIVERSARY))
        assertEquals("Det er s fødselsdag", title("", BIRTHDAY))
        assertEquals("Emil: Moved in", title("Emil", "Moved in", named = true))
        val card = withOccasions(listOf(state("Emil") { greetOn(Holiday.CHRISTMAS, true) }), mapOf(1L to listOf(YearlyDate(BIRTHDAY, MonthDay.of(12, 22)))), today, "DK").single()
        assertEquals("Fødselsdag · 22. december", card.note())
        // What marks it as shown does not change with the language.
        assertEquals(listOf(BIRTHDAY, "holiday.CHRISTMAS"), card.occasions.map { it.key })
        assertEquals("Det er jul. Sig hej til Emil", card.occasions.last().headline())
    }
    @Test fun danishAsksWithAWholeQuestion() {
        val emil = state("Emil", event(20, Kind.TEXT, Direction.IN))
        assertEquals("Vil du sige hej til Emil?", emil.person.invitation())
        assertEquals("Emil skrev sidst", emil.wroteLast())
        assertEquals("Det er jul. Vil du sige hej til Emil?", Occasion(emil.person, Holiday.CHRISTMAS.label, false, today, true, Holiday.CHRISTMAS).invitation())
        Locale.setDefault(Locale.ENGLISH)
        assertEquals("Say hello to Emil?", emil.person.invitation())
    }
    @Test fun danishRhythmsAndLadder() {
        assertEquals(listOf("hver uge", "hver anden dag", "hver 10. dag", "to gange om året"), listOf(7, 2, 10, 180).map(::every))
        assertEquals("I ses og skriver en eller to gange om året", state("Emil", event(1, Kind.TEXT), event(9, Kind.MEET)).whereYouAre())
        assertEquals("I ses en eller to gange om året. Du gør noget for Emil en eller to gange om året", state("Emil", event(1, Kind.DO), event(9, Kind.MEET)).whereYouAre())
        assertEquals("Du gør noget for Emil en eller to gange om året", state("Emil", event(1, Kind.DO)).whereYouAre())
        assertEquals("I ses en eller to gange om året. Du sender noget en eller to gange om året", state("Emil", event(1, Kind.TEXT), event(9, Kind.MEET)) { copy(via = 0) }.whereYouAre())
        assertEquals("I lavede noget, bare jer to", event(1, Kind.DO).describe(true, "Emil"))
        assertEquals("I var sidst i kontakt i november", state("Emil", event(40, Kind.CALL)).lastTime(40))
        assertEquals("Omkring i morgen", Holiday.EID_AL_FITR.nextText(Holiday.EID_AL_FITR.next(today, "DK").minusDays(1), "DK"))
        assertEquals("Tid til at sige hej", state("Emil", event(50, Kind.CALL)).ringDescription())
    }
}
