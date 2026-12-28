package app.closer.domain

import java.time.temporal.ChronoUnit.DAYS

/**
 * The ladder of kindness, as in the manifesto: where the user is with someone, and at most one small step from there.
 * Voice notes, pictures and video calls are not told apart from messages and calls, since the app often cannot.
 * All numbers here are our judgement.
 */
val ladder = listOf(Kind.TEXT, Kind.CALL, Kind.MEET, Kind.DO)

/** What is higher up always stands in for what is below it: whoever met has no need to call or write as well. */
infix fun Kind.covers(other: Kind) = ladder.indexOf(this) >= ladder.indexOf(other)
fun Iterable<Event>.highest() = maxByOrNull { ladder.indexOf(it.kind) }?.kind

/** How often, from never to nearly daily. */
enum class Often(val label: String) {
    NEVER(""), ONCE("once or twice a year"), YEARLY("a few times a year"), MONTH("about once a month"),
    MONTHLY("a few times a month"), WEEK("about once a week"), WEEKLY("a few times a week"), DAILY("most days")
}

private const val RECENT_DAYS = 90
/** A new step needs time to settle, and the other person time to answer it. */
private const val SETTLE_DAYS = 60

/** From here on Closer suggests nothing more. It never says so: whether it is much is not for an app to judge. The higher the rung, the sooner. */
private fun enough(kind: Kind) = when (kind) { Kind.TEXT -> Often.DAILY; Kind.CALL -> Often.WEEK; Kind.MEET -> Often.MONTHLY; Kind.DO -> Often.MONTH }

/** The days of the past year with contact, counted back from today, and the highest rung of each. */
private fun PersonState.days(): Map<Int, Kind> = events.groupBy { DAYS.between(it.date(zone), status.today).toInt() }.filterKeys { it in 0..365 }.mapValues { (_, same) -> same.highest()!! }

/** On how many days this was the highest of what happened. */
fun PersonState.often(kind: Kind) = often(days().filterValues { it == kind }.keys)

/** As it is now: what was frequent long ago, and no longer is, counts as a few times a year. */
private fun often(days: Set<Int>): Often {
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

private fun PersonState.plenty() = ladder.any { often(it) > enough(it) }

/** Something to try: a rung not used before, or the highest one once more. */
data class Step(val kind: Kind, val again: Boolean)

/**
 * The next small step, or null, which is the usual answer. Only for someone the user is steadily in touch with, who takes
 * part as well, and never before the last step has settled. How often they are in touch at all stays up to the goal.
 */
fun PersonState.step(): Step? {
    if (!person.climb || !listed || person.paused || person.everyday || person.goalMode == GoalMode.NONE || needed > 1) return null
    if (planned != null || toConfirm != null || ranOut(person, status) || plenty()) return null
    if ((status.daysSince ?: return null) > maxOf(person.goalDays * 2, 30)) return null
    val since = historyStart(status.today)
    // Seen every day until lately, of which nothing was stored: what is known does not tell what is new to them.
    if ((person.seenUntil ?: 0) >= since.toEpochDay()) return null
    // From afar there is no such rung, also after a visit: the next step goes by the others.
    val rungs = if (person.apart) ladder - Kind.MEET else ladder
    val top = events.filter { it.date(zone) >= since && it.kind in rungs }.highest() ?: return null
    val days = days().filterValues { it == top }.keys.ifEmpty { return null }
    // Reaching out without an answer is no reason to reach further, nor to do it once more.
    if (events.none { it.kind == Kind.CALL || it.kind == Kind.MEET || it.kind == Kind.TEXT && it.direction != Direction.OUT }) return null
    val step = if (often(top) == Often.ONCE) Step(top, again = true).takeIf { days.min() >= SETTLE_DAYS }
        else rungs.getOrNull(rungs.indexOf(top) + 1)?.let { Step(it, again = false) }?.takeIf { days.max() >= SETTLE_DAYS }
    // Already in the calendar, even if too far ahead to stand in for a hello.
    return step?.takeIf { it.kind != Kind.MEET || plans.isEmpty() }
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

fun Step.explain(afar: Boolean = false) = when (kind) {
    Kind.TEXT -> "A small hello, for no reason at all, could be the next step."
    Kind.CALL -> if (again) "Another call could be nice." else "The next small step could be a call now and then."
    Kind.MEET -> if (again) "Another coffee could be nice." else "The next small step could be meeting up. Once is a fine start."
    Kind.DO -> if (afar) "It could be a letter, a parcel, or something small you thought of." else "It could be a meal, a helping hand, or something small you thought of."
}

private fun rungName(kind: Kind) = when (kind) { Kind.TEXT -> "writing"; Kind.CALL -> "talking"; Kind.MEET -> "meeting up"; Kind.DO -> "doing something for them" }

/** In words, highest rung first. What did not happen is not mentioned: it is no gap to fill. */
fun PersonState.whereYouAre() = ladder.reversed().map { it to often(it) }.filter { it.second != Often.NEVER }
    .groupBy({ it.second }, { rungName(it.first) }).entries.joinToString(", ") { (often, names) ->
        listOf(names.dropLast(1).joinToString(", "), names.last()).filter { it.isNotEmpty() }.joinToString(" and ") + " ${often.label}" }
