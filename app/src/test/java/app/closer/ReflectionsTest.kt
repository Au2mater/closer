package app.closer

import app.closer.ui.ThemeOfDay.*
import app.closer.ui.dailyReflection
import app.closer.ui.reflections
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ReflectionsTest {
    @Test fun quietDaysFollowTheCalendar() {
        val start = LocalDate.of(2028, 2, 28)
        val cycle = List(20) { dailyReflection(start.plusDays(it.toLong())) }
        assertEquals(20, cycle.distinct().size)
        val questions = cycle.map { it.endsWith("?") }
        assertEquals(10, questions.count { it })
        (questions + questions.first()).zipWithNext().forEach { (a, b) -> assertNotEquals(a, b) }
        assertEquals(cycle.first(), dailyReflection(start))
        assertEquals(cycle.first(), dailyReflection(start.plusDays(20)))
        assertTrue(cycle.all { it.isNotBlank() && it.length <= 45 })
    }

    @Test fun themesAreBalancedAndChangeEvenWhenTheCycleRestarts() {
        assertEquals(mapOf(Gratitude to 5, Affirmation to 4, Reflection to 4,
            Reassurance to 3, Appreciation to 3, Generosity to 1),
            reflections.groupingBy { it.first }.eachCount())
        val themes = reflections.map { it.first }
        (themes + themes.first()).zipWithNext().forEach { (a, b) -> assertNotEquals(a, b) }
    }
}
