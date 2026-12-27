package app.closer.domain

import java.time.DateTimeException
import java.time.LocalDate
import java.time.MonthDay
import java.time.format.DateTimeFormatter

/** A birthday or another date on the contact card. Only read from there, so it is kept in one place. */
data class YearlyDate(val label: String, val day: MonthDay, /** The user's own words for it. */ val named: Boolean = false) {
    fun next(today: LocalDate): LocalDate = day.atYear(today.year).let { if (it < today) day.atYear(today.year + 1) else it }
}

/** The next time a date on someone's contact card comes around. */
data class Occasion(val person: Person, val label: String, val named: Boolean, val date: LocalDate, /** Whether to say so in the list and on the day. */ val remind: Boolean) {
    // The user's own words can be about something sad, so they are repeated and nothing is made of them.
    fun title(name: String = person.name) = if (named) "$name: $label" else "$name's ${label.lowercase()}"
}

private const val NEAR_DAYS = 7L
private val written = Regex("""(?:\d{4}|-)-?(\d\d)-?(\d\d)(?:[T ].*)?""")

/** Contact cards hold 1980-03-14, or --03-14 without a year. Anything else is not guessed at. */
fun yearlyDay(text: String): MonthDay? = written.matchEntire(text.trim())?.destructured?.let { (month, day) ->
    try { MonthDay.of(month.toInt(), day.toInt()) } catch (_: DateTimeException) { null }
}

fun withOccasions(states: List<PersonState>, dates: Map<Long, List<YearlyDate>>, today: LocalDate): List<PersonState> {
    if (dates.values.all { it.isEmpty() }) return states
    val paused = states.filter { it.person.paused }.map { it.person.id }.toSet()
    val people = states.filter { !it.person.isGroup }.associate { s ->
        val p = s.person
        val remind = p.remindDates && p.id !in paused && (s.listed || s.groups.any { it.id !in paused })
        p.id to dates[p.id].orEmpty().map { Occasion(p, it.label, it.named, it.next(today), remind) }
            // The 28th and 29th of February can be the same day.
            .distinctBy { it.label.lowercase() to it.date }.sortedBy { it.date }
    }
    return states.map { s -> s.copy(occasions = people[s.person.id] ?: s.members.flatMap { people[it.person.id].orEmpty() }.sortedBy { it.date }) }
}

/** Someone's day is today, and you have not been in touch with them yet. */
val PersonState.toCongratulate get() = near?.takeIf { it.date == status.today }?.let { o ->
    (members.firstOrNull { it.person.id == o.person.id } ?: this).events.none { it.date(zone) == status.today }
} ?: false

/** Close enough to mention in the list. */
val PersonState.near get() = occasions.firstOrNull { it.remind && !person.paused && it.date <= status.today.plusDays(NEAR_DAYS) }

fun Occasion.on(today: LocalDate): String = if (date <= today.plusDays(1)) shortDate(date, today) else date.format(DateTimeFormatter.ofPattern("d MMM"))
