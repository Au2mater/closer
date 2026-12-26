package app.relate

import app.relate.domain.*
import app.relate.work.DailyCheck
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class DomainTest {
    private val zone = ZoneId.of("Europe/Copenhagen")
    private val today = LocalDate.of(2026, 12, 20)
    private fun person(mode: GoalMode = GoalMode.MAX, days: Int = 10, counts: Counts = Counts.ANY, incoming: Boolean = true) =
        Person(id = 1, name = "Mum", goalMode = mode, goalDays = days, counts = counts, countIncoming = incoming, created = today.toEpochDay())
    private fun event(daysAgo: Long, kind: Kind = Kind.CALL, direction: Direction = Direction.OUT) = Event(personId = 1, kind = kind, channel = Channel.PHONE,
        direction = direction, time = today.minusDays(daysAgo).atTime(12, 0).atZone(zone).toInstant().toEpochMilli(), source = "t", sourceKey = "$daysAgo$kind")
    private fun check(p: Person, vararg e: Event) = status(p, e.toList(), today, zone)

    @Test fun limitGoalIsDueAfterThatManyDays() {
        assertFalse(check(person(), event(9)).isDue)
        assertTrue(check(person(), event(10)).isDue)
        assertEquals(10, check(person(), event(10), event(30)).daysSince)
    }

    @Test fun neverContactedIsDueOneGoalAfterAdding() = assertEquals(10, check(person()).daysUntilDue)

    @Test fun noGoalIsNeverDue() = assertFalse(check(person(GoalMode.NONE), event(900)).isDue)

    @Test fun averageGoalRewardsFrequentContact() {
        // Three quick contacts earn slack beyond ten days, up to double.
        val busy = check(person(GoalMode.AVERAGE), event(12), event(13), event(14), event(15))
        assertFalse(busy.isDue)
        assertEquals(8, busy.daysUntilDue)
        // A quiet stretch uses it up: due after half the goal.
        val quiet = check(person(GoalMode.AVERAGE), event(5), event(40), event(80), event(120))
        assertTrue(quiet.isDue)
        assertFalse(check(person(GoalMode.AVERAGE), event(4), event(40), event(80), event(120)).isDue)
    }

    @Test fun averageGap() = assertEquals(7.0, check(person(), event(1), event(8), event(15)).averageGap!!, 0.01)

    @Test fun onlyWhatCountsResetsTheClock() {
        val events = arrayOf(event(1, Kind.TEXT, Direction.IN), event(3, Kind.TEXT), event(5, Kind.CALL), event(20, Kind.MEET))
        assertEquals(1, check(person(), *events).daysSince)
        assertEquals(3, check(person(incoming = false), *events).daysSince)
        assertEquals(5, check(person(counts = Counts.CALLS), *events).daysSince)
        assertEquals(20, check(person(counts = Counts.VISITS), *events).daysSince)
    }

    @Test fun remindersRepeatButRespectSnooze() {
        val s = check(person(), event(15))
        val d = today.toEpochDay()
        assertTrue(shouldNotify(person(), s, zone))
        assertFalse(shouldNotify(person().copy(lastNotified = d - 1), s, zone))
        assertTrue(shouldNotify(person().copy(lastNotified = d - 3), s, zone))
        assertFalse(shouldNotify(person().copy(snoozeUntil = d + 1), s, zone))
        assertTrue(shouldNotify(person().copy(snoozeUntil = d), s, zone))
    }

    @Test fun phoneNumbersCompareAcrossFormats() {
        assertTrue(samePhone("+45 12 34 56 78", "12345678"))
        assertTrue(samePhone("004512345678", "+4512345678"))
        assertTrue(samePhone("07911 123456", "+44 7911 123456"))
        assertFalse(samePhone("12345678", "12345679"))
        assertFalse(samePhone("112", "12345112"))
        assertFalse(samePhone("", ""))
    }

    private fun watched(id: Long, vararg i: Identity, key: String = "k$id") =
        Watched(Person(id = id, name = "P$id", lookupKey = key, created = 0), i.toList())
    private fun name(id: Long, n: String, c: Channel = Channel.ANY) = identity(id, IdentityKind.NAME, n, if (c == Channel.ANY) Origin.CONTACTS else Origin.USER, c)
    private fun phone(id: Long, n: String) = identity(id, IdentityKind.PHONE, n, Origin.CONTACTS)
    private fun seen(name: String, c: Channel = Channel.MESSENGER, uri: String? = null) = Seen(c, name, uri, Kind.TEXT, Direction.IN, 1)

    @Test fun matchesStrongestEvidenceFirst() {
        val mum = watched(1, name(1, "Mum"), phone(1, "12345678"), name(1, "Anne Jensen", Channel.MESSENGER))
        val anne = watched(2, name(2, "Anne Jensen"), phone(2, "87654321"))
        val all = listOf(mum, anne)
        assertEquals(1L, match(all, seen("Anne Jensen"))?.person?.id)
        assertEquals(2L, match(all, seen("Anne Jensen", Channel.WHATSAPP))?.person?.id)
        assertEquals(2L, match(all, seen("Mum", uri = "tel:+4587654321"))?.person?.id)
        assertEquals(1L, match(all, seen("x", uri = "content://com.android.contacts/contacts/lookup/k1/9"))?.person?.id)
        assertEquals(1L, match(all, seen("+45 12 34 56 78", Channel.WHATSAPP))?.person?.id)
        assertEquals(1L, match(all, seen("mum (3 messages)"))?.person?.id)
        assertNull(match(all, seen("Stranger")))
    }

    @Test fun ambiguousNameMatchesNobody() =
        assertNull(match(listOf(watched(1, name(1, "Alex")), watched(2, name(2, "Alex"))), seen("Alex")))

    @Test fun nextCheckKeepsLocalHourAcrossSummerTime() {
        val now = ZonedDateTime.of(2026, 3, 28, 18, 0, 0, 0, zone)
        val next = DailyCheck.next(now, 18)
        assertEquals("2026-03-29T18:00", next.toLocalDateTime().toString())
        assertEquals(23, java.time.Duration.between(now, next).toHours())
        assertEquals("2026-03-28T18:00", DailyCheck.next(now.minusMinutes(1), 18).toLocalDateTime().toString())
    }
}
