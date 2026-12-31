package app.closer.domain

import java.time.LocalDate
import java.time.YearMonth

/** Everything that happened on one day, shown as what mattered most: something done for them, then meeting, then talking, then writing. */
data class Day(val date: LocalDate, val events: List<Event>) {
    val main = events.highest().let { top -> events.filter { it.kind == top } }

    fun describe(through: Boolean = false): String {
        main.mapNotNull { it.note }.distinct().let { if (it.isNotEmpty()) return it.joinToString(", ") }
        val ways = main.map { it.direction }.toSet() - Direction.UNKNOWN
        return main.first().copy(direction = ways.singleOrNull() ?: Direction.UNKNOWN).describe(through)
    }
}

/** Nothing from before this day is kept, shown or can be added. */
fun historyStart(today: LocalDate): LocalDate = today.minusMonths(12)

/**
 * The last twelve months, newest first. Months without contact are there too, so a quiet time shows as one.
 * For someone seen every day it starts when that did, since what came before is not shown. Empty if nothing happened at all.
 */
fun PersonState.history(): List<Pair<YearMonth, List<Day>>> {
    val since = historyStart(status.today)
    val days = events.groupBy { it.date(zone) }.filterKeys { it >= since }.map { (date, all) -> Day(date, all) }
        .sortedByDescending { it.date }.groupBy { YearMonth.from(it.date) }
    if (days.isEmpty()) return emptyList()
    val first = YearMonth.from(maxOf(since, person.everydaySince?.let(LocalDate::ofEpochDay) ?: since))
    return generateSequence(maxOf(YearMonth.from(status.today), days.keys.max())) { it.minusMonths(1) }
        .takeWhile { it >= first }.map { it to days[it].orEmpty() }
        // With someone seen every day, a month without time set aside is nothing to mention.
        .filter { (_, days) -> !person.everyday || days.isNotEmpty() }.toList()
}

/**
 * For each day, how many rungs it was below the highest reached with them until then. Never compared with anyone else, and what comes
 * later never makes an earlier day smaller. Meeting and doing something for them are both the top: one favour should not dim every visit after it.
 */
fun List<Pair<YearMonth, List<Day>>>.belowHighest(): Map<LocalDate, Int> {
    var highest = 0
    return flatMap { it.second }.sortedBy { it.date }.associate { day ->
        val rung = ladder.indexOf(day.main.first().kind).coerceAtMost(ladder.indexOf(Kind.MEET))
        highest = maxOf(highest, rung)
        day.date to highest - rung
    }
}

/** One month with something in it, or several in a row without. Newest first, like the history itself. */
data class Stretch(val from: YearMonth, val to: YearMonth, val days: List<Day>)

/** Empty months in a row are one line: honest, but not a pile to scroll past before saying hello. */
fun List<Pair<YearMonth, List<Day>>>.stretches(): List<Stretch> = fold(emptyList()) { all, (month, days) ->
    val last = all.lastOrNull()
    if (days.isEmpty() && last != null && last.days.isEmpty()) all.dropLast(1) + last.copy(from = month) else all + Stretch(month, month, days)
}
