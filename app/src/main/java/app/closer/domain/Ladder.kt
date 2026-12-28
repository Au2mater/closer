package app.closer.domain

import java.time.temporal.ChronoUnit.DAYS

/**
 * The ladder of kindness, as in the manifesto: where the user is with someone, and at most one small step from there.
 * Voice notes, pictures and video calls are not told apart from messages and calls, since the app often cannot.
 * All numbers here are our judgement.
 */
val ladder = listOf(Kind.TEXT, Kind.CALL, Kind.MEET, Kind.DO)

/** How often, from never to nearly daily. */
enum class Often(val label: String) {
    NEVER("not in the past year"), ONCE("once or twice a year"), YEARLY("a few times a year"), MONTH("about once a month"),
    MONTHLY("a few times a month"), WEEK("about once a week"), WEEKLY("a few times a week"), DAILY("most days")
}

private const val RECENT_DAYS = 90
/** A new step needs time to settle, and the other person time to answer it. */
private const val SETTLE_DAYS = 60

/** Up to here it suits many people. More can be lovely, or a strain, and it takes time from others. The higher the rung, the sooner. */
private fun enough(kind: Kind) = when (kind) { Kind.TEXT -> Often.DAILY; Kind.CALL -> Often.WEEK; Kind.MEET -> Often.MONTHLY; Kind.DO -> Often.MONTH }

private fun PersonState.daysAgo(kind: Kind) = events.filter { it.kind == kind }.map { DAYS.between(it.date(zone), status.today).toInt() }.filter { it in 0..365 }.distinct()

/** As it is now: what was frequent long ago, and no longer is, counts as a few times a year. */
fun PersonState.often(kind: Kind): Often {
    val days = daysAgo(kind)
    val recent = days.count { it < RECENT_DAYS }
    val aYear = if (recent >= 3) recent * 4 else days.size.coerceAtMost(11)
    return when {
        aYear == 0 -> Often.NEVER
        aYear < 3 -> Often.ONCE
        aYear < 12 -> Often.YEARLY
        aYear < 20 -> Often.MONTH
        aYear < 40 -> Often.MONTHLY
        aYear < 72 -> Often.WEEK
        aYear < 200 -> Often.WEEKLY
        else -> Often.DAILY
    }
}

/** The highest rung with more on it than suits many people, if there is one. */
fun PersonState.plenty(): Kind? = if (person.paused || person.everyday) null else ladder.lastOrNull { often(it) > enough(it) }

/** Something to try: a rung not used before, or the highest one once more. */
data class Step(val kind: Kind, val again: Boolean)

/**
 * The next small step, or null, which is the usual answer. Only for someone the user is steadily in touch with, who takes
 * part as well, and never before the last step has settled. How often they are in touch at all stays up to the goal.
 */
fun PersonState.step(): Step? {
    if (!person.climb || !listed || person.paused || person.everyday || person.goalMode == GoalMode.NONE || needed > 1) return null
    if (planned != null || toConfirm != null || ranOut(person, status) || plenty() != null) return null
    if ((status.daysSince ?: return null) > maxOf(person.goalDays * 2, 30)) return null
    val top = ladder.lastOrNull { often(it) != Often.NEVER } ?: return null
    val days = daysAgo(top)
    if (often(top) == Often.ONCE) return Step(top, again = true).takeIf { days.min() >= SETTLE_DAYS }
    val next = ladder.getOrNull(ladder.indexOf(top) + 1) ?: return null
    // Reaching out without an answer is no reason to reach further.
    val answered = events.any { it.kind == Kind.CALL || it.kind == Kind.MEET || it.kind == Kind.TEXT && it.direction != Direction.OUT }
    return Step(next, again = false).takeIf { answered && days.max() >= SETTLE_DAYS }
}

/** On the person's page. */
fun Step.title() = when (kind) {
    Kind.TEXT -> "Maybe a hello in between?"
    Kind.CALL -> "Maybe a call?"
    Kind.MEET -> "Maybe meet up?"
    Kind.DO -> "Maybe do something for them?"
}

/** Under an invitation that is there anyway. */
fun Step.aside() = when (kind) { Kind.CALL -> "Maybe a call this time"; Kind.MEET -> "Maybe meet up this time"; else -> null }

fun Step.explain() = when (kind) {
    Kind.TEXT -> "A small hello, for no reason at all, could be the next step."
    Kind.CALL -> if (again) "It has been a while since you talked. Another call could be nice." else "The next small step could be a call now and then."
    Kind.MEET -> if (again) "It has been a while since you met. Another coffee could be nice." else "The next small step could be meeting up. Once is a fine start."
    Kind.DO -> "It could be a meal, a helping hand, or something small you thought of. Now and then is plenty."
}

/** An observation, not a warning: only the two of them know whether it is too much. */
fun plentyText(kind: Kind, othersWait: Boolean) = when (kind) {
    Kind.MEET -> "You see each other a lot."; Kind.DO -> "You do a lot for them."; else -> "You talk a lot."
} + " Good, if it suits you both." + if (othersWait) " Someone else may be glad of a hello too." else ""

fun rungName(kind: Kind) = when (kind) { Kind.TEXT -> "Writing"; Kind.CALL -> "Talking"; Kind.MEET -> "Meeting up"; Kind.DO -> "Doing something for them" }

/** In one line, highest rung first. */
fun PersonState.whereYouAre() = ladder.reversed().map { it to often(it) }.filter { it.second != Often.NEVER }.take(2)
    .joinToString(" · ") { (kind, often) -> "${rungName(kind)} ${often.label}" }
