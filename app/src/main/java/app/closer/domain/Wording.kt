package app.closer.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

fun plural(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"

fun Event.describe(through: Boolean = false): String {
    if (note != null) return note
    val what = when (kind) {
        Kind.DO -> if (through) "Did something, just you and them" else "You did something for them"
        Kind.MEET -> "Met up"
        Kind.CALL -> when (direction) {
            Direction.OUT -> "You called"; Direction.IN -> "They called"; Direction.UNKNOWN -> "Talked"
        }
        Kind.TEXT -> when (direction) {
            Direction.OUT -> if (through) "You sent something" else "You wrote"; Direction.IN -> "They wrote"; Direction.UNKNOWN -> "Messaged"
        }
    }
    return what
}

/** As people say it, where there is a word for it. */
fun every(days: Int) = when (days) {
    1 -> "every day"; 7 -> "every week"; 14 -> "every other week"; 30 -> "every month"; 90 -> "every 3 months"; 180 -> "twice a year"; MAX_GOAL_DAYS -> "once a year"
    else -> "every $days days"
}
/** To choose from. Any other number of days works too. */
val rhythms = listOf(7 to "Weekly", 14 to "Every other week", 30 to "Monthly", 90 to "Every 3 months", 180 to "Twice a year")

fun Person.goalText() = if (everyday) (if (togetherDays > 0) "Make time ${every(togetherDays)}" else "You see each other anyway") else when (goalMode) {
    GoalMode.MAX -> every(goalDays)
    GoalMode.NONE -> "no goal"
}.replaceFirstChar { it.uppercase() }

/** The invitation shown when it is time. */
fun Person.nudge() = when (counting) {
    Counts.ANY -> "Say hello"
    Counts.CALLS -> "Call to catch up"
    Counts.VISITS -> if (through) "Plan something" else "Plan to meet"
}

fun Person.reminderTitle() = if (everyday) "Make time for $name?" else when (counting) {
    Counts.ANY -> "Say hello to $name"
    Counts.CALLS -> "Call $name to catch up"
    Counts.VISITS -> if (through) "Plan something with $name" else "Plan to meet $name"
}

/** After something in the calendar. From afar it was probably a call. */
fun Person.askedAbout(name: String? = null, day: String? = null) = (if (apart) "Were you in touch" else "Did you meet") +
    (if (name == null) "" else if (apart) " with $name" else " $name") + (if (day == null) "" else " $day") + "?"

/** Says whom the button reaches, where that is not simply them. */
fun PersonState.callLabel() = if (person.isGroup || person.through) "Call ${reach.person.name.substringBefore(' ')}" else "Call"
fun PersonState.chatLabel() = if (person.isGroup || person.through) "Message ${reach.person.name.substringBefore(' ')}" else "Message"

fun PersonState.goalText() = if (listed) person.goalText() else "Together with ${groups.first().label}"

/** From an older month to a newer one. */
fun monthsName(from: YearMonth, to: YearMonth): String = if (from == to) monthName(to)
    else "${from.format(DateTimeFormatter.ofPattern(if (from.year == to.year) "LLLL" else "LLLL yyyy"))} to ${monthName(to)}"

fun monthName(month: YearMonth): String = month.format(DateTimeFormatter.ofPattern("LLLL yyyy"))

/** Up to here a number of days says when it was. After that it would only say how much, so the month is enough. */
private const val COUNTED_DAYS = 30

/** The month of a day that long ago, or null while it is recent. With the year only where the month alone could be this one. */
fun longAgo(days: Int, today: LocalDate): String? = if (days <= COUNTED_DAYS) null
    else today.minusDays(days.toLong()).let { it.format(DateTimeFormatter.ofPattern(if (it.month == today.month) "LLLL yyyy" else "LLLL")) }

/** When they were last in touch, on their own page. */
fun PersonState.lastTime(days: Int): String {
    val month = longAgo(days, status.today)
    val did = when (person.counting) { Counts.ANY -> if (needed > 1) "together" else "in touch"; Counts.CALLS -> "talked"; Counts.VISITS -> "met" }
    return when {
        // "They wrote" stays true even when a reply in a chat app went unseen.
        status.theyWroteLast -> "They wrote " + if (days == 0) "today" else if (month != null) "in $month" else "${plural(days, "day")} ago"
        days == 0 -> "${did.replaceFirstChar { it.uppercase() }} today"
        month != null -> "Last $did in $month"
        else -> "${plural(days, "day")} ago"
    }
}

fun shortDate(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    today.plusDays(1) -> "Tomorrow"
    else -> date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "d MMM" else "d MMM yyyy"))
}
