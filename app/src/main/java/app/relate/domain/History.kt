package app.relate.domain

import java.time.LocalDate
import java.time.YearMonth

/** Everything that happened on one day, shown as what mattered most: meeting, then talking, then writing. */
data class Day(val date: LocalDate, val events: List<Event>) {
    val main = events.groupBy { it.kind }.let { it[Kind.MEET] ?: it[Kind.CALL] ?: it.getValue(Kind.TEXT) }

    fun describe(): String {
        val ways = main.map { it.direction }.toSet() - Direction.UNKNOWN
        return main.first().copy(direction = ways.singleOrNull() ?: Direction.UNKNOWN).describe()
    }
}

/** How far back history is shown, and so how far back it can be added. */
fun historyStart(today: LocalDate): LocalDate = today.minusMonths(12)

/**
 * The last twelve months, newest first. Months without contact are there too, so a quiet time shows as one,
 * but none from before the first contact: the app cannot know about those.
 */
fun PersonState.history(): List<Pair<YearMonth, List<Day>>> {
    val since = historyStart(status.today)
    val days = events.groupBy { it.date(zone) }.filterKeys { it >= since }.map { (date, all) -> Day(date, all) }
        .sortedByDescending { it.date }.groupBy { YearMonth.from(it.date) }
    if (days.isEmpty()) return emptyList()
    return generateSequence(maxOf(YearMonth.from(status.today), days.keys.max())) { it.minusMonths(1) }
        .takeWhile { it >= days.keys.min() }.map { it to days[it].orEmpty() }.toList()
}
