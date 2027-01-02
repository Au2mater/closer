package app.closer

import app.closer.domain.*
import app.closer.work.DailyCheck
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

    @Test fun aMessageLastsHalfAsLongAsACall() {
        assertEquals(4, check(person(), event(1, Kind.TEXT)).daysUntilDue)
        assertEquals(9, check(person(), event(1, Kind.CALL)).daysUntilDue)
        assertEquals(9, check(person(), event(1, Kind.MEET)).daysUntilDue)
        // A text never takes away what a call gave.
        assertEquals(8, check(person(), event(1, Kind.TEXT), event(2)).daysUntilDue)
        assertEquals(4, check(person(), event(1, Kind.TEXT), event(9)).daysUntilDue)
    }

    @Test fun everydayPeopleAreNotCounted() {
        val d = today.toEpochDay()
        val p = person().copy(everydaySince = d - 50)
        val s = check(p, event(1), event(60, Kind.MEET))
        assertNull(s.due); assertNull(s.last)
        assertFalse(shouldNotify(p, s, zone))
        // The invitation comes once a round, whether or not it was taken up.
        val asking = p.copy(togetherDays = 30)
        assertTrue(shouldNotify(asking, s, zone))
        assertFalse(shouldNotify(asking.copy(lastNotified = d - 29), s, zone))
        assertTrue(shouldNotify(asking.copy(lastNotified = d - 30), s, zone))
        assertTrue(shouldNotify(asking.copy(lastNotified = d + 300), s, zone))
        assertFalse(shouldNotify(asking.copy(paused = true), s, zone))
        assertFalse(shouldNotify(asking, check(asking, event(20, Kind.MEET)), zone))
        val later = asking.copy(lastNotified = d - 3, snoozeUntil = d)
        assertTrue(shouldNotify(later, s, zone))
        assertFalse(shouldNotify(later, check(later, event(2, Kind.MEET)), zone))
        assertFalse(shouldNotify(later.copy(lastNotified = d), s, zone))
    }

    @Test fun onlyWhatCountsResetsTheClock() {
        val events = arrayOf(event(1, Kind.TEXT, Direction.IN), event(3, Kind.TEXT), event(5, Kind.CALL), event(20, Kind.MEET))
        assertEquals(1, check(person(), *events).daysSince)
        assertEquals(3, check(person(incoming = false), *events).daysSince)
        assertEquals(5, check(person(counts = Counts.CALLS), *events).daysSince)
        assertEquals(20, check(person(counts = Counts.VISITS), *events).daysSince)
    }

    @Test fun twoRemindersThenQuiet() {
        val s = check(person(), event(15))
        val d = today.toEpochDay()
        assertTrue(shouldNotify(person(), s, zone))
        val once = person().copy(reminders = 1, lastNotified = d - 1)
        assertFalse(shouldNotify(once, s, zone))
        assertTrue(shouldNotify(once.copy(lastNotified = d - 3), s, zone))
        assertFalse(goalTooTight(once, s))
        val twice = person().copy(reminders = 2, lastNotified = d - 5)
        assertFalse(shouldNotify(twice, s, zone))
        // Reminded on a day that has not been yet: the clock was wrong, and that should not cost a year of reminders.
        assertTrue(shouldNotify(once.copy(lastNotified = d + 300), s, zone))
        assertTrue(goalTooTight(twice, s))
    }

    @Test fun snoozeIsAlwaysHonoured() {
        val s = check(person(), event(15))
        val d = today.toEpochDay()
        val twice = person().copy(reminders = 2, lastNotified = d - 3)
        assertFalse(shouldNotify(twice.copy(snoozeUntil = d + 1), s, zone))
        assertTrue(shouldNotify(twice.copy(snoozeUntil = d), s, zone))
        assertFalse(shouldNotify(twice.copy(snoozeUntil = d, lastNotified = d), s, zone))
    }

    /** Calling on the very day of the reminder is the normal case. */
    @Test fun contactStartsTheRemindersOver() {
        val p = person().copy(reminders = 2, lastNotified = today.toEpochDay() - 12)
        val s = check(p, event(12))
        assertTrue(shouldNotify(p, s, zone))
        assertEquals(1, nextReminder(p, s))
        assertFalse(goalTooTight(p, s))
    }

    /** "We met yesterday", logged after today's reminder. */
    @Test fun backdatedContactAlsoStartsOver() {
        val p = person().copy(reminders = 2, lastNotified = today.toEpochDay() - 10)
        val s = check(p, event(11))
        assertTrue(shouldNotify(p, s, zone))
        assertEquals(1, nextReminder(p, s))
    }

    @Test fun seenEveryDayUntilRecentlyIsNotOutOfTouch() {
        val p = person().copy(seenUntil = today.toEpochDay() - 2, created = 0)
        assertEquals(2 to 8, check(p, event(700)).let { it.daysSince to it.daysUntilDue })
        assertEquals(2 to 8, check(p).let { it.daysSince to it.daysUntilDue })
    }

    private fun group(vararg members: Person, oneForAll: Boolean = true, change: Person.() -> Person = { this }, events: List<Event>) = states(
        members.map { Watched(it, emptyList()) } + Watched(Person(id = 9, name = "", isGroup = true, oneForAll = oneForAll, goalDays = 10, created = 0).change(), emptyList()),
        members.map { Membership(9, it.id, 0) }, events, today, zone).associateBy { it.person.id }
    private fun named(id: Long, name: String) = person().copy(id = id, name = name)
    private fun Event.of(id: Long) = copy(personId = id)

    @Test fun contactWithOneCountsForACouple() {
        val s = group(named(1, "Sofie"), named(2, "Jonas"), events = listOf(event(3), event(20).of(2)))
        assertEquals("Jonas & Sofie", s[9]!!.person.name)
        assertEquals(3, s[9]!!.status.daysSince)
        assertEquals("Sofie", s[9]!!.lead.person.name)
        assertEquals("Sofie", s[9]!!.who(listOf(s[9]!!.events.first())))
        // They are asked for as a pair, not one by one.
        assertEquals(listOf(false, false, true), listOf(1L, 2L, 9L).map { s[it]!!.listed })
        assertNull(s[2]!!.status.due)
        assertEquals("Together with Sofie", s[2]!!.goalText())
    }

    @Test fun aCircleCountsOnlySeeingEachOther() {
        fun met(ago: Long, key: String, vararg ids: Long) = ids.map { event(ago, Kind.MEET, Direction.UNKNOWN).copy(personId = it, source = Event.MANUAL, sourceKey = key) }
        val people = arrayOf(named(1, "Sofie"), named(2, "Jonas"), named(3, "Emil"))
        val events = listOf(event(1)) + met(4, "a", 1) + met(8, "b", 1, 3) + met(30, "c", 1, 2, 3)
        val s = group(*people, oneForAll = false, change = { copy(counts = Counts.VISITS) }, events = events)[9]!!
        assertEquals(8, s.status.daysSince)
        assertEquals(listOf("Emil & Sofie", null), s.events.map { s.who(listOf(it)) })
    }

    @Test fun anEverydayMemberKeepsSharedMeetingsButIsNotTheOneToCall() {
        val anna = named(1, "Anna").copy(everydaySince = today.toEpochDay())
        val met = listOf(1L, 2L).map { event(14, Kind.MEET, Direction.UNKNOWN).copy(personId = it, source = Event.MANUAL, sourceKey = "a") }
        val s = group(anna, named(2, "Bo"), oneForAll = false, change = { copy(counts = Counts.VISITS) }, events = met + event(3))
        assertEquals(14, s[9]!!.status.daysSince)
        assertEquals("Bo", s[9]!!.lead.person.name)
        assertEquals(0, s[1]!!.events.size)
    }

    @Test fun theyWroteLongAgoIsNotNews() =
        assertFalse(check(person().copy(seenUntil = today.toEpochDay()), event(200, Kind.TEXT, Direction.IN)).theyWroteLast)

    @Test fun membersOfAnEverydayGroupAreEverydayToo() {
        val s = group(named(1, "Sofie"), named(2, "Jonas"), change = { copy(everydaySince = today.toEpochDay() - 5) }, events = listOf(event(2), event(20)))
        assertTrue(s.values.all { it.person.everyday && it.events.isEmpty() && it.status.due == null })
        assertTrue(s[1]!!.everydayViaGroup)
    }

    // One invitation

    private fun due(id: Long, name: String, vararg events: Event, on: LocalDate = today, change: Person.() -> Person = { this }) = named(id, name).change().let { p ->
        PersonState(Watched(p, emptyList()), events.toList().sortedByDescending { it.time }, status(p, events.toList(), on, zone), zone) }
    private fun hello(daysAgo: Long) = event(daysAgo, Kind.CALL)
    /** As the app does, and checks that asking again changes nothing. */
    private fun choose(was: Stage, vararg s: PersonState) = chooseStage(was, s.toList()).also { once -> assertEquals(once, chooseStage(once, s.toList())); assertEquals(once, Stage.of(once.rows().map { Setting(it.key, it.value) })) }

    /** The same, on a day that Closer is opened. */
    private fun open(was: Stage, vararg s: PersonState) = choose(was, *s).let { it.shown(s[0].status.today.toEpochDay()) }.also { assertEquals(it, choose(it, *s)); assertEquals(it, it.shown(s[0].status.today.toEpochDay())) }

    @Test fun ringRestsUntilTheExistingDueDate() {
        fun ring(vararg events: Event) = due(1, "Mum", *events) { copy(goalDays = 14) }.ring()
        for (kind in listOf(Kind.CALL, Kind.MEET, Kind.DO, Kind.TEXT)) {
            val interval = if (kind == Kind.TEXT) 7L else 14L
            for (day in 0L until interval) assertEquals(Ring.CLOSED, ring(event(day, kind)))
            assertEquals(Ring.OPEN, ring(event(interval, kind)))
            assertEquals(Ring.OPEN, ring(event(180, kind)))
        }
        assertEquals(Ring.CLOSED, ring(hello(13), event(8, Kind.TEXT)))
        assertEquals(Ring.OPEN, due(1, "Mum", hello(30), event(0, Kind.TEXT)) { copy(counts = Counts.CALLS) }.ring())
    }

    @Test fun decliningOnTheSnoozeDateRestsTheRing() {
        val day = today.toEpochDay()
        val mum = due(1, "Mum", hello(20)) { copy(snoozeUntil = day, lastNotified = day - 3) }
        val returned = choose(Stage(aside = mapOf(1L to day + 1)), mum)
        assertEquals(1L, returned.id)
        assertEquals(Ring.OPEN, mum.copy(asideUntil = returned.aside[1L]).ring())
        val declined = returned.notToday(mum)
        assertEquals(Ring.NEUTRAL, mum.copy(asideUntil = declined.aside[1L]).ring())
    }

    @Test fun settingAsideAnInvitationDoesNotClaimContact() {
        val day = today.toEpochDay()
        val mum = due(1, "Mum", hello(20))
        val later = mum.copy(asideUntil = day + 1)
        assertEquals(Ring.NEUTRAL, later.ring())
        assertEquals("Mum, Reminder set aside", later.spoken())
        assertEquals(Ring.OPEN, mum.copy(asideUntil = day).ring())
        assertEquals(Ring.NEUTRAL, due(1, "Mum", hello(20)) { copy(snoozeUntil = day + 1) }.ring())
        val plan = Plan(Entry(1, 0, 0, "Lunch"), listOf(mum.person), today.plusDays(2))
        assertEquals(Ring.NEUTRAL, mum.copy(plans = listOf(plan)).ring())
        assertEquals(Ring.NEUTRAL, mum.copy(toConfirm = plan).ring())
        assertEquals(Ring.NEUTRAL, due(1, "Mum").ring())
        assertEquals(Ring.NEUTRAL, due(1, "Mum", hello(1)) { copy(goalMode = GoalMode.NONE) }.ring())
        assertEquals(Ring.NEUTRAL, due(1, "Mum", hello(1)) { copy(paused = true) }.ring())
        assertEquals(Ring.CLOSED, due(1, "Mum") { copy(everydaySince = day) }.ring())
    }

    @Test fun invitesWhoeverIsEasiestAndAfterAHelloWhoeverWaitedLongest() {
        val day = today.toEpochDay()
        val jonas = due(1, "Jonas", hello(200)); val sofie = due(2, "Sofie", hello(20)); val emil = due(3, "Emil", hello(60))
        val first = choose(Stage(), jonas, sofie, emil)
        assertEquals(2L, first.id)
        // Reached: enough for today, whoever else is due. Their ring closes once.
        val reached = choose(first, jonas, due(2, "Sofie", hello(20), hello(0)), emil)
        assertTrue(reached.quiet)
        assertEquals(Card.Closing::class, card(reached, listOf(jonas, due(2, "Sofie", hello(0)), emil))::class)
        assertEquals(Card.Quiet, card(reached.copy(closing = null), listOf(jonas, due(2, "Sofie", hello(0)), emil)))
        // The day after, the hard one; after that an easy one again.
        fun at(later: Long, id: Long, name: String, vararg e: Event) = due(id, name, *e, on = today.plusDays(later))
        val second = choose(reached, at(1, 1, "Jonas", hello(200)), at(1, 2, "Sofie", hello(0)), at(1, 3, "Emil", hello(60)))
        assertEquals(1L to true, second.id to second.hard)
        val third = choose(choose(second, at(1, 1, "Jonas", hello(-1)), at(1, 3, "Emil", hello(60))), at(2, 1, "Jonas", hello(-1)), at(2, 3, "Emil", hello(60)), at(2, 4, "Ida", hello(90)))
        assertEquals(3L to false, third.id to third.hard)
        assertEquals(day + 2, third.day)
    }

    @Test fun notTodayIsCalmAndLastsAWeek() {
        val s = arrayOf(due(1, "Mum", hello(20)), due(2, "Jonas", hello(40)))
        val no = choose(choose(Stage(), *s).notToday(s[0]), *s)
        assertEquals(Card.Quiet, card(no, s.toList()))
        fun on(later: Long, was: Stage) = open(was, due(1, "Mum", hello(20), on = today.plusDays(later)), due(2, "Jonas", hello(40), on = today.plusDays(later)))
        val next = on(1, no)
        assertEquals(2L to false, next.id to next.hard)
        // Nobody took it up for three days, so someone else gets their turn. By then only the first is left.
        val third = on(3, on(2, next))
        assertEquals(2L, third.id)
        val fourth = on(4, third)
        assertEquals(null, fourth.id)
        assertEquals(1L, on(7, fourth).id)
    }

    @Test fun aMessageReceivedClosesTheRingWithoutCeremony() {
        val mum = due(1, "Mum", hello(20)); val jonas = due(2, "Jonas", hello(40))
        val got = choose(choose(Stage(), mum, jonas), due(1, "Mum", hello(20), event(0, Kind.TEXT, Direction.IN)), jonas)
        assertEquals(Triple(true, false, null), Triple(got.quiet, got.hello, got.closing))
        // Still owed an answer: that is the easiest of all, also when it came in today.
        val owed = due(3, "Ida", hello(50), event(8, Kind.TEXT, Direction.IN).copy(source = Event.SMS))
        assertEquals(3L, choose(Stage(), mum, jonas, owed).id)
    }

    @Test fun askedForComesFirstAndPlannedNotAtAll() {
        val day = today.toEpochDay()
        val mum = due(1, "Mum", hello(20))
        assertEquals(2L, choose(Stage(), mum, due(2, "Jonas", hello(40)) { copy(snoozeUntil = day, lastNotified = day - 3, reminders = 1) }).id)
        assertEquals(null, choose(Stage(), due(1, "Mum", hello(20)) { copy(paused = true) }, due(2, "Jonas", hello(2))).id)
        // A call was wanted and a text sent: a hello for today, but the ring stays open.
        val calls = due(1, "Mum", hello(20)) { copy(counts = Counts.CALLS) }
        val sent = choose(choose(Stage(), calls), due(1, "Mum", hello(20), event(0, Kind.TEXT, Direction.OUT)) { copy(counts = Counts.CALLS) })
        assertEquals(true to null, sent.quiet to sent.closing)
        assertEquals("Mum, Time to say hello", mum.spoken())
    }

    @Test fun aHelloIsEnoughForTheDayHoweverItWasSeen() {
        fun on(d: Long, id: Long, name: String, vararg e: Event) = due(id, name, *e, on = today.plusDays(d))
        val jonas = arrayOf(hello(200)); val mum = arrayOf(hello(20))
        val first = choose(Stage(), on(0, 1, "Mum", *mum), on(0, 2, "Jonas", *jonas))
        // Called the next day, and Closer only looks afterwards.
        val called = choose(first, on(1, 1, "Mum", *mum, hello(-1)), on(1, 2, "Jonas", *jonas))
        assertEquals(Triple(1L, true, 1L), Triple(called.id, called.quiet, called.closing))
        assertEquals(2L to true, choose(called, on(2, 1, "Mum", *mum, hello(-1)), on(2, 2, "Jonas", *jonas)).let { it.id to it.hard })
        // They wrote instead: quiet too, but no ring to watch.
        val wrote = choose(first, on(1, 1, "Mum", *mum, event(-1, Kind.TEXT, Direction.IN)), on(1, 2, "Jonas", *jonas))
        assertEquals(true to null, wrote.quiet to wrote.closing)
        // To someone else than suggested, for whom it was time.
        val other = choose(first, on(0, 1, "Mum", *mum), on(0, 2, "Jonas", *jonas, hello(0)))
        assertEquals(Triple(2L, true, 2L), Triple(other.id, other.quiet, other.closing))
        // Not if it was not time yet: that is everyday life.
        assertFalse(choose(first, on(0, 1, "Mum", *mum), on(0, 3, "Ida", hello(3), hello(0))).quiet)
        // A ring nobody saw close in time is not closed for a later message.
        val late = choose(called, on(20, 1, "Mum", *mum, hello(-1)), on(20, 2, "Jonas", *jonas))
        assertEquals(null, late.closing)
    }

    @Test fun askingForSomeoneDoesNotLastForever() {
        val day = today.toEpochDay()
        fun mum(d: Long, vararg e: Event) = due(1, "Mum", *e, on = today.plusDays(d)) { copy(snoozeUntil = day, lastNotified = day - 3, reminders = 1) }
        fun jonas(d: Long) = due(2, "Jonas", hello(100), on = today.plusDays(d))
        // Reminders cannot be shown, so nothing marks it as done.
        var s = open(Stage(), mum(0, hello(120)), jonas(0))
        for (d in 1L..2) { s = open(s, mum(d, hello(120)), jonas(d)); assertEquals(1L, s.id) }
        assertEquals(2L, choose(s, mum(3, hello(120)), jonas(3)).id)
        // Answered since, and due again a round later.
        assertFalse(mum(16, hello(-1)).asked(day + 16))
    }

    @Test fun whoeverWasLeftAloneComesBackNowAndThen() {
        val day = today.toEpochDay()
        // The last reminder was on the first day, and the goal is every 30 days.
        fun mum(d: Long, vararg e: Event = arrayOf(hello(40)), change: Person.() -> Person = { this }) = due(1, "Mum", *e, on = today.plusDays(d)) { copy(goalDays = 30, reminders = 2, lastNotified = day).change() }
        var s = Stage()
        val shown = (1L..100).filter { d -> s = open(s, mum(d)); (card(s, listOf(mum(d))) is Card.Invite).also { if (it) assertFalse(shouldNotify(mum(d).person, mum(d).status, zone)) } }
        assertEquals(listOf(31L, 32, 33, 64, 65, 66, 97, 98, 99), shown)
        // Opened only now and then, they are still there: three days that were seen, not three that went by.
        var t = Stage()
        val rarely = setOf(35L, 50, 51, 90)
        val seen = (1L..95).filter { d -> t = if (d in rarely) open(t, mum(d)) else choose(t, mum(d)); d in rarely && card(t, listOf(mum(d))) is Card.Invite }
        assertEquals(listOf(35L, 50, 51, 90), seen)
        assertEquals(1 to day + 90, t.seen to t.seenOn)
        // Behind whoever has not been asked about yet.
        assertEquals(2L, choose(Stage(), mum(40), due(2, "Jonas", hello(90), on = today.plusDays(40))).id)
        // "Not today" is as long, but not once they were in touch, and a new goal starts afresh.
        val no = choose(Stage(), mum(40)).notToday(mum(40))
        assertEquals(null, choose(no, mum(69)).id)
        assertEquals(1L, choose(no, mum(70)).id)
        assertEquals(emptyMap<Long, Long>(), choose(no, mum(45, hello(-45))).aside)
        assertEquals(1L, choose(no, mum(41) { copy(reminders = 0) }).id)
        // One of the three days, until it is time for someone who has reminders left. Also after the turn of the longest silence.
        fun jonas(d: Long) = due(2, "Jonas", hello(-22), on = today.plusDays(d))
        val back = choose(choose(Stage(), mum(31), jonas(31)), mum(32), jonas(32))
        assertEquals(2L to null, back.id to back.aside[1L])
        fun ida(d: Long) = due(3, "Ida", hello(5), on = today.plusDays(d))
        val hard = choose(Stage(day + 30, 9, day + 30, hello = true, quiet = true), mum(31), ida(31))
        assertEquals(1L to true, hard.id to hard.hard)
        assertEquals(3L, choose(hard, mum(32), ida(32)).id)
        // "In 3 days", on a question after the last reminder, is still a date.
        assertEquals(1L, choose(Stage(), mum(3) { copy(snoozeUntil = day + 3) }).id)
    }

    @Test fun aClockThatWasWrongIsForgotten() {
        val day = today.toEpochDay()
        val s = choose(Stage(day + 300, 1, day + 300, aside = mapOf(2L to day + 307)), due(1, "Mum", hello(20)), due(2, "Jonas", hello(40)))
        assertEquals(listOf(day, day), listOf(s.day, s.since)); assertEquals(null, s.aside[2L])
    }

    @Test fun anOldQuestionStandsBehindAHello() {
        fun asking(daysAgo: Long) = due(1, "Anna", hello(2)).copy(toConfirm = Plan(Entry(1, 0, 0, "Lunch"), emptyList(), today.minusDays(daysAgo)))
        val mum = due(2, "Mum", hello(20))
        fun shown(vararg s: PersonState) = card(choose(Stage(), *s), s.toList()).state?.person?.name
        assertEquals(listOf("Anna", "Mum", "Anna"), listOf(shown(asking(1), mum), shown(asking(3), mum), shown(asking(3))))
    }

    @Test fun everyoneKeepsTheirPlace() =
        assertEquals(listOf("Anna", "Bo", "Aage"), listOf(due(1, "Aage") { copy(paused = true) }, due(2, "Bo", hello(90)), due(3, "Anna", hello(1))).sortedWith(byName).map { it.person.name })

    @Test fun restsAfterTheLastReminderUntilThereIsNews() {
        val now = today.toEpochDay()
        fun rests(daysAgo: Long, change: Person.() -> Person) = person().change().let { resting(it, check(it, event(daysAgo))) }
        assertTrue(rests(20) { copy(reminders = 2, lastNotified = now - 1) })
        assertTrue(rests(20) { copy(reminders = 1, lastNotified = now - 1, snoozeUntil = now + 2) })
        // While the last one is still showing, between the two, and before any.
        assertFalse(rests(20) { copy(reminders = 2, lastNotified = now) })
        assertFalse(rests(20) { copy(reminders = 1, lastNotified = now - 1) })
        assertFalse(rests(20) { this })
        // Not for good: one round of the goal, but two weeks at least and two months at most.
        assertEquals(listOf(true, false), listOf(14, 15).map { ago -> rests(40) { copy(reminders = 2, lastNotified = now - ago) } })
        assertEquals(listOf(14, 30, 60), listOf(7, 30, 365).map { restDays(person(days = it)) })
        // Due again after contact since.
        assertFalse(rests(14) { copy(reminders = 2, lastNotified = now - 20, snoozeUntil = null) })
        assertFalse(rests(1) { copy(reminders = 2, lastNotified = now - 1) })
    }

    // Birthdays

    @Test fun readsDatesAsContactCardsHoldThem() {
        val march = java.time.MonthDay.of(3, 14)
        for (t in listOf("1980-03-14", "--03-14", "19800314", "--0314", "1980-03-14T00:00:00.000Z")) assertEquals(t, march, yearlyDay(t))
        for (t in listOf("", "14/03/1980", "1980-13-14", "1980-02-31", "March")) assertEquals(t, null, yearlyDay(t))
        fun next(m: Int, d: Int, on: String) = YearlyDate("", java.time.MonthDay.of(m, d)).next(LocalDate.parse(on)).toString()
        assertEquals("2026-03-14", next(3, 14, "2026-03-14"))
        assertEquals("2027-03-14", next(3, 14, "2026-03-15"))
        assertEquals("2027-02-28", next(2, 29, "2026-12-27"))
        assertEquals("2028-02-29", next(2, 29, "2028-02-28"))
    }

    @Test fun aBirthdayTodayComesFirstUntilYouWereInTouch() {
        val dates = mapOf(1L to listOf(YearlyDate("Birthday", java.time.MonthDay.from(today))))
        fun first(vararg events: Event, change: Person.() -> Person = { this }) =
            withOccasions(listOf(row(2, "Due", event(60)), row(1, "Sofie", *events, change = change)), dates, today).let { card(chooseStage(Stage(), it), it) }.state?.person?.name
        assertEquals("Sofie", first(event(1)))
        assertEquals(null, first(event(0)))
        assertEquals("Due", first(event(1)) { copy(remindDates = false) })
        assertEquals("Due", first(event(1)) { copy(paused = true) })
        assertEquals("Sofie", first { copy(everydaySince = 0) })
    }

    @Test fun aGroupStaysOnTopUntilYouReachedWhoeverHasTheirBirthday() {
        val dates = mapOf(1L to listOf(YearlyDate("Birthday", java.time.MonthDay.from(today))))
        fun open(vararg called: Long, all: Boolean) = withOccasions(states(listOf(row(1, "Anna"), row(2, "Ben")).map { it.watched } + Watched(named(9, "Gang").copy(isGroup = true, oneForAll = all), emptyList()),
            listOf(Membership(9, 1, 0), Membership(9, 2, 0)), called.map { event(0).copy(personId = it, sourceKey = "$it") }, today, zone), dates, today).first { it.person.isGroup }.toCongratulate
        assertEquals(listOf(true, true, false, false), listOf(open(all = true), open(2, all = true), open(1, all = true), open(1, all = false)))
    }

    @Test fun theSameBirthdayOnTheLastOfFebruaryShowsOnce() {
        val feb = listOf(28, 29).map { YearlyDate("Birthday", java.time.MonthDay.of(2, it)) }
        assertEquals(1, withOccasions(listOf(row(1, "Leap")), mapOf(1L to feb), LocalDate.parse("2026-12-27")).single().occasions.size)
    }

    // Holidays

    @Test fun knowsWhenHolidaysAre() {
        fun next(h: Holiday, on: String, region: String = "") = h.next(LocalDate.parse(on), region).toString()
        assertEquals(listOf("2026-12-24", "2026-12-25", "2026-12-25"), listOf("DK", "GB", "").map { next(Holiday.CHRISTMAS, "2026-12-20", it) })
        assertEquals("2027-01-07", next(Holiday.CHRISTMAS, "2026-12-25", "RS"))
        assertEquals("2026-12-24", next(Holiday.CHRISTMAS, "2026-12-24", "DK")); assertEquals("2027-12-24", next(Holiday.CHRISTMAS, "2026-12-25", "DK"))
        assertEquals("2027-01-01", next(Holiday.NEW_YEAR, "2026-12-20"))
        assertEquals(listOf("2024-03-31", "2025-04-20", "2026-04-05", "2027-03-28", "2038-04-25"), listOf(2024, 2025, 2026, 2027, 2038).map { next(Holiday.EASTER, "$it-01-01") })
        assertEquals(listOf("2024-05-05", "2025-04-20", "2026-04-12", "2027-05-02"), listOf(2024, 2025, 2026, 2027).map { next(Holiday.EASTER, "$it-01-01", "GR") })
        assertEquals(listOf("2026-05-10", "2026-03-15", "2026-02-08", "2026-05-31"), listOf("DK", "GB", "NO", "SE").map { next(Holiday.MOTHERS_DAY, "2026-01-01", it) })
        // In France it makes way for Pentecost.
        assertEquals(listOf("2026-05-31", "2020-06-07"), listOf(2026, 2020).map { next(Holiday.MOTHERS_DAY, "$it-01-01", "FR") })
        assertEquals(listOf("2026-06-05", "2026-06-21", "2026-05-14", "2026-11-08"), listOf("DK", "US", "DE", "NO").map { next(Holiday.FATHERS_DAY, "2026-01-01", it) })
        assertEquals(listOf("2025-03-30", "2026-03-20"), listOf(2025, 2026).map { next(Holiday.EID_AL_FITR, "$it-01-01") })
        assertEquals(listOf("2025-06-06", "2026-05-27"), listOf(2025, 2026).map { next(Holiday.EID_AL_ADHA, "$it-01-01") })
        assertEquals(listOf("2024-12-26", "2025-12-15", "2026-12-05", "2027-12-25", "2028-12-13", "2029-12-02", "2030-12-21", "2031-12-10", "2032-11-28", "2033-12-17", "2034-12-07", "2035-12-26"), (2024..2035).map { next(Holiday.HANUKKAH, "$it-01-01") })
        // Always there, never in the past, and on the day itself it is today.
        for (h in Holiday.entries) for (d in 0L..4000 step 7) LocalDate.of(2026, 1, 1).plusDays(d).let { on ->
            val next = h.next(on, "DK"); assertTrue("$h $on", next >= on && next <= on.plusDays(400)); assertEquals(next, h.next(next, "DK")) }
    }

    private fun greeting(states: List<PersonState>, on: LocalDate, dates: Map<Long, List<YearlyDate>> = emptyMap(), skipped: Set<Long> = emptySet()) =
        withOccasions(states.map { s -> s.copy(status = s.status.copy(today = on)) }, dates, on, "US", skipped)
    private val christmas = LocalDate.of(2026, 12, 25)
    private fun onChristmas(id: Long, name: String, change: Person.() -> Person = { this }) = row(id, name) { greetOn(Holiday.CHRISTMAS, true).change() }

    @Test fun holidaysAreOnlyForWhoeverTheyWereChosenFor() {
        val states = greeting(listOf(onChristmas(1, "Mum"), row(2, "Bo"), onChristmas(3, "Paused") { copy(paused = true) }, onChristmas(4, "Daily") { copy(everydaySince = 0, remindDates = false) }), christmas)
        assertEquals(mapOf(Holiday.CHRISTMAS to listOf("Daily", "Mum")), toGreet(states).mapValues { (_, v) -> v.map { it.person.name } })
        assertEquals("Christmas", states.first().note())
        // Not for a week before, as with birthdays.
        assertEquals(null, greeting(listOf(onChristmas(1, "Mum")), christmas.minusDays(1)).single().near)
    }

    @Test fun birthdaysComeBeforeHolidaysAndOnlyOneOfThemIsAsked() {
        val dates = mapOf(2L to listOf(YearlyDate("Birthday", java.time.MonthDay.from(christmas))))
        val states = greeting(listOf(onChristmas(1, "Mum"), onChristmas(2, "Sofie")), christmas, dates)
        assertEquals("It's Sofie's birthday", (card(Stage(), states) as Card.Congratulate).occasion.headline())
        assertEquals(listOf("Mum"), toGreet(states)[Holiday.CHRISTMAS]!!.map { it.person.name })
        val left = greeting(listOf(onChristmas(1, "Mum"), onChristmas(3, "Zoe")), christmas, skipped = setOf(1))
        assertEquals("It's Christmas. Say hello to Zoe", (card(Stage(), left) as Card.Congratulate).occasion.headline())
        assertEquals(emptyMap<Holiday, Any>(), toGreet(greeting(listOf(onChristmas(1, "Mum")), christmas, skipped = setOf(1))))
    }

    @Test fun aGroupIsGreetedOnce() {
        fun all(group: Boolean, member: Boolean, solo: Boolean = false) = greeting(states(listOf(row(1, "Anna") { copy(solo = solo).greetOn(Holiday.CHRISTMAS, member) }, row(2, "Ben")).map { it.watched } +
            Watched(named(9, "Gang").copy(isGroup = true).greetOn(Holiday.CHRISTMAS, group), emptyList()), listOf(Membership(9, 1, 0), Membership(9, 2, 0)), emptyList(), today, zone), christmas)
        fun asked(s: List<PersonState>) = toGreet(s)[Holiday.CHRISTMAS].orEmpty().map { it.person.name }
        assertEquals(listOf("Gang"), asked(all(group = true, member = false)))
        assertEquals(listOf("Gang"), asked(all(group = true, member = true)))
        assertEquals(listOf("Anna", "Gang"), asked(all(group = true, member = true, solo = true)))
        // Chosen for one of them alone, it shows on the row they share.
        val one = all(group = false, member = true)
        assertEquals(listOf("Anna"), asked(one))
        assertEquals("It's Christmas. Say hello to Anna", (card(Stage(), one) as Card.Congratulate).let { assertEquals("Gang", it.state.person.name); it.occasion.headline() })
        assertEquals(1, all(group = true, member = true).first { it.person.isGroup }.occasions.size)
        assertFalse(Holiday.MOTHERS_DAY in one.first { it.person.isGroup }.person.holidayChoices())
    }

    @Test fun everyoneInAGroupGetsTheirTurn() {
        val called = Event(personId = 1, kind = Kind.CALL, channel = Channel.ANY, direction = Direction.OUT, time = christmas.atTime(9, 0).atZone(zone).toInstant().toEpochMilli(), source = Event.MANUAL, sourceKey = "c")
        fun gang(events: List<Event>) = withOccasions(states(listOf(onChristmas(1, "Anna"), onChristmas(2, "Ben")).map { it.watched } +
            Watched(named(9, "Gang").copy(isGroup = true), emptyList()), listOf(Membership(9, 1, 0), Membership(9, 2, 0)), events, christmas, zone), emptyMap(), christmas)
        fun asked(s: List<PersonState>) = (card(Stage(), s) as? Card.Congratulate)?.occasion?.person?.name
        assertEquals("Anna", asked(gang(emptyList())))
        assertEquals("Ben", asked(gang(listOf(called))))
        assertEquals(null, asked(gang(listOf(called, called.copy(personId = 2)))))
    }

    @Test fun aPausedGroupDoesNotGreetForItsPeople() {
        val people = listOf(onChristmas(1, "Anna"), row(2, "Ben"), row(3, "Cleo")).map { it.watched }
        val groups = listOf(named(8, "Choir").copy(isGroup = true, paused = true).greetOn(Holiday.CHRISTMAS, true), named(9, "Gang").copy(isGroup = true)).map { Watched(it, emptyList()) }
        val all = greeting(states(people + groups, listOf(Membership(8, 1, 0), Membership(8, 2, 0), Membership(9, 1, 0), Membership(9, 3, 0)), emptyList(), today, zone), christmas)
        assertEquals(listOf("Anna"), toGreet(all)[Holiday.CHRISTMAS].orEmpty().map { it.person.name })
    }

    @Test fun aDateOnTheCardWithTheSameNameDoesNotHideAHoliday() {
        val dates = mapOf(1L to listOf(YearlyDate("Christmas", java.time.MonthDay.from(christmas), named = true)))
        assertEquals(listOf("Mum"), toGreet(greeting(listOf(onChristmas(1, "Mum") { copy(remindDates = false) }), christmas, dates))[Holiday.CHRISTMAS].orEmpty().map { it.person.name })
    }

    @Test fun shorteningNamesLeavesNobodyOut() {
        val couple = row(1, "Emil Holm & Sofie") { copy(isGroup = true) }
        assertEquals("Emil Holm & Sofie, Jonas & Mum", joinPeople(listOf(couple, row(2, "Jonas Berg"), row(3, "Mum"))))
    }

    @Test fun offersWhatWasChosenMost() {
        val some = listOf(listOf(Holiday.EASTER, Holiday.CHRISTMAS), listOf(Holiday.CHRISTMAS, Holiday.MOTHERS_DAY), listOf(Holiday.MOTHERS_DAY))
            .map { it.fold(person()) { p, h -> p.greetOn(h, true) } }
        assertEquals(listOf(Holiday.CHRISTMAS, Holiday.EASTER), usualHolidays(some))
        assertEquals(emptyList<Holiday>(), usualHolidays(listOf(person())))
        // One from a newer version survives a change here.
        assertEquals("SOMEDAY,EASTER", person().copy(holidays = "SOMEDAY").greetOn(Holiday.EASTER, true).holidays)
    }

    // Calendar

    private fun entry(title: String, inDays: Long, vararg emails: String, id: Long = 1): Entry {
        val at = today.plusDays(inDays).atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
        return Entry(id, at, at + 3_600_000, title, emails.toSet())
    }
    private val noon = today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    private fun row(id: Long, name: String, vararg events: Event, email: String? = null, change: Person.() -> Person = { this }) = named(id, name).change().let { p ->
        PersonState(Watched(p, listOfNotNull(email?.let { identity(id, IdentityKind.EMAIL, it, Origin.CONTACTS) })), events.toList(), status(p, events.toList(), today, zone), zone) }
    private fun inTitle(title: String, vararg people: PersonState) = withPlans(people.toList(), Agenda(listOf(entry(title, 2))), noon).filter { it.plans.isNotEmpty() }.map { it.person.name }

    @Test fun findsWhoAnEntryIsAbout() {
        val sofie = row(1, "Sofie Berg"); val jonas = row(2, "Jonas"); val other = row(3, "Sofie Holm"); val bo = row(4, "Bo")
        assertEquals(listOf("Sofie Berg"), inTitle("Middag med sofie", sofie, jonas, bo))
        assertEquals(listOf("Sofie Berg", "Jonas"), inTitle("Dinner: Sofie/Jonas", sofie, jonas, bo))
        assertEquals(emptyList<String>(), inTitle("Sofies fødselsdag, boligmøde", sofie, jonas, bo))
        // Two called Sofie: only a full name says which.
        assertEquals(emptyList<String>(), inTitle("Lunch Sofie", sofie, other))
        assertEquals(listOf("Sofie Holm"), inTitle("Lunch Sofie Holm", sofie, other))
        val invited = withPlans(listOf(row(1, "Sofie Berg", email = "Sofie@Example.com"), jonas), Agenda(listOf(entry("Coffee", 1, "sofie@example.com"))), noon)
        assertEquals(listOf(true, false), invited.map { it.plans.isNotEmpty() })
    }

    @Test fun aPlanSoonEnoughTakesThePlaceOfAReminder() {
        fun planned(inDays: Long) = withPlans(listOf(row(1, "Sofie", event(20))), Agenda(listOf(entry("Sofie", inDays))), noon).single()
        assertNotNull(planned(3).planned)
        assertNotNull(planned(10).planned)
        assertNull(planned(11).planned)
        assertEquals(1, planned(11).plans.size)
    }

    @Test fun asksOnceItIsOverUnlessTheyMetSince() {
        fun ask(vararg events: Event, inDays: Long = -2, change: Person.() -> Person = { this }) =
            withPlans(listOf(row(1, "Sofie", *events, change = change)), Agenda(listOf(entry("Sofie", inDays))), noon).single().toConfirm != null
        fun met(ago: Long) = event(ago, Kind.MEET, Direction.UNKNOWN)
        assertTrue(ask()); assertTrue(ask(met(3))); assertTrue(ask(event(1)))
        assertFalse(ask(met(2))); assertFalse(ask(met(1)))
        assertFalse(ask(inDays = 0))
        assertFalse(ask { copy(paused = true) }); assertFalse(ask { copy(everydaySince = 0) }); assertFalse(ask { copy(seenUntil = today.toEpochDay()) })
    }

    @Test fun aChosenEntryNeedsNoNameInIt() {
        val e = entry("Ferry", 3).copy(allDay = true)
        val all = group(named(1, "Sofie"), named(2, "Jonas"), named(3, "Emil").copy(everydaySince = 0), oneForAll = false, events = emptyList()).values.toList()
        fun next(vararg answers: Pair<Long, Long>, about: Entry = e) = withPlans(all, Agenda(listOf(about), answers.associate { (id, v) -> Agenda.aboutKey(1, id) to v }), noon).mapNotNull { s -> s.plans.firstOrNull()?.let { s.person.id to it.with.map { w -> w.id }.toSet() } }.toMap()
        assertEquals(emptyMap<Long, Set<Long>>(), next())
        assertEquals(mapOf(1L to setOf(1L)), next(1L to 1L))
        assertEquals(setOf(1L, 2L, 3L), next(9L to 1L)[9])
        assertEquals(setOf(3L), next(3L to 1L)[3])
        // Named, but the user said it is about someone else.
        val named = entry("Sofie and Jonas", 3)
        assertEquals(setOf(1L, 2L, 9L), next(about = named).keys)
        assertEquals(mapOf(2L to setOf(2L)), next(1L to 0L, about = named))
    }

    /** "Bo 17:00" was a video call, most likely. */
    @Test fun fromAfarACallIsAnAnswerToo() {
        fun ask(afar: Boolean, kind: Kind) = withPlans(listOf(row(1, "Sofie", event(1, kind)) { copy(afar = afar) }), Agenda(listOf(entry("Sofie", -2))), noon).single().toConfirm != null
        assertTrue(ask(false, Kind.CALL)); assertFalse(ask(false, Kind.MEET))
        assertFalse(ask(true, Kind.CALL)); assertFalse(ask(true, Kind.MEET)); assertTrue(ask(true, Kind.TEXT))
        assertEquals("Were you in touch with Sofie?", named(1, "Sofie").copy(afar = true).askedAbout("Sofie"))
        assertEquals("Did you meet Sofie?", named(1, "Sofie").copy(afar = true, everydaySince = 1).askedAbout("Sofie"))
    }

    @Test fun aNoCountsForTheGroupAndForEarlierDates() {
        fun ask(oneForAll: Boolean, vararg answers: Pair<String, Long>) = withPlans(group(named(1, "Sofie"), named(2, "Jonas"), named(3, "Emil"), oneForAll = oneForAll, events = emptyList()).values.toList(),
            Agenda(listOf(entry("Sofie and Jonas", -9), entry("Sofie and Jonas", -2)), answers.toMap()), noon).associate { it.person.id to it.toConfirm }
        val no = Agenda.notMetKey(1, 1) to entry("", -2).begin
        assertNotNull(ask(false)[9])
        ask(false, no).let { assertNull(it[9]); assertNull(it[1]); assertNotNull(it[2]) }
        assertEquals(listOf("Jonas"), ask(true, no)[9]!!.with.map { it.name })
        // Chosen for the group, but not with Sofie.
        assertEquals(setOf(2L, 3L), ask(false, Agenda.aboutKey(1, 9) to 1L, Agenda.aboutKey(1, 1) to 0L)[9]!!.with.map { it.id }.toSet())
    }

    @Test fun aHolidayTogetherLastsUntilItsLastDay() {
        fun utc(ago: Long) = today.minusDays(ago).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        val e = Entry(1, utc(14), utc(0), "Crete", allDay = true)
        assertEquals(today.minusDays(14), e.date(zone))
        assertEquals(today.minusDays(1), java.time.Instant.ofEpochMilli(e.metAt(zone)).atZone(zone).toLocalDate())
    }

    @Test fun aCircleNeedsTwoInTheCalendarToo() {
        fun plans(title: String, oneForAll: Boolean, name: String = "") = withPlans(group(named(1, "Sofie"), named(2, "Jonas"), named(3, "Emil"), oneForAll = oneForAll,
            change = { copy(name = name) }, events = emptyList()).values.toList(), Agenda(listOf(entry(title, 1))), noon).first { it.person.isGroup }.plans.firstOrNull()?.with?.map { it.id }?.toSet()
        assertNull(plans("Sofie", false))
        assertEquals(setOf(1L), plans("Sofie", true))
        assertEquals(setOf(1L, 2L), plans("Sofie and Jonas", false))
        assertEquals(setOf(1L, 2L, 3L), plans("Dinner with the Bergs", false, "The Bergs"))
    }

    @Test fun namesStayShort() {
        assertEquals("Sofie, Jonas & Emil", joinNames(listOf("Sofie", "Jonas", "Emil")))
        assertEquals("Sofie, Jonas & 2 more", joinNames(listOf("Sofie", "Jonas", "Emil", "Bo")))
        assertEquals("Sofie & Jonas", joinNames(listOf("Sofie Kristensen", "Jonas Kristensen")))
        assertEquals("Aunt Rose & Uncle Bo", joinNames(listOf("Aunt Rose", "Uncle Bo")))
    }

    @Test fun relaxingGivesALongerGoalAndRest() {
        assertEquals(listOf(14, 30, 60, 90, 180, 365, 365), listOf(7, 14, 30, 60, 90, 180, 800).map(::relaxedDays))
        val p = person(days = 14).copy(reminders = 2, lastNotified = today.toEpochDay() - 1)
        assertEquals(30 to null, relax(p, listOf(event(20)), today, zone).let { it.goalDays to it.snoozeUntil })
        val rested = relax(p, listOf(event(50)), today, zone)
        assertEquals(today.toEpochDay() + 30, rested.snoozeUntil)
        fun on(day: Long) = shouldNotify(rested, status(rested, listOf(event(50)), today.plusDays(day), zone), zone)
        assertEquals(listOf(false, false, true), listOf(0L, 29L, 30L).map(::on))
        val late = relax(p.copy(lastNotified = today.toEpochDay() - 23), listOf(event(40)), today, zone)
        assertFalse(shouldNotify(late, status(late, listOf(event(40)), today, zone), zone))
    }

    @Test fun pausedIsNeverDue() = assertNull(check(person().copy(paused = true), event(900)).due)

    @Test fun knowsWhoWroteLast() {
        assertTrue(check(person(), event(1, Kind.TEXT, Direction.IN), event(2)).theyWroteLast)
        assertFalse(check(person(), event(1, Kind.TEXT), event(2, Kind.TEXT, Direction.IN)).theyWroteLast)
        assertFalse(check(person(), event(1, Kind.CALL, Direction.IN)).theyWroteLast)
    }

    @Test fun warmsUpWithSomeoneCurrentAfterALongSilence() {
        val mum = person().copy(name = "Mum") to check(person(), event(120))
        fun other(id: Long, vararg e: Event, paused: Boolean = false) = person().copy(id = id, paused = paused) to check(person(), *e)
        assertEquals(3L, warmUp(mum.first, listOf(mum, other(2, event(9)), other(3, event(2)), other(4, event(1), paused = true)))?.id)
        assertNull(warmUp(mum.first, listOf(mum, other(2, event(60)))))
        assertNull(warmUp(mum.first, listOf(mum, other(2, event(3)), other(3, event(0)))))
        assertNotNull(warmUp(mum.first, listOf(mum, other(2, event(3)), other(3, event(0, Kind.TEXT, Direction.IN)))))
        assertNotNull(warmUp(mum.first, listOf(mum.first to check(mum.first.copy(created = 0)), other(2, event(3)))))
        val recent = person() to check(person(), event(40))
        assertNull(warmUp(recent.first, listOf(recent, other(2, event(3)))))
    }

    @Test fun phoneNumbersCompareAcrossFormats() {
        assertTrue(samePhone("+45 12 34 56 78", "12345678"))
        assertTrue(samePhone("004512345678", "+4512345678"))
        assertTrue(samePhone("07911 123456", "+44 7911 123456"))
        assertTrue(samePhone("+44 (0)7911 123456", "+447911123456"))
        assertTrue(samePhone("+44 (0)7911 123456", "07911123456"))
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
        assertNull(match(all, seen("Mum", uri = "tel:55555555")))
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

    @Test fun goalsReadAsPeopleSayThem() =
        assertEquals(listOf("Every other week", "Every 10 days", "Twice a year"), listOf(14, 10, 180).map { person(days = it).goalText() })

    @Test fun historyIsOneRowADayWithQuietMonthsInBetween() {
        val day = java.time.LocalDate.of(2026, 12, 20)
        fun at(date: java.time.LocalDate, kind: Kind, way: Direction, id: Long) = Event(id = id, personId = 1, kind = kind, channel = Channel.PHONE, direction = way,
            time = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli(), source = "x", sourceKey = "$id")
        val events = listOf(
            at(day, Kind.TEXT, Direction.IN, 1), at(day, Kind.CALL, Direction.OUT, 2), at(day, Kind.MEET, Direction.UNKNOWN, 3),
            at(day.minusMonths(3), Kind.TEXT, Direction.IN, 4), at(day.minusMonths(3), Kind.TEXT, Direction.OUT, 5),
            at(day.minusMonths(12), Kind.CALL, Direction.IN, 6), at(day.minusMonths(12).minusDays(1), Kind.CALL, Direction.IN, 7))
        fun of(e: List<Event>, everydaySince: java.time.LocalDate? = null) = Person(id = 1, name = "Mum", created = 0, everydaySince = everydaySince?.toEpochDay()).let { PersonState(Watched(it, emptyList()), e, status(it, e, day, zone), zone).history() }
        val all = of(events)
        assertEquals(13, all.size)
        assertEquals(listOf(1, 0, 0, 1), all.take(4).map { it.second.size })
        assertEquals(listOf("Met up", "Messaged", "They called"), all.flatMap { it.second }.map { it.describe() })
        // The whole year, also before the oldest contact, but nothing at all if that was too long ago.
        assertEquals(13, of(events.take(5)).size)
        assertEquals(listOf("December 2026", "October to November 2026", "September 2026", "January to August 2026", "December 2025"), all.stretches().map { monthsName(it.from, it.to) })
        assertEquals("December 2025 to August 2026", of(events.take(5)).stretches().last().let { monthsName(it.from, it.to) })
        // Quiet months with someone seen every day are left out.
        assertEquals(1, of(events.take(3), day.minusMonths(2)).size)
        assertEquals(0, of(events.takeLast(1)).size)
    }

    @Test fun theSkyIsAboutTheRhythmYouChose() {
        val kept = ladderOf(*every(20, Kind.CALL))
        val lost = ladderOf(event(200))
        // Two can fill it as well as sixteen, and more contact than asked for adds nothing.
        assertEquals(1f, sky(List(2) { kept })!!, 0f)
        assertEquals(1f, sky(List(16) { kept })!!, 0f)
        assertEquals(1f, sky(listOf(ladderOf(*every(2, Kind.MEET))))!!, 0f)
        assertEquals(0f, sky(listOf(lost))!!, 0f)
        assertEquals(0.5f, sky(listOf(kept, lost))!!, 0f)
        // Nor is it harder with a long goal, though nothing older than a year is known.
        assertEquals(1f, sky(listOf(ladderOf(event(20), event(190), event(350)) { copy(goalDays = 180) }))!!, 0f)
        // A hello shows right away, and one late round hardly does.
        assertTrue(sky(listOf(ladderOf(event(0), event(200))))!! >= 0.5f)
        assertTrue(sky(listOf(ladderOf(event(1), *every(20, Kind.CALL).drop(2).toTypedArray())))!! > 0.9f)
        // Whoever rests, has no rhythm or was just added does not make it darker.
        assertEquals(1f, sky(listOf(kept, ladderOf(event(200)) { copy(paused = true) }, ladderOf(event(200)) { copy(goalMode = GoalMode.NONE) },
            ladderOf(event(200)) { copy(created = today.toEpochDay() - 3) }, ladderOf { copy(created = today.toEpochDay()) }))!!, 0f)
        assertNull(sky(listOf(ladderOf { copy(created = today.toEpochDay()) })))
        // Nothing was stored while they were seen every day. That was no silence, neither right after nor later.
        assertEquals(1f, sky(listOf(ladderOf { copy(seenUntil = today.toEpochDay()) }))!!, 0f)
        assertEquals(1f, sky(listOf(ladderOf(event(5)) { copy(seenUntil = today.toEpochDay() - 20) }))!!, 0f)
    }

    @Test fun aQuietDaySaysSomethingTrueOrNothing() {
        fun who(id: Long, name: String, vararg e: Event, change: Person.() -> Person = { this }): PersonState {
            val p = person(days = 14).copy(id = id, name = name).change()
            return e.map { it.copy(personId = id) }.let { PersonState(Watched(p, emptyList()), it, status(p, it, today, zone), zone) }
        }
        fun day(ago: Long) = today.minusDays(ago).dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)
        fun plan(title: String, inDays: Long) = Plan(entry(title, inDays), emptyList(), today.plusDays(inDays))
        assertNull(quietLine(emptyList()))
        assertEquals("You talked with Mum today", quietLine(listOf(who(1, "Mum", event(0)))))
        assertEquals("You saw Mum yesterday", quietLine(listOf(who(1, "Mum", event(1, Kind.MEET)))))
        assertEquals("You did something for Mum on ${day(6)}", quietLine(listOf(who(1, "Mum", event(6, Kind.DO)))))
        assertNull(quietLine(listOf(who(1, "Mum", event(7, Kind.MEET)))))
        // The nearest day, and of one day what mattered most.
        assertEquals("You talked with Bo yesterday", quietLine(listOf(who(1, "Mum", event(3, Kind.DO)), who(2, "Bo", event(1)))))
        assertEquals("You saw Mum yesterday", quietLine(listOf(who(2, "Bo", event(1)), who(1, "Mum", event(1, Kind.MEET)))))
        // The same visit is told once, with everyone who was there.
        assertEquals("You saw Mum & Bo yesterday", quietLine(listOf(who(1, "Mum", event(1, Kind.MEET)), who(2, "Bo", event(1, Kind.MEET)))))
        // Nothing that asks for something: no messages, and nobody it is time for, or who is paused or seen anyway.
        assertNull(quietLine(listOf(who(1, "Mum", event(1, Kind.TEXT, Direction.IN)))))
        assertNull(quietLine(listOf(who(1, "Mum", event(5)) { copy(goalDays = 3) })))
        assertNull(quietLine(listOf(who(1, "Mum", event(1)) { copy(paused = true) }, who(2, "Bo", event(1, Kind.MEET)) { copy(everydaySince = 0) })))
        // What is ahead goes first when it is as near, in the user's own words.
        val mum = who(1, "Mum", event(1, Kind.MEET))
        assertEquals("Dinner with Mum tomorrow", quietLine(listOf(mum.copy(plans = listOf(plan(" Dinner with Mum ", 1))))))
        assertEquals("You saw Mum yesterday", quietLine(listOf(mum.copy(plans = listOf(plan("Dinner with Mum", 2))))))
        assertEquals("Cabin with Mum today", quietLine(listOf(mum.copy(plans = listOf(plan("Cabin with Mum", -2))))))
        assertEquals("You saw Mum yesterday", quietLine(listOf(mum.copy(plans = listOf(plan("Mum ".repeat(12), 0), plan("", 0))))))
        // With a plan there is nothing left to ask of the user, even if it was time.
        assertEquals("Dinner with Mum tomorrow", quietLine(listOf(who(1, "Mum", event(40)).copy(plans = listOf(plan("Dinner with Mum", 1))))))
        assertNull(quietLine(listOf(who(1, "Mum").copy(plans = listOf(plan("Dinner with Mum", 7))))))
    }

    @Test fun aGroupIsNamedOnceOnAQuietDay() {
        val anna = Person(id = 1, name = "Anna", goalDays = 14, created = today.toEpochDay(), solo = true); val bo = anna.copy(id = 2, name = "Bo", solo = false); val cy = bo.copy(id = 3, name = "Cy")
        val group = Person(id = 9, name = "The Bergs", goalDays = 14, created = today.toEpochDay(), isGroup = true)
        fun line(vararg there: Long) = quietLine(states(listOf(anna, bo, cy, group).map { Watched(it, emptyList()) }, listOf(1L, 2L, 3L).map { Membership(9, it, 0) },
            there.map { event(1, Kind.MEET).copy(personId = it, source = Event.MANUAL) }, today, zone).filter { it.listed })
        assertEquals("You saw The Bergs yesterday", line(1, 2, 3))
        assertEquals("You saw Anna & Bo yesterday", line(1, 2))
    }

    /** Someone in the app for long, with these moments of contact. */
    private fun ladderOf(vararg e: Event, change: Person.() -> Person = { this }): PersonState {
        val p = person(days = 30).copy(created = today.toEpochDay() - 400).change()
        return PersonState(Watched(p, emptyList()), e.toList(), status(p, e.toList(), today, zone), zone)
    }
    private fun every(days: Int, kind: Kind, until: Int = 360, direction: Direction = Direction.UNKNOWN) =
        (1L..until step days.toLong()).map { event(it, kind, direction) }.toTypedArray()

    @Test fun howOftenIsAboutNow() {
        fun often(vararg e: Event) = ladderOf(*e).often(Kind.TEXT)
        assertEquals(Often.NEVER, often())
        assertEquals(Often.ONCE, often(event(300, Kind.TEXT)))
        assertEquals(Often.YEARLY, often(*every(60, Kind.TEXT)))
        assertEquals(Often.MONTH, often(*every(30, Kind.TEXT)))
        assertEquals(Often.MONTHLY, often(*every(12, Kind.TEXT)))
        assertEquals(Often.WEEK, often(*every(7, Kind.TEXT)))
        assertEquals(Often.WEEKLY, often(*every(3, Kind.TEXT)))
        assertEquals(Often.DAILY, often(*every(1, Kind.TEXT)))
        // Much of it, but long ago. And several on one day are one time.
        assertEquals(Often.YEARLY, often(*(200L..300).map { event(it, Kind.TEXT) }.toTypedArray()))
        assertEquals(Often.ONCE, often(event(5, Kind.TEXT), event(5, Kind.TEXT), event(5, Kind.TEXT)))
    }

    @Test fun theLadderIsClimbedOneStepAtATime() {
        val writing = every(14, Kind.TEXT)
        assertEquals(Step(Kind.CALL, false), ladderOf(*writing).step())
        // Just begun with, so it settles first.
        assertNull(ladderOf(*writing, event(10)).step())
        assertEquals(Step(Kind.CALL, true), ladderOf(*writing, event(70)).step())
        val calling = writing + every(40, Kind.CALL)
        assertEquals(Step(Kind.MEET, false), ladderOf(*calling).step())
        assertNull(ladderOf(*writing, *every(10, Kind.CALL, 50)).step())
        assertEquals(Step(Kind.DO, false), ladderOf(*calling, *every(50, Kind.MEET)).step())
        assertNull(ladderOf(*calling, *every(50, Kind.DO)).step())
        // A card once a year: a hello in between.
        assertEquals(Step(Kind.TEXT, true), ladderOf(event(100, Kind.TEXT, Direction.UNKNOWN)) { copy(goalDays = 180) }.step())
    }

    @Test fun aLongSilenceStartsTheLadderOver() {
        fun text(vararg days: Long, direction: Direction = Direction.UNKNOWN) = days.map { event(it, Kind.TEXT, direction) }.toTypedArray()
        // Only just back in touch.
        assertNull(ladderOf(*text(0, 200, 300)).step())
        assertNull(ladderOf(*text(0, 200, 214, 228, 242, 256, 270, 284, 300)).step())
        assertNull(ladderOf(*text(0), event(150)).step())
        // It takes a few times, and a while.
        assertNull(ladderOf(*text(0, 20, 40, 60, 80, 300)).step())
        assertNull(ladderOf(*text(0, 40, 95, 300)).step())
        assertEquals(Step(Kind.CALL, false), ladderOf(*text(0, 30, 60, 95, 300)).step())
        // A call from before the silence is no shortcut.
        assertNull(ladderOf(*text(0, 30, 60), event(150)).step())
        // Calls from before the silence do not lead on to meeting.
        assertEquals(Step(Kind.CALL, false), ladderOf(*text(0, 30, 60, 95), event(200), event(220), event(240), event(260)).step())
        // Nor does an answer from back then count as one now.
        assertNull(ladderOf(*text(0, 30, 60, 95, direction = Direction.OUT), *text(300, direction = Direction.IN)).step())
        // It counts from their first answer, not from the first try.
        assertNull(ladderOf(*text(30, 60, 95, direction = Direction.OUT), *text(0, direction = Direction.IN)).step())
        assertEquals(Step(Kind.CALL, false), ladderOf(*text(0, 30, 60, direction = Direction.OUT), *text(95, direction = Direction.IN)).step())
        // A first hello alone does not bring back a call from before, however long ago it was.
        assertEquals(Step(Kind.TEXT, true), ladderOf(*text(60), event(310)) { copy(goalDays = 120) }.step())
        // Nor does a visit from back then skip the calls, not even right after the first one.
        assertNull(ladderOf(*text(0, 30, 60), event(200, Kind.MEET)).step())
        assertNull(ladderOf(*text(0, 30, 60, 95), event(1), event(200, Kind.MEET)).step())
        assertEquals(Step(Kind.CALL, false), ladderOf(*text(0, 30, 60, 95), event(200, Kind.MEET)).step())
        assertNull(ladderOf(*text(0, 30, 60, 95), event(10), event(70), event(200, Kind.MEET)).step())
        assertEquals(Step(Kind.MEET, false), ladderOf(*text(0, 30, 60, 95), event(10), event(35), event(65), event(92), event(200, Kind.MEET)).step())
        // Rarely in touch by choice is no silence.
        assertEquals(Step(Kind.CALL, false), ladderOf(*text(0, 110, 220, 330)) { copy(goalDays = 90) }.step())
    }

    @Test fun newRungsJoinTheOldOnes() {
        val writing = every(14, Kind.TEXT)
        fun calls(vararg days: Long) = days.map { event(it) }.toTypedArray()
        // Once more, until there were four.
        assertEquals(Step(Kind.CALL, true), ladderOf(*writing, *calls(60, 125, 190)).step())
        assertNull(ladderOf(*writing, *calls(59, 125, 190)).step())
        assertEquals(Step(Kind.MEET, false), ladderOf(*writing, *calls(2, 60, 125, 190)).step())
        assertEquals(Step(Kind.MEET, true), ladderOf(*writing, *every(40, Kind.CALL), event(70, Kind.MEET), event(140, Kind.MEET), event(210, Kind.MEET)).step())
        assertNull(ladderOf(*writing, *every(40, Kind.CALL), event(10, Kind.MEET)).step())
        // Writing and meeting: calls can join in between.
        assertEquals(Step(Kind.CALL, false), ladderOf(*writing, *every(40, Kind.MEET)).step())
        assertEquals(Step(Kind.CALL, false), ladderOf(*writing, event(150, Kind.MEET)).step())
        // But nobody who simply meets, or hardly ever writes, is told to call.
        assertEquals(Step(Kind.DO, false), ladderOf(*every(30, Kind.MEET), event(10, Kind.TEXT)).step())
        // What is at the top stays rare.
        assertEquals(Step(Kind.DO, true), ladderOf(*every(30, Kind.MEET), event(75, Kind.DO), event(200, Kind.DO)).step())
        assertNull(ladderOf(*every(30, Kind.MEET), event(75, Kind.DO), event(140, Kind.DO), event(200, Kind.DO)).step())
    }

    @Test fun noStepWhereItWouldBeForced() {
        val writing = every(14, Kind.TEXT)
        assertNull(ladderOf(*writing) { copy(climb = false) }.step())
        assertNull(ladderOf(*writing) { copy(paused = true) }.step())
        assertNull(ladderOf(*writing) { copy(everydaySince = 1) }.step())
        assertNull(ladderOf(*writing) { copy(goalMode = GoalMode.NONE) }.step())
        assertNull(ladderOf().step())
        // They never answer.
        assertNull(ladderOf(*every(14, Kind.TEXT, direction = Direction.OUT)).step())
        assertNull(ladderOf(event(100, Kind.TEXT, Direction.OUT)) { copy(goalDays = 180) }.step())
        // After a long silence a first word is enough.
        assertNull(ladderOf(*(100L..300 step 14).map { event(it, Kind.TEXT, Direction.UNKNOWN) }.toTypedArray()).step())
    }

    @Test fun noMeetingIsSuggestedWithOneAheadOrRightAfterSeeingEachOtherEveryDay() {
        val calling = every(14, Kind.TEXT) + every(40, Kind.CALL)
        fun ahead(s: PersonState, days: Long) = s.copy(plans = listOf(Plan(Entry(1, 0, 0, "Lunch"), listOf(s.person), today.plusDays(days))))
        assertEquals(Step(Kind.MEET, false), ladderOf(*calling).step())
        // Further ahead than the goal, so there can still be a hello before it.
        ahead(ladderOf(*calling), 45).let { assertNull(it.planned); assertNull(it.step()) }
        assertEquals(Step(Kind.CALL, false), ahead(ladderOf(*every(14, Kind.TEXT)), 45).step())
        assertNull(ladderOf(*calling) { copy(seenUntil = today.toEpochDay() - 20) }.step())
        assertEquals(Step(Kind.MEET, false), ladderOf(*calling) { copy(seenUntil = today.toEpochDay() - 380) }.step())
    }

    @Test fun fromAfarNobodyIsAskedToMeet() {
        val writing = every(14, Kind.TEXT)
        val calling = writing + every(40, Kind.CALL)
        fun step(vararg e: Event) = ladderOf(*e) { copy(afar = true) }.step()
        assertEquals(Step(Kind.CALL, false), step(*writing))
        assertEquals(Step(Kind.DO, false), step(*calling))
        assertEquals("It could be a letter, a parcel, or something small you thought of.", step(*calling)!!.explain(afar = true))
        // A visit last summer is not asked for again, and does not hide what is next.
        assertEquals(Step(Kind.MEET, true), ladderOf(*calling, event(150, Kind.MEET)).step())
        assertEquals(Step(Kind.DO, false), step(*calling, event(150, Kind.MEET)))
        assertEquals(Step(Kind.CALL, false), step(*writing, event(150, Kind.MEET)))
        assertNull(step(*every(30, Kind.MEET)))
        // A call on the day of a visit is still a call.
        assertEquals(Step(Kind.CALL, true), step(*writing, event(150, Kind.MEET), event(150)))
        // Nor is it the goal, which only rests. A goal of calls stays.
        val visits = person(counts = Counts.VISITS).copy(name = "Mum", afar = true)
        assertEquals("Say hello to Mum", visits.reminderTitle())
        assertEquals(9, check(visits, event(1, Kind.CALL)).daysUntilDue)
        assertEquals("Plan to meet Mum", visits.copy(afar = false).reminderTitle())
        assertEquals(Counts.CALLS, person(counts = Counts.CALLS).copy(afar = true).counting)
    }

    @Test fun aLongTimeAgoIsAMonthAndNoCount() {
        fun last(days: Long, counts: Counts = Counts.ANY, kind: Kind = Kind.MEET, direction: Direction = Direction.OUT) =
            ladderOf(event(days, kind, direction)) { copy(counts = counts) }.let { it.lastTime(it.status.daysSince!!) }
        assertEquals("In touch today", last(0))
        assertEquals("30 days ago", last(30))
        assertEquals("Last in touch in November", last(31))
        assertEquals("Last met in August", last(120, Counts.VISITS))
        assertEquals("Last talked in August", last(120, Counts.CALLS))
        assertEquals("They wrote in August", last(120, kind = Kind.TEXT, direction = Direction.IN))
        assertEquals("They wrote 1 day ago", last(1, kind = Kind.TEXT, direction = Direction.IN))
        // Not this December.
        assertEquals("Last in touch in December 2025", last(360))
    }

    @Test fun nothingMoreIsSuggestedWhereThereIsALot() {
        assertEquals(Step(Kind.MEET, false), ladderOf(*every(7, Kind.CALL)).step())
        assertNull(ladderOf(*every(3, Kind.CALL)).step())
        assertEquals(Step(Kind.DO, false), ladderOf(*every(12, Kind.MEET)).step())
        assertNull(ladderOf(*every(7, Kind.MEET)).step())
    }

    @Test fun whatIsHigherStandsInForWhatIsLower() {
        assertEquals(9, check(person(), event(1, Kind.DO)).daysUntilDue)
        assertEquals(9, check(person(counts = Counts.VISITS), event(1, Kind.DO), event(12, Kind.MEET)).daysUntilDue)
        assertTrue(check(person(counts = Counts.VISITS), event(1, Kind.CALL), event(12, Kind.MEET)).isDue)
        // Met that day, so there is nothing left to answer.
        val wrote = event(2, Kind.TEXT, Direction.IN).let { it.copy(time = it.time + 1000) }
        assertTrue(check(person(), wrote, event(3, Kind.MEET)).theyWroteLast)
        assertFalse(check(person(), wrote, event(2, Kind.MEET)).theyWroteLast)
        // A message on the day you met does not count beside it.
        ladderOf(*every(30, Kind.MEET), *every(30, Kind.TEXT)).let { s ->
            assertEquals(Often.MONTH, s.often(Kind.MEET))
            assertEquals(Often.NEVER, s.often(Kind.TEXT))
        }
        // Calls and meetings together are not too much of either.
        assertEquals(Step(Kind.DO, false), ladderOf(*every(9, Kind.CALL), *every(14, Kind.MEET)).step())
        assertEquals("You did something for them", Day(today, listOf(event(0, Kind.MEET), event(0, Kind.DO))).describe())
    }

    @Test fun aDayToSayHelloWaitsAndThenInvites() {
        val day = today.toEpochDay()
        fun anna(on: Long, vararg e: Event, change: Person.() -> Person = { this }) = due(1, "Anna", *e) { copy(helloOn = day + on).change() }
        val mum = due(2, "Mum", hello(20))
        fun shown(vararg s: PersonState) = card(choose(Stage(), *s), s.toList())
        // Ahead it rests what would have come, unless it is further off than the goal. A hello before then does not cancel it.
        assertEquals(Ring.NEUTRAL, anna(3, hello(20)).ring())
        assertEquals(Ring.OPEN, anna(200, hello(20)).ring())
        assertEquals("Mum", shown(anna(3, hello(15)), mum).state?.person?.name)
        assertEquals(today.plusDays(3), anna(3, hello(0)).helloDay)
        // On the day it comes first, also if it is not time, or without a goal.
        assertEquals("Anna", (shown(anna(0, hello(2)), mum) as Card.Chosen).state.person.name)
        assertEquals("Anna", (shown(anna(0) { copy(goalMode = GoalMode.NONE) }, mum) as Card.Chosen).state.person.name)
        assertEquals(Ring.OPEN, anna(0, hello(20)).ring())
        // Said hello, and nobody else comes up. Later it is as if nothing was planned.
        assertEquals(Card.Quiet, shown(anna(0, hello(0)), mum))
        assertEquals("Mum", shown(anna(-1, hello(2)), mum).state?.person?.name)
        // At rest, or seen every day, there is nothing to choose.
        assertNull(anna(0) { copy(paused = true) }.helloDay)
        assertNull(anna(0) { copy(everydaySince = day - 9) }.helloDay)
    }
}
