package app.closer.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

fun plural(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"

fun Event.describe(): String {
    val what = when (kind) {
        Kind.DO -> "You did something for them"
        Kind.MEET -> "Met up"
        Kind.CALL -> when (direction) {
            Direction.OUT -> "You called"; Direction.IN -> "They called"; Direction.UNKNOWN -> "Talked"
        }
        Kind.TEXT -> when (direction) {
            Direction.OUT -> "You wrote"; Direction.IN -> "They wrote"; Direction.UNKNOWN -> "Messaged"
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
fun Person.nudge() = when (counts) {
    Counts.ANY -> "Say hello"
    Counts.CALLS -> "Call to catch up"
    Counts.VISITS -> "Plan to meet"
}

fun Person.reminderTitle() = if (everyday) "Make time for $name?" else when (counts) {
    Counts.ANY -> "Say hello to $name"
    Counts.CALLS -> "Call $name to catch up"
    Counts.VISITS -> "Plan to meet $name"
}

/** For a group it says whom the button reaches. */
fun PersonState.callLabel() = if (person.isGroup) "Call ${lead.person.name.substringBefore(' ')}" else "Call"
fun PersonState.chatLabel() = if (person.isGroup) "Message ${lead.person.name.substringBefore(' ')}" else "Message"

fun PersonState.goalText() = if (listed) person.goalText() else "Together with ${groups.first().label}"

/** From an older month to a newer one. */
fun monthsName(from: YearMonth, to: YearMonth): String = if (from == to) monthName(to)
    else "${from.format(DateTimeFormatter.ofPattern(if (from.year == to.year) "LLLL" else "LLLL yyyy"))} to ${monthName(to)}"

fun monthName(month: YearMonth): String = month.format(DateTimeFormatter.ofPattern("LLLL yyyy"))

fun shortDate(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    today.plusDays(1) -> "Tomorrow"
    else -> date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "d MMM" else "d MMM yyyy"))
}
