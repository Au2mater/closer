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
    if (p.goalMode == GoalMode.NONE) return null
    val goal = p.goalDays.toLong()
    val last = contactDaysNewestFirst.firstOrNull() ?: return LocalDate.ofEpochDay(p.created).plusDays(goal)
    if (p.goalMode == GoalMode.MAX) return last.plusDays(goal)
    val window = contactDaysNewestFirst.take(AVERAGE_GAPS)
    val ideal = window.last().plusDays(goal * window.size)
    return ideal.coerceIn(last.plusDays((goal + 1) / 2), last.plusDays(goal * 2))
}

const val REPEAT_REMINDER_DAYS = 3

fun shouldNotify(p: Person, s: Status, zone: ZoneId): Boolean {
    val today = s.today.toEpochDay()
    if (!s.isDue || p.snoozeUntil != null && p.snoozeUntil > today) return false
    val notified = p.lastNotified ?: return true
    val inTouchSince = s.last != null && s.last.date(zone).toEpochDay() > notified
    return inTouchSince || today >= notified + REPEAT_REMINDER_DAYS
}
