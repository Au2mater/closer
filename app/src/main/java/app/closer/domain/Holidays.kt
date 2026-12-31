package app.closer.domain

import java.time.DayOfWeek.SUNDAY
import java.time.LocalDate
import java.time.chrono.HijrahDate
import java.time.temporal.TemporalAdjusters.dayOfWeekInMonth
import java.time.temporal.TemporalAdjusters.lastInMonth

/**
 * A day on which the user wants to greet some people. Worked out on the phone, since the app has no internet.
 * Stored by name, so a name never changes.
 */
enum class Holiday(private val en: String, private val da: String, /** About one person rather than everyone who comes together. */ val personal: Boolean = false,
    /** Follows the moon as it is seen locally, so it can be a day off. */ val approximate: Boolean = false) {
    CHRISTMAS("Christmas", "Jul"), NEW_YEAR("New Year", "Nytår"), VALENTINES_DAY("Valentine's Day", "Valentinsdag", personal = true), EASTER("Easter", "Påske"),
    MOTHERS_DAY("Mother's Day", "Mors dag", personal = true), FATHERS_DAY("Father's Day", "Fars dag", personal = true),
    EID_AL_FITR("Eid al-Fitr", "Eid al-fitr", approximate = true), EID_AL_ADHA("Eid al-Adha", "Eid al-adha", approximate = true),
    HANUKKAH("Hanukkah", "Hanukka");

    val label get() = say(en, da)
    /** Within a sentence, where Danish has a small letter. */
    val inside get() = say(en, da.replaceFirstChar(Char::lowercase))

    /** The next time it comes around, today included. [region] is a country code; an unknown one gets the most common day. */
    fun next(today: LocalDate, region: String): LocalDate =
        // The Islamic year is shorter, so its days move through ours. The last one can have been in the year before.
        if (this == EID_AL_FITR || this == EID_AL_ADHA) HijrahDate.from(today).get(java.time.temporal.ChronoField.YEAR).let { y -> (y..y + 1).map { islamic(it) } }.first { it >= today }
        else (today.year..today.year + 1).map { on(it, region) }.first { it >= today }

    private fun islamic(year: Int) = LocalDate.from(if (this == EID_AL_FITR) HijrahDate.of(year, 10, 1) else HijrahDate.of(year, 12, 10))

    private fun on(year: Int, region: String): LocalDate {
        fun day(month: Int, day: Int) = LocalDate.of(year, month, day)
        fun sunday(n: Int, month: Int) = day(month, 1).with(dayOfWeekInMonth(n, SUNDAY))
        fun lastSunday(month: Int) = day(month, 1).with(lastInMonth(SUNDAY))
        return when (this) {
            CHRISTMAS -> when (region) { in christmasEve -> day(12, 24); in julianChristmas -> day(1, 7); else -> day(12, 25) }
            NEW_YEAR -> day(1, 1)
            VALENTINES_DAY -> if (region == "BR") day(6, 12) else day(2, 14)
            EASTER -> if (region in orthodoxEaster) orthodoxEaster(year) else easter(year)
            MOTHERS_DAY -> when (region) {
                "GB", "IE" -> easter(year).minusDays(21)
                "NO" -> sunday(2, 2)
                "FR" -> lastSunday(5).let { if (it == easter(year).plusDays(49)) sunday(1, 6) else it }
                "SE" -> lastSunday(5)
                "ES", "PT", "HU", "LT", "RO" -> sunday(1, 5)
                "PL" -> day(5, 26)
                "MX" -> day(5, 10)
                in arab -> day(3, 21)
                else -> sunday(2, 5)
            }
            FATHERS_DAY -> when (region) {
                "DK" -> day(6, 5)
                "NO", "SE", "FI", "IS", "EE" -> sunday(2, 11)
                "DE" -> easter(year).plusDays(39)
                "AT", "BE" -> sunday(2, 6)
                "CH", "LT" -> sunday(1, 6)
                "ES", "PT", "IT" -> day(3, 19)
                "PL" -> day(6, 23)
                "AU", "NZ" -> sunday(1, 9)
                "BR" -> sunday(2, 8)
                in arab -> day(6, 21)
                else -> sunday(3, 6)
            }
            HANUKKAH -> hanukkah(year)
            EID_AL_FITR, EID_AL_ADHA -> error("Not in our calendar")
        }
    }

    companion object {
        private val christmasEve = setOf("DK", "NO", "SE", "FI", "IS", "DE", "AT", "CH", "PL", "CZ", "SK", "HU", "EE", "LV", "LT")
        private val julianChristmas = setOf("RU", "BY", "RS", "ME", "MK", "GE", "EG", "ET")
        private val orthodoxEaster = julianChristmas + setOf("GR", "CY", "RO", "BG", "UA", "MD")
        private val arab = setOf("EG", "AE", "SA", "JO", "LB", "SY", "IQ", "KW", "QA", "BH", "OM", "PS", "YE", "LY", "SD")
    }
}

/** The first whole day, 25 Kislev; it begins the evening before. By the rules of the Hebrew calendar (Dershowitz and Reingold). */
internal fun hanukkah(year: Int): LocalDate {
    /** Days from the start of the calendar to the new year, before the last two corrections. */
    fun elapsed(y: Int): Long {
        val months = (235L * y - 234) / 19
        val day = months * 29 + (12084 + 13753 * months) / 25920
        return if (3 * (day + 1) % 7 < 3) day + 1 else day
    }
    fun newYear(y: Int): Long = elapsed(y).let { it + if (elapsed(y + 1) - it == 356L) 2 else if (it - elapsed(y - 1) == 382L) 1 else 0 }
    // The Hebrew year that began this autumn.
    val y = year + 3761
    // The month before it is a day longer in a long year.
    val long = (newYear(y + 1) - newYear(y)) % 10 == 5L
    return LocalDate.ofEpochDay(newYear(y) - HEBREW_EPOCH + 30 + (if (long) 30 else 29) + 24)
}
/** From the start of the Hebrew calendar to 1970. */
private const val HEBREW_EPOCH = 1373427L + 719163

/** When it is next, as far as that can be known. */
fun Holiday.nextText(today: LocalDate, region: String) = next(today, region).let { shortDate(it, today).let { day -> if (approximate && it != today) say("About ", "Omkring ") + day.replaceFirstChar(Char::lowercase) else day } }

/** The anonymous Gregorian algorithm. */
internal fun easter(year: Int): LocalDate {
    val a = year % 19; val b = year / 100; val c = year % 100
    val h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
    val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7
    val n = h + l - 7 * ((a + 11 * h + 22 * l) / 451) + 114
    return LocalDate.of(year, n / 31, n % 31 + 1)
}

/** Meeus' Julian algorithm. The two calendars are 13 days apart until 2100. */
internal fun orthodoxEaster(year: Int): LocalDate {
    val d = (19 * (year % 19) + 15) % 30
    val n = d + (2 * (year % 4) + 4 * (year % 7) - d + 34) % 7 + 114
    return LocalDate.of(year, n / 31, n % 31 + 1).plusDays(13)
}

private fun names(holidays: String) = holidays.split(',').filter { it.isNotBlank() }.toSet()

/** The holidays on which the user wants to greet this person or group. */
val Person.greetedOn: Set<Holiday> get() = names(holidays).let { on -> Holiday.entries.filter { it.name in on }.toSet() }

/** Names this version does not know stay, as they can come from the backup of a newer one. */
fun Person.greetOn(h: Holiday, on: Boolean) = copy(holidays = names(holidays).let { if (on) it + h.name else it - h.name }.joinToString(","))
fun Person.greetAlso(more: String) = copy(holidays = (names(holidays) + names(more)).joinToString(","))

/** What can be chosen: a couple has no Mother's Day, but she does, on her own page. */
fun Person.holidayChoices() = Holiday.entries.filter { !isGroup || !it.personal }

/** What was chosen most for others, to offer first for someone new. */
fun usualHolidays(others: List<Person>): List<Holiday> = others.flatMap { it.greetedOn }.filter { !it.personal }.groupingBy { it }.eachCount()
    .entries.sortedWith(compareBy({ -it.value }, { it.key })).take(3).map { it.key }
