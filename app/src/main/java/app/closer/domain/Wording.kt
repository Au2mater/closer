package app.closer.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit.DAYS
import java.time.temporal.TemporalAccessor
import kotlin.math.abs

private fun plural(n: Int, one: String, more: String) = "$n ${if (n == 1) one else more}"
fun dayCount(n: Int) = say(plural(n, "day", "days"), plural(n, "dag", "dage"))
fun timeCount(n: Int) = say(plural(n, "time", "times"), plural(n, "gang", "gange"))

/** Danish has no "they" for one person, so there the name takes its place. Null for several people. */
val PersonState.one get() = person.name.substringBefore(' ').takeIf { !person.isGroup }

/** "Just the two of you", unless they are several. */
val String?.two get() = if (this == null) "" else " to"

/** "Emil's", or in Danish "Emils" and "Jonas’". */
fun possessive(name: String) = say("$name's", if (name.lastOrNull()?.lowercaseChar() in setOf('s', 'x', 'z')) "$name’" else "${name}s")

/** [one] is who it is about, if that is one person. */
fun Event.describe(through: Boolean = false, one: String? = null): String {
    if (note != null) return note
    val what = when (kind) {
        Kind.DO -> if (through) say("Did something, just you and them", "I lavede noget, bare jer${one.two}") else say("You did something for them", "Du gjorde noget for ${one ?: "dem"}")
        Kind.MEET -> say("Met up", "I sås")
        Kind.CALL -> when (direction) {
            Direction.OUT -> say("You called", "Du ringede"); Direction.IN -> say("They called", "${one ?: "De"} ringede"); Direction.UNKNOWN -> say("Talked", "I talte sammen")
        }
        Kind.TEXT -> when (direction) {
            Direction.OUT -> if (through) say("You sent something", "Du sendte noget") else say("You wrote", "Du skrev"); Direction.IN -> say("They wrote", "${one ?: "De"} skrev"); Direction.UNKNOWN -> say("Messaged", "I skrev sammen")
        }
    }
    return what
}

/** As people say it, where there is a word for it. */
fun every(days: Int) = when (days) {
    1 -> say("every day", "hver dag"); 7 -> say("every week", "hver uge"); 14 -> say("every other week", "hver anden uge"); 30 -> say("every month", "hver måned")
    90 -> say("every 3 months", "hver 3. måned"); 180 -> say("twice a year", "to gange om året"); MAX_GOAL_DAYS -> say("once a year", "en gang om året")
    else -> say("every $days days", if (days == 2) "hver anden dag" else "hver $days. dag")
}
/** To choose from. Any other number of days works too. */
val rhythms get() = listOf(7 to say("Weekly", "Hver uge"), 14 to say("Every other week", "Hver anden uge"), 30 to say("Monthly", "Hver måned"), 90 to say("Every 3 months", "Hver 3. måned"), 180 to say("Twice a year", "To gange om året"))

fun Person.goalText() = if (everyday) (if (togetherDays > 0) say("Make time", "Sæt tid af") + " ${every(togetherDays)}" else say("You see each other anyway", "I ses jo alligevel")) else when (goalMode) {
    GoalMode.MAX -> every(goalDays)
    GoalMode.NONE -> say("no goal", "intet mål")
}.replaceFirstChar { it.uppercase() }

/** The invitation shown when it is time. */
fun Person.nudge() = when (counting) {
    Counts.ANY -> say("Say hello", "Sig hej")
    Counts.CALLS -> say("Call to catch up", "Ring og få en snak")
    Counts.VISITS -> if (through) say("Plan something", "Planlæg noget") else say("Plan to meet", "Aftal noget")
}

fun Person.helloTitle() = say("Say hello to $name", "Sig hej til $name")
fun Person.reminderTitle() = if (everyday) say("Make time for $name?", "Vil du sætte tid af til $name?") else when (counting) {
    Counts.ANY -> helloTitle()
    Counts.CALLS -> say("Call $name to catch up", "Ring til $name og få en snak")
    Counts.VISITS -> if (through) say("Plan something with $name", "Planlæg noget med $name") else say("Plan to meet $name", "Aftal noget med $name")
}

/** On a day the user chose themselves, whatever the goal asks for. */
fun Person.helloInvitation() = say("Say hello to $name?", "Vil du sige hej til $name?")

/** The same as a question, on the home screen. Danish cannot simply add a question mark. */
fun Person.invitation() = say("${reminderTitle()}?", when (counting) {
    Counts.ANY -> helloInvitation()
    Counts.CALLS -> "Vil du ringe til $name og få en snak?"
    Counts.VISITS -> if (through) "Vil du planlægge noget med $name?" else "Vil du aftale noget med $name?"
})

/** Theirs is the latest message. */
fun PersonState.wroteLast() = say("They wrote last", "${one ?: "De"} skrev sidst")

/** After something in the calendar. From afar it was probably a call. */
fun Person.askedAbout(name: String? = null, day: String? = null) = say(
    (if (apart) "Were you in touch" else "Did you meet") + (if (name == null) "" else if (apart) " with $name" else " $name"),
    if (name == null) (if (apart) "Var I i kontakt" else "Så I hinanden") else if (apart) "Var du i kontakt med $name" else "Så du $name",
) + (if (day == null) "" else " $day") + "?"

/** Says whom the button reaches, where that is not simply them. */
fun PersonState.callLabel() = if (person.isGroup || person.through) reach.person.name.substringBefore(' ').let { say("Call $it", "Ring til $it") } else say("Call", "Ring")
fun PersonState.chatLabel() = if (person.isGroup || person.through) reach.person.name.substringBefore(' ').let { say("Message $it", "Skriv til $it") } else say("Message", "Skriv")

fun PersonState.goalText() = if (listed) person.goalText() else say("Together with", "Sammen med") + " ${groups.first().label}"

/** From an older month to a newer one, as a heading. */
fun monthsName(from: YearMonth, to: YearMonth): String = (if (from == to) monthName(to)
    else "${from.format(pattern(if (from.year == to.year) "LLLL" else "LLLL yyyy"))} ${say("to", "til")} ${monthName(to)}").replaceFirstChar { it.uppercase() }

private fun monthName(month: YearMonth): String = month.format(pattern("LLLL yyyy"))

/** Up to here a number of days says when it was. After that it would only say how much, so the month is enough. */
private const val COUNTED_DAYS = 30

/** The month of a day that long ago, or null while it is recent. With the year only where the month alone could be this one. */
fun longAgo(days: Int, today: LocalDate): String? = if (days <= COUNTED_DAYS) null
    else today.minusDays(days.toLong()).let { it.format(pattern(if (it.month == today.month) "LLLL yyyy" else "LLLL")) }

/** When they were last in touch, on their own page. */
fun PersonState.lastTime(days: Int): String {
    val month = longAgo(days, status.today)
    val did = when (person.counting) {
        Counts.ANY -> if (needed > 1) say("together", "var sammen") else say("in touch", "var i kontakt")
        Counts.CALLS -> say("talked", "talte sammen"); Counts.VISITS -> say("met", "så hinanden")
    }
    val ago = say("${dayCount(days)} ago", "for ${dayCount(days)} siden")
    val today = say("today", "i dag")
    return when {
        // "They wrote" stays true even when a reply in a chat app went unseen.
        status.theyWroteLast -> say("They", one ?: "De") + say(" wrote ", " skrev ") + if (days == 0) today else if (month != null) "${say("in", "i")} $month" else ago
        days == 0 -> say("${did.replaceFirstChar { it.uppercase() }} $today", "I $did $today")
        month != null -> say("Last $did in $month", "I ${did.replaceFirst(" ", " sidst ")} i $month")
        else -> ago.replaceFirstChar { it.uppercase() }
    }
}

fun shortDate(date: LocalDate, today: LocalDate): String = when (date) {
    today -> say("Today", "I dag")
    today.minusDays(1) -> say("Yesterday", "I går")
    today.plusDays(1) -> say("Tomorrow", "I morgen")
    else -> if (date.year == today.year) dayAndMonth(date) else "${dayAndMonth(date)} ${date.year}"
}

/** The month is spelled out in Danish, where a short one ends in a full stop that gets in the way of the sentence. */
fun dayAndMonth(day: TemporalAccessor): String = pattern(say("d MMM", "d. MMMM")).format(day)

/** The same within a sentence: "yesterday", or "on 3 May". */
fun onDay(date: LocalDate, today: LocalDate): String = shortDate(date, today).let { if (abs(DAYS.between(today, date)) <= 1) it.replaceFirstChar(Char::lowercase) else say("on $it", "den $it") }
