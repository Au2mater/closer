package app.relate.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit.DAYS

data class Status(
    val last: Event?,
    val daysSince: Int?,
    val averageGap: Double?,
    val due: LocalDate?,
    val today: LocalDate,
) {
    val isDue get() = due != null && !due.isAfter(today)
    val theyWroteLast get() = last?.kind == Kind.TEXT && last.direction == Direction.IN
    val daysUntilDue get() = due?.let { DAYS.between(today, it).toInt() }
}

fun Event.date(zone: ZoneId): LocalDate = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

fun Person.countsEvent(e: Event) = when (counts) {
    Counts.ANY -> e.kind != Kind.TEXT || e.direction != Direction.IN || countIncoming
    Counts.CALLS -> e.kind != Kind.TEXT
    Counts.VISITS -> e.kind == Kind.MEET
}

/** How many recent gaps the "on average" goal looks at, including the one running now. */
private const val AVERAGE_GAPS = 4

fun status(p: Person, events: List<Event>, today: LocalDate, zone: ZoneId): Status {
    val counted = events.filter { p.countsEvent(it) }.sortedByDescending { it.time }
    val days = counted.map { it.date(zone) }.distinct()
    val recent = days.take(AVERAGE_GAPS + 1)
    return Status(
        last = counted.firstOrNull(),
        daysSince = days.firstOrNull()?.let { DAYS.between(it, today).toInt().coerceAtLeast(0) },
        averageGap = if (recent.size < 2) null
            else DAYS.between(recent.last(), recent.first()).toDouble() / (recent.size - 1),
        due = dueDate(p, days),
        today = today,
    )
}

/**
 * MAX: the goal length after the last contact.
 * AVERAGE: the day the average of the last few gaps would exceed the goal. A stretch of frequent
 * contact earns slack, a quiet stretch uses it up. Kept between half and double the goal, so it
 * never nags right after contact or goes quiet for too long.
 */
fun dueDate(p: Person, contactDaysNewestFirst: List<LocalDate>): LocalDate? {
    if (p.paused || p.goalMode == GoalMode.NONE) return null
    val goal = p.goalDays.toLong()
    val last = contactDaysNewestFirst.firstOrNull() ?: return LocalDate.ofEpochDay(p.created).plusDays(goal)
    if (p.goalMode == GoalMode.MAX) return last.plusDays(goal)
    val window = contactDaysNewestFirst.take(AVERAGE_GAPS)
    val ideal = window.last().plusDays(goal * window.size)
    return ideal.coerceIn(last.plusDays((goal + 1) / 2), last.plusDays(goal * 2))
}

const val REPEAT_REMINDER_DAYS = 3

/** After this many reminders without contact, the app goes quiet until there is contact or a new goal. */
const val MAX_REMINDERS = 2

/** Contact on the day of a reminder came after it, or there would have been nothing to remind about. */
private fun inTouchSinceReminder(p: Person, s: Status, zone: ZoneId) =
    p.lastNotified != null && s.last != null && s.last.date(zone).toEpochDay() >= p.lastNotified

fun shouldNotify(p: Person, s: Status, zone: ZoneId): Boolean {
    val today = s.today.toEpochDay()
    if (!s.isDue || p.snoozeUntil != null && p.snoozeUntil > today) return false
    val notified = p.lastNotified ?: return true
    val asked = p.snoozeUntil != null && p.snoozeUntil > notified
    return asked || inTouchSinceReminder(p, s, zone) || p.reminders < MAX_REMINDERS && today >= notified + REPEAT_REMINDER_DAYS
}

/** Which reminder in a row the next one would be, starting at 1. */
fun nextReminder(p: Person, s: Status, zone: ZoneId) = if (inTouchSinceReminder(p, s, zone)) 1 else p.reminders + 1

/** The reminders ran out unanswered, so the goal may ask too much. */
fun goalTooTight(p: Person, s: Status, zone: ZoneId) = s.isDue && nextReminder(p, s, zone) > MAX_REMINDERS

fun relaxedDays(days: Int) = listOf(14, 30, 60, 90, 180, 365).firstOrNull { it >= days * 1.5 } ?: (days * 2).coerceAtMost(999)

/** A longer goal and a fresh start. Someone still due under it is left alone for one more round. */
fun relax(p: Person, events: List<Event>, today: LocalDate, zone: ZoneId): Person {
    val q = p.copy(goalDays = relaxedDays(p.goalDays), reminders = 0, lastNotified = null, snoozeUntil = null)
    return if (status(q, events, today, zone).isDue) q.copy(snoozeUntil = today.toEpochDay() + q.goalDays) else q
}

private const val LONG_SILENCE_DAYS = 90
private const val CURRENT_DAYS = 30

/**
 * After a long silence the first word is the hard part, and saying hello to someone current first
 * makes it easier (Aknin & Sandstrom 2024, study 7). Null if that would not help: it has not been
 * long, the user already reached out to someone today, or nobody is current.
 */
fun warmUp(p: Person, all: List<Pair<Person, Status>>): Person? {
    val since = all.firstOrNull { it.first.id == p.id }?.second?.takeIf { it.isDue }?.daysSince ?: return null
    if (since < maxOf(LONG_SILENCE_DAYS, p.goalDays * 2)) return null
    val others = all.filter { (o, s) -> o.id != p.id && !o.paused && s.daysSince != null }
    if (others.any { (_, s) -> s.daysSince == 0 && !s.theyWroteLast }) return null
    return others.filter { (_, s) -> s.daysSince!! <= CURRENT_DAYS }.minByOrNull { (_, s) -> s.daysSince!! }?.first
}
