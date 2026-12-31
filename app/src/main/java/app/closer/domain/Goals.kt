package app.closer.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit.DAYS

data class Status(
    val last: Event?,
    /** Null if there was nothing in the past year, which is as far back as the app looks. */
    val daysSince: Int?,
    val due: LocalDate?,
    val today: LocalDate,
    /** Their message is the latest there is. */
    val theyWroteLast: Boolean = false,
) {
    val isDue get() = due != null && !due.isAfter(today)
    val daysUntilDue get() = due?.let { DAYS.between(today, it).toInt() }
}

fun Event.date(zone: ZoneId): LocalDate = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

fun Person.countsEvent(e: Event) = when (counting) {
    Counts.ANY -> e.kind != Kind.TEXT || e.direction != Direction.IN || countIncoming
    Counts.CALLS -> e.kind covers Kind.CALL
    Counts.VISITS -> e.kind covers Kind.MEET
}

/** Calls, meetings and what was done for them last the whole goal, a message half of it. Our judgement; research gives a direction, no number. */
private fun lasts(kind: Kind, goal: Long) = if (kind == Kind.TEXT) (goal + 1) / 2 else goal

fun status(p: Person, events: List<Event>, today: LocalDate, zone: ZoneId): Status {
    val counted = visible(p, events, zone).filter { p.everyday || p.countsEvent(it) }.sortedByDescending { it.time }
    val days = counted.map { it.date(zone) }.distinct()
    val last = counted.firstOrNull()
    val seenSince = p.seenUntil != null && days.isNotEmpty() && days.first().toEpochDay() <= p.seenUntil
    return Status(
        last = last,
        daysSince = listOfNotNull(days.firstOrNull(), p.seenUntil?.let(LocalDate::ofEpochDay)).maxOrNull()?.takeIf { !p.everyday && it >= historyStart(today) }?.let { DAYS.between(it, today).toInt().coerceAtLeast(0) },
        due = dueDate(p, counted, zone),
        today = today,
        theyWroteLast = last?.kind == Kind.TEXT && last.direction == Direction.IN && !seenSince &&
            // Whoever talked or met that day owes no reply.
            counted.none { it.kind != Kind.TEXT && it.date(zone) == last.date(zone) },
    )
}

/** What may be shown and used. For someone seen every day, only the time set aside for each other since then. */
fun visible(p: Person, events: List<Event>, zone: ZoneId) = if (p.everydaySince == null) events
    else events.filter { it.kind covers Kind.MEET && it.date(zone).toEpochDay() >= p.everydaySince }

/** When the contact that lasts longest runs out. */
fun dueDate(p: Person, newestFirst: List<Event>, zone: ZoneId): LocalDate? {
    val seen = p.seenUntil?.let { LocalDate.ofEpochDay(it + p.goalDays) }
    return dueByContact(p, newestFirst, zone)?.let { if (seen == null) it else maxOf(it, seen) }
}

private fun dueByContact(p: Person, newestFirst: List<Event>, zone: ZoneId): LocalDate? {
    if (p.paused || p.everyday || p.goalMode == GoalMode.NONE) return null
    val goal = p.goalDays.toLong()
    if (newestFirst.isEmpty()) return LocalDate.ofEpochDay(p.created).plusDays(goal)
    return newestFirst.maxOf { it.date(zone).plusDays(lasts(it.kind, goal)) }
}

/** From when until when each contact lasts, the end not included. */
fun inTouchDays(p: Person, events: List<Event>, zone: ZoneId): List<Pair<LocalDate, LocalDate>> {
    val goal = p.goalDays.toLong()
    return events.filter(p::countsEvent).map { it.date(zone) to lasts(it.kind, goal) }.distinct().map { (day, long) -> day to day.plusDays(long) } +
        listOfNotNull(p.seenUntil?.let(LocalDate::ofEpochDay)?.let { it to it.plusDays(goal) })
}

/**
 * For someone seen every day: time for the invitation to do something together? Counted from the
 * last such time, or from the last invitation, so an ignored one simply comes back a round later.
 */
fun inviteTogether(p: Person, s: Status, zone: ZoneId): Boolean {
    val since = p.everydaySince
    if (since == null || p.paused || p.togetherDays <= 0) return false
    val today = s.today.toEpochDay()
    val met = s.last?.date(zone)?.toEpochDay() ?: since
    val asked = p.lastNotified?.takeIf { it <= today } ?: since
    if (p.snoozeUntil != null && p.snoozeUntil > asked && met < asked) return today >= p.snoozeUntil
    return today >= maxOf(met, asked) + p.togetherDays
}

const val REPEAT_REMINDER_DAYS = 3

/** After this many reminders without contact, the app goes quiet until there is contact or a new goal. */
const val MAX_REMINDERS = 2

/** Reminders only come once someone is due, so a later due date means the last one was answered. */
private fun answered(p: Person, s: Status) = p.lastNotified != null && s.due != null && s.due.toEpochDay() > p.lastNotified

fun shouldNotify(p: Person, s: Status, zone: ZoneId): Boolean {
    if (p.everyday) return inviteTogether(p, s, zone)
    val today = s.today.toEpochDay()
    if (!s.isDue) return false
    if (answered(p, s)) return true
    if (p.snoozeUntil != null && p.snoozeUntil > today) return false
    // Later than now only if the clock was wrong.
    val notified = p.lastNotified?.takeIf { it <= today } ?: return true
    val asked = p.snoozeUntil != null && p.snoozeUntil > notified
    return asked || p.reminders < MAX_REMINDERS && today >= notified + REPEAT_REMINDER_DAYS
}

/** Which reminder in a row the next one would be, starting at 1. */
fun nextReminder(p: Person, s: Status) = if (answered(p, s)) 1 else p.reminders + 1

/** The reminders ran out unanswered, so the goal may ask too much. */
fun goalTooTight(p: Person, s: Status) = p.goalDays < MAX_GOAL_DAYS && ranOut(p, s)
fun ranOut(p: Person, s: Status) = s.isDue && nextReminder(p, s) > MAX_REMINDERS

/** How long someone is left alone after that: one round of their goal, within reason. */
fun restDays(p: Person) = p.goalDays.coerceIn(14, 60)

/** Due, but the app promised to be quiet: the user asked for later, or the last reminder was a while ago, but not long. */
fun resting(p: Person, s: Status): Boolean {
    if (!s.isDue || answered(p, s)) return false
    val today = s.today.toEpochDay()
    return (p.snoozeUntil ?: 0) > today || p.reminders >= MAX_REMINDERS && p.lastNotified != null &&
        // Asked for later, and that is now.
        (p.snoozeUntil ?: 0) <= p.lastNotified && today - p.lastNotified in 1..restDays(p)
}

/** No contact from longer ago is kept. */
const val MAX_GOAL_DAYS = 365

fun relaxedDays(days: Int) = listOf(14, 30, 60, 90, 180, 365).firstOrNull { it >= days * 1.5 } ?: MAX_GOAL_DAYS

/** A longer goal and a fresh start. Someone still due under it is left alone for one more round. */
fun relax(p: Person, events: List<Event>, today: LocalDate, zone: ZoneId): Person {
    val q = p.copy(goalDays = relaxedDays(p.goalDays), reminders = 0, snoozeUntil = null)
    return if (status(q, events, today, zone).isDue) q.copy(lastNotified = today.toEpochDay(), snoozeUntil = today.toEpochDay() + q.goalDays) else q
}

/** Whether a reminder already showing still makes sense. */
fun keepReminder(p: Person, s: Status, zone: ZoneId) = if (!p.everyday) s.isDue
    else !p.paused && p.togetherDays > 0 && (p.lastNotified == null || (s.last?.date(zone)?.toEpochDay() ?: 0) < p.lastNotified)

private const val LONG_SILENCE_DAYS = 90
private const val CURRENT_DAYS = 30

/** From this many days without contact on, being in touch starts over. Longer for whoever is rarely in touch by choice. */
fun longSilence(p: Person) = maxOf(LONG_SILENCE_DAYS, p.goalDays * 2)

/**
 * After a long silence the first word is the hard part, and saying hello to someone current first
 * makes it easier (Aknin & Sandstrom 2024, study 7). Null if that would not help: it has not been
 * long, the user already reached out to someone today, or nobody is current.
 */
fun warmUp(p: Person, all: List<Pair<Person, Status>>): Person? {
    val status = all.firstOrNull { it.first.id == p.id }?.second?.takeIf { it.isDue } ?: return null
    // There it takes a plan with the parents, not courage.
    if (p.through) return null
    if (status.daysSince != null && status.daysSince < longSilence(p)) return null
    val others = all.filter { (o, s) -> o.id != p.id && !o.paused && !o.everyday && !o.through && s.daysSince != null }
    if (others.any { (_, s) -> s.daysSince == 0 && !s.theyWroteLast }) return null
    return others.filter { (_, s) -> s.daysSince!! <= CURRENT_DAYS }.minByOrNull { (_, s) -> s.daysSince!! }?.first
}
