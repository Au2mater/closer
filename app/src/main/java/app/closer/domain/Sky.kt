package app.closer.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit.DAYS

/**
 * How full the night sky on the home screen is, from 0 to 1: how far the user keeps the rhythms they chose themselves. An average, so two
 * people can fill it as well as twenty, and more contact than they asked for adds nothing. Null if there is no rhythm to go by.
 */
fun sky(people: List<PersonState>): Float? = people.mapNotNull { it.share() }.takeIf { it.isNotEmpty() }?.average()?.toFloat()

/** Half is being in touch now, so a hello shows; half is how it has been going. Our judgement. */
private fun PersonState.share(): Float? {
    // Nobody the user chose to let rest makes the sky any darker.
    if (person.paused || person.everyday || person.goalMode == GoalMode.NONE) return null
    val inTouch = !status.isDue && status.daysSince != null
    // Nor does someone just added, until there was time for a first round.
    if (!inTouch && status.today < LocalDate.ofEpochDay(person.created).plusDays(person.goalDays.toLong())) return null
    val since = lately()
    // A plan is as good as a hello.
    return (if (inTouch || planned != null) 0.5f else 0f) + 0.5f * since.count { it } / since.size
}

/** Each day of the last three rounds, at least a month and fewer with a long goal, and whether they were in touch. Only since they were added, or no longer seen every day. */
private fun PersonState.lately(): List<Boolean> {
    val today = status.today
    // Contact from before the first of these days may still last, and nothing older than a year is known.
    val from = today.minusDays(minOf(person.goalDays * 3L, MAX_GOAL_DAYS.toLong() - person.goalDays).coerceAtLeast(30) - 1)
    val days = BooleanArray(DAYS.between(from, today).toInt() + 1)
    for ((start, end) in inTouchDays(person, events, zone))
        for (i in DAYS.between(from, start).toInt().coerceAtLeast(0) until minOf(DAYS.between(from, end).toInt(), days.size)) days[i] = true
    // Nothing was stored while they were seen every day, which is not the same as silence.
    val known = LocalDate.ofEpochDay(maxOf(person.created, person.seenUntil ?: person.created))
    return days.drop(DAYS.between(from, known).toInt().coerceIn(0, days.size - 1))
}
