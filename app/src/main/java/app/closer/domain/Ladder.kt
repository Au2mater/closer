package app.closer.domain

import java.time.temporal.ChronoUnit.DAYS

/**
 * The ladder of kindness, as in the manifesto: where the user is with someone, and at most one small step from there.
 * Rungs add up: a call takes the place of a message now and then, a visit that of either, and the lower ones go on in between.
 * Voice notes, pictures and video calls are not told apart from messages and calls, since the app often cannot.
 * All numbers here are our judgement.
 */
val ladder = listOf(Kind.TEXT, Kind.CALL, Kind.MEET, Kind.DO)

/** What is higher up always stands in for what is below it: whoever met has no need to call or write as well. */
infix fun Kind.covers(other: Kind) = ladder.indexOf(this) >= ladder.indexOf(other)
fun Iterable<Event>.highest() = maxByOrNull { ladder.indexOf(it.kind) }?.kind

/** How often, from never to nearly daily. */
enum class Often(private val en: String, private val da: String) {
    NEVER("", ""), ONCE("once or twice a year", "en eller to gange om året"), YEARLY("a few times a year", "nogle gange om året"), MONTH("about once a month", "cirka en gang om måneden"),
    MONTHLY("a few times a month", "nogle gange om måneden"), WEEK("about once a week", "cirka en gang om ugen"), WEEKLY("a few times a week", "nogle gange om ugen"), DAILY("most days", "de fleste dage");

    val label get() = say(en, da)
}

private const val RECENT_DAYS = 90
/** A new step needs time to settle, and the other person time to answer it. */
private const val SETTLE_DAYS = 60
/** A rung carries the next one once it was used on this many days, the first of them this long ago. */
private const val STEADY_TIMES = 4
private const val STEADY_DAYS = 90

/** From here on Closer suggests nothing more. It never says so: whether it is much is not for an app to judge. The higher the rung, the sooner. */
private fun enough(kind: Kind) = when (kind) { Kind.TEXT -> Often.DAILY; Kind.CALL -> Often.WEEK; Kind.MEET -> Often.MONTHLY; Kind.DO -> Often.MONTH }

/** The days of the past year with contact, counted back from today, and the highest of these rungs on each. */
private fun PersonState.days(rungs: List<Kind> = ladder): Map<Int, Kind> = events.filter { it.kind in rungs }.groupBy { DAYS.between(it.date(zone), status.today).toInt() }.filterKeys { it in 0..365 }.mapValues { (_, same) -> same.highest()!! }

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

/** How many days ago they got back in touch after the last long silence, or were first in touch. Null if never. */
private fun PersonState.inTouchSince(): Int? = days().keys.sorted().let { days ->
    days.zipWithNext().firstOrNull { (newer, older) -> older - newer >= longSilence(person) }?.first ?: days.lastOrNull()
}

private fun PersonState.plenty() = ladder.any { often(it) > enough(it) }

/** Something to try: a rung not in use, or one once more that is not steady yet. */
data class Step(val kind: Kind, val again: Boolean)

private fun Map<Int, Kind>.on(kind: Kind) = filterValues { it == kind }.keys
private fun steady(days: Set<Int>) = days.size >= STEADY_TIMES && days.max() >= STEADY_DAYS

/** Until it is steady, though what is at the top is rare anyway. */
private fun onceMore(kind: Kind, days: Set<Int>) = Step(kind, again = true)
    .takeIf { days.size < (if (kind == Kind.DO) 3 else STEADY_TIMES) && days.min() >= SETTLE_DAYS }

/** From a steady rung upwards, the first one that is new or not steady yet. Null while that one settles, or if there is none. */
private fun Map<Int, Kind>.above(steady: Kind, rungs: List<Kind>): Step? {
    val next = rungs.drop(rungs.indexOf(steady) + 1).firstOrNull { kind ->
        // Whoever cooks for them or helps them move has no need to visit as well.
        if (kind == Kind.MEET && on(kind).isEmpty()) on(Kind.DO).isEmpty() else !steady(on(kind))
    } ?: return null
    return if (on(next).isEmpty()) Step(next, again = false) else onceMore(next, on(next))
}

/**
 * The next small step, or null, which is the usual answer. Only for someone the user is steadily in touch with, who takes
 * part as well, and never before the last step has settled. A long silence starts that over: being back in touch is a step
 * of its own. How often they are in touch at all stays up to the goal.
 */
fun PersonState.step(): Step? {
    if (!person.climb || !listed || person.paused || person.everyday || person.goalMode == GoalMode.NONE || needed > 1) return null
    if (planned != null || toConfirm != null || ranOut(person, status) || plenty()) return null
    if ((status.daysSince ?: return null) > maxOf(person.goalDays * 2, 30)) return null
    val since = historyStart(status.today)
    // Seen every day until lately, of which nothing was stored: what is known does not tell what is new to them.
    if ((person.seenUntil ?: 0) >= since.toEpochDay()) return null
    if (person.through) return outing()
    // From afar there is no such rung, also after a visit: the next step goes by the others.
    val rungs = if (person.apart) ladder - Kind.MEET else ladder
    val start = inTouchSince() ?: return null
    // Reaching out without an answer is no reason to reach further, nor to do it once more. So it counts from the first answer.
    val back = events.filter { it.kind == Kind.CALL || it.kind == Kind.MEET || it.kind == Kind.TEXT && it.direction != Direction.OUT }
        .map { DAYS.between(it.date(zone), status.today).toInt() }.filter { it in 0..start }.maxOrNull() ?: return null
    // Only what happened since then counts, so a visit from before the silence does not skip the calls.
    val used = days(rungs).filterKeys { it <= back }
    val steady = rungs.firstOrNull { steady(used.on(it)) }
    val step = if (steady != null) used.above(steady, rungs)
        else rungs.firstOrNull { used.on(it).isNotEmpty() }?.let { onceMore(it, used.on(it)) }
    // Already in the calendar, even if too far ahead to stand in for a hello.
    return step?.takeIf { it.kind != Kind.MEET || plans.isEmpty() }
}

/**
 * For whoever is reached through others there is one step only: from seeing them with the family to something of their own.
 * Offered after a few visits, and never again once it happened, since how far it goes is up to the child and the parents.
 */
private const val VISITS_BEFORE = 3
private fun PersonState.outing(): Step? = days().let { days ->
    val visits = days.on(Kind.MEET)
    Step(Kind.DO, false).takeIf { !person.apart && plans.isEmpty() && days.on(Kind.DO).isEmpty() && visits.size >= VISITS_BEFORE && visits.max() >= SETTLE_DAYS }
}

/** On the person's page. */
fun Step.title(through: Boolean = false, one: String? = null) = if (through) say("Maybe something, just you and them?", "Hvad med at lave noget, bare jer${one.two}?") else when (kind) {
    Kind.TEXT -> say("Maybe a hello in between?", "Hvad med en lille hilsen ind imellem?")
    Kind.CALL -> say("Maybe a call?", "Hvad med at ringe?")
    Kind.MEET -> say("Maybe meet up?", "Hvad med at ses?")
    Kind.DO -> say("Maybe do something for them?", "Hvad med at gøre noget for ${one ?: "dem"}?")
}

/** Under an invitation that is there anyway. */
fun Step.aside() = when (kind) { Kind.CALL -> say("Maybe a call this time", "Hvad med at ringe denne gang?"); Kind.MEET -> say("Maybe meet up this time", "Hvad med at ses denne gang?"); else -> null }

fun Step.explain(afar: Boolean = false) = when (kind) {
    Kind.TEXT -> say("A small hello, for no reason at all, could be the next step.", "Du kunne sende en lille hilsen, helt uden anledning.")
    Kind.CALL -> if (again) say("Another call could be nice.", "Det kunne være hyggeligt med en snak igen.") else say("You could call now and then instead of writing, and keep writing in between.", "Du kunne ringe en gang imellem og ellers skrive som nu.")
    Kind.MEET -> if (again) say("Another coffee could be nice.", "I kunne drikke en kop kaffe sammen igen.") else say("You could meet up once in a while, and stay in touch in between as you do now. Once is a fine start.", "I kunne ses en gang imellem og ellers holde kontakten ligesom nu. Én gang er en fin start.")
    Kind.DO -> if (afar) say("It could be a letter, a parcel, or something small you thought of.", "Det kunne være et brev, en pakke eller bare en lille ting.") else say("It could be a meal, a helping hand, or something small you thought of.", "Det kunne være en middag, en hjælpende hånd eller bare en lille ting.")
}

/** The parents know best whether it suits, so they are part of the suggestion. */
fun PersonState.explain(step: Step) = if (!person.through) step.explain(person.apart)
    else listOfNotNull(via?.let { it.person.name.substringBefore(' ').let { name -> say("You could ask $name.", "Du kunne spørge $name.") } }, say("An hour or two is a fine start.", "En time eller to er rigeligt til at starte med.")).joinToString(" ")

private fun rungName(kind: Kind, through: Boolean, one: String?) = when (kind) {
    Kind.TEXT -> if (through) say("sending something", "sender noget") else say("writing", "skriver")
    Kind.CALL -> say("talking", "taler sammen")
    Kind.MEET -> say("meeting up", "ses")
    Kind.DO -> if (through) say("doing something, just you and them", "laver noget, bare jer${one.two}") else say("doing something for them", "gør noget for ${one ?: "dem"}")
}

/** In words, highest rung first. What did not happen is not mentioned: it is no gap to fill. */
fun PersonState.whereYouAre() = if (danish) whereYouAreInDanish() else ladder.reversed().map { it to often(it) }.filter { it.second != Often.NEVER }
    .groupBy({ it.second }, { rungName(it.first, person.through, one) }).entries.joinToString(", ") { (often, names) ->
        listOf(names.dropLast(1).joinToString(", "), names.last()).filter { it.isNotEmpty() }.joinToString(" and ") + " ${often.label}" }

/** Danish needs to say who does it: "I ses cirka en gang om måneden. Du gør noget for Emil ...". */
private fun PersonState.whereYouAreInDanish(): String {
    val used = ladder.reversed().map { it to often(it) }.filter { it.second != Often.NEVER }
    val alone = if (person.through) Kind.TEXT else Kind.DO
    fun sentence(who: String, rungs: List<Pair<Kind, Often>>) = rungs.groupBy({ it.second }, { rungName(it.first, person.through, one) })
        .map { (often, names) -> "${names.listed()} ${often.label}" }.takeIf { it.isNotEmpty() }?.let { "$who ${it.listed()}" }
    return used.partition { it.first != alone }.let { (both, mine) -> listOfNotNull(sentence("I", both), sentence("Du", mine)) }.joinToString(". ")
}
private fun List<String>.listed() = if (size < 2) joinToString() else dropLast(1).joinToString(", ") + " og " + last()
