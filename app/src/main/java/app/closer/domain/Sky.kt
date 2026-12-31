package app.closer.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit.DAYS

/*
 * How it has been going, as light: around each face, and all of it together in the night sky on the home screen. Always measured by the
 * rhythm the user chose for that person, so a yearly friend can glow as much as a weekly one, and more contact than that adds nothing.
 * The opening of the ring is something else: that is about now.
 */

/**
 * The glow of someone's ring, from 0 to 1: the part of the last three rounds they were in touch. It takes many days to change, so one late
 * week hardly shows. Halfway for whoever has no rhythm, and for the time before they were added.
 */
fun PersonState.warmth(): Float {
    if (!hasRhythm()) return 0.5f
    val (before, since) = lately()
    return (before.sumOf { if (it) 1.0 else 0.5 } + since.count { it }).toFloat() / (before.size + since.size)
}

/**
 * How full the sky is, from 0 to 1. An average, so two people can fill it as well as twenty. Null if there is no rhythm to go by.
 */
fun sky(people: List<PersonState>): Float? = people.mapNotNull { it.share() }.takeIf { it.isNotEmpty() }?.average()?.toFloat()

/** Half is being in touch now, so a hello shows; half is how it has been going. Our judgement. */
private fun PersonState.share(): Float? {
    // Nobody the user chose to let rest makes the sky any darker.
    if (!hasRhythm()) return null
    val inTouch = !status.isDue && status.daysSince != null
    // Nor does someone just added, until there was time for a first round.
    if (!inTouch && status.today < LocalDate.ofEpochDay(person.created).plusDays(person.goalDays.toLong())) return null
    val since = lately().second
    // A plan is as good as a hello.
    return (if (inTouch || planned != null) 0.5f else 0f) + 0.5f * since.count { it } / since.size
}

private fun PersonState.hasRhythm() = !person.paused && !person.everyday && person.goalMode != GoalMode.NONE

/** Each day of the last three rounds, at least a month and fewer with a long goal, and whether they were in touch: before they were added to Closer, and since. */
private fun PersonState.lately(): Pair<List<Boolean>, List<Boolean>> {
    val today = status.today
    // Contact from before the first of these days may still last, and nothing older than a year is known.
    val from = today.minusDays(minOf(person.goalDays * 3L, MAX_GOAL_DAYS.toLong() - person.goalDays).coerceAtLeast(30) - 1)
    val days = BooleanArray(DAYS.between(from, today).toInt() + 1)
    for ((start, end) in inTouchDays(person, events, zone))
        for (i in DAYS.between(from, start).toInt().coerceAtLeast(0) until minOf(DAYS.between(from, end).toInt(), days.size)) days[i] = true
    val added = DAYS.between(from, LocalDate.ofEpochDay(person.created)).toInt().coerceIn(0, days.size - 1)
    return days.take(added) to days.drop(added)
}
