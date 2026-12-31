package app.closer.domain

import java.time.DateTimeException
import java.time.LocalDate
import java.time.MonthDay

/** A birthday or another date on the contact card. Kept there and nowhere else. */
data class YearlyDate(/** One of ours stays in English here, since it also marks what was shown already. See [Occasion.shown]. */ val label: String, val day: MonthDay, /** The user's own words for it. */ val named: Boolean = false) {
    fun next(today: LocalDate): LocalDate = day.atYear(today.year).let { if (it < today) day.atYear(today.year + 1) else it }
}

/** The next time a date on someone's contact card comes around, or a holiday on which to greet them. */
data class Occasion(val person: Person, val label: String, val named: Boolean, val date: LocalDate, /** Whether to say so in the list and on the day. */ val remind: Boolean,
    val holiday: Holiday? = null, /** As it is on the contact card: [date] can be the 28th of February for the 29th. */ val day: MonthDay? = null) {
    /** As the user reads it. */
    val shown get() = holiday?.label ?: if (named) label else when (label) { BIRTHDAY -> say(label, "Fødselsdag"); ANNIVERSARY -> say(label, "Årsdag"); SPECIAL_DAY -> say(label, "Mærkedag"); else -> label }
    // The user's own words can be about something sad, so they are repeated and nothing is made of them.
    fun title(name: String = person.name) = if (named || holiday != null) "$name: $shown" else say("$name's ", if (name.lastOrNull()?.lowercaseChar() in setOf('s', 'x', 'z')) "$name’ " else "${name}s ") + shown.lowercase()
    /** What to say on the day. */
    fun headline() = if (holiday != null) say("It's ${holiday.inside}. Say hello to ${person.name}", "Det er ${holiday.inside}. Sig hej til ${person.name}") else if (named) title() else say("It's", "Det er") + " ${title()}"
    /** On a holiday the home screen asks. */
    fun invitation() = if (holiday == null) headline() else say("${headline()}?", "Det er ${holiday.inside}. Vil du sige hej til ${person.name}?")
    /** Tells it apart from others about the same person. */
    val key get() = holiday?.key ?: label
}
val Holiday.key get() = "holiday.$name"

private const val NEAR_DAYS = 7L
/** For whoever is reached through others there is usually a gift to find, or a day to agree on. */
private const val NEAR_DAYS_THROUGH = 14L
private val written = Regex("""(?:\d{4}|-)-?(\d\d)-?(\d\d)(?:[T ].*)?""")

/** Contact cards hold 1980-03-14, or --03-14 without a year. Anything else is not guessed at. */
fun yearlyDay(text: String): MonthDay? = written.matchEntire(text.trim())?.destructured?.let { (month, day) ->
    try { MonthDay.of(month.toInt(), day.toInt()) } catch (_: DateTimeException) { null }
}

const val BIRTHDAY = "Birthday"
const val ANNIVERSARY = "Anniversary"
const val SPECIAL_DAY = "Special day"

/** [skipped] are those for whom a holiday today is done, greeted or not. */
fun withOccasions(states: List<PersonState>, dates: Map<Long, List<YearlyDate>>, today: LocalDate, region: String = "", skipped: Set<Long> = emptySet()): List<PersonState> {
    if (skipped.isEmpty() && dates.values.all { it.isEmpty() } && states.all { it.person.holidays.isEmpty() }) return states
    val byId = states.associateBy { it.person.id }
    val paused = states.filter { it.person.paused }.map { it.person.id }.toSet()
    /** Birthdays first: they are about this person alone. */
    val order = compareBy<Occasion>({ it.date }, { it.holiday != null })
    val own = states.associate { s ->
        val p = s.person
        val active = p.id !in paused && (s.listed || s.groups.any { it.id !in paused })
        val birthdays = if (p.isGroup) emptyList() else dates[p.id].orEmpty().map { d -> d.next(today).let { date ->
            // Of a call to the parent Closer cannot tell that it was for the child, so going off to call is enough.
            Occasion(p, d.label, d.named, date, p.remindDates && active && !(p.through && date == today && p.id in skipped), day = d.day) } }
        val holidays = p.greetedOn.map { h ->
            val date = h.next(today, region)
            // Greeted together is greeted, unless that is paused.
            val together = !s.listed && s.groups.any { it.id !in paused && h in byId[it.id]?.person?.greetedOn.orEmpty() }
            Occasion(p, h.label, false, date, active && !together && !(date == today && p.id in skipped), h)
        }
        // The 28th and 29th of February can be the same day. Of two with the same name, the one to remind of stays.
        p.id to (birthdays + holidays).sortedByDescending { it.remind }.distinctBy { it.label.lowercase() to it.date }.sortedWith(order)
    }
    return states.map { s -> s.copy(greetingDone = s.own.any { it in skipped } || s.person.id in skipped, occasions = (own[s.person.id].orEmpty() +
        s.members.flatMap { own[it.person.id].orEmpty() }.filter { it.holiday == null || it.holiday !in s.person.greetedOn }).sortedWith(order)) }
}

/** Someone's day is today, and you have not been in touch with them yet. */
val PersonState.toCongratulate get() = near?.let(::open) ?: false
private fun PersonState.open(o: Occasion) = o.date == status.today && (members.firstOrNull { it.person.id == o.person.id } ?: this).events.none { it.date(zone) == status.today }

/**
 * Whether a hello to them would go unseen: nothing is stored about someone seen every day, also when they are the one to reach a group by, and one of a circle is not
 * enough for its goal. For a holiday it is, so there it counts that the user went off to write or call.
 */
fun PersonState.greetedUnseen(o: Occasion) = (members.firstOrNull { it.person.id == o.person.id } ?: this).let { it.person.through || o.holiday != null && (it.lead.person.everyday || it.needed > 1) }

/**
 * Close enough to mention in the list. A holiday only on the day, or everyone would have the same line for a week.
 * In a group there can be several today: then the first who is still to be greeted.
 */
val PersonState.near: Occasion? get() = occasions.filter { it.remind && !person.paused && it.date <= status.today.plusDays(if (it.holiday != null) 0 else if (it.person.through) NEAR_DAYS_THROUGH else NEAR_DAYS) }
    .let { all -> all.firstOrNull { open(it) } ?: all.firstOrNull() }

/** For their page: of the holidays only the next one, and for a group only whoever is next, so that it stays short. */
fun PersonState.shownOccasions() = if (person.isGroup) occasions.take(1) else (occasions.firstOrNull { it.holiday != null }).let { next -> occasions.filter { it.holiday == null || it == next } }

/** Whom there is still to greet today, by holiday. Someone with a birthday as well is greeted for that. */
fun toGreet(states: List<PersonState>): Map<Holiday, List<PersonState>> = states.filter { it.toCongratulate && it.near?.person?.id == it.person.id && it.near?.holiday != null }
    .sortedWith(byName).groupBy { it.near!!.holiday!! }

fun Occasion.on(today: LocalDate): String = if (date <= today.plusDays(1)) shortDate(date, today) else dayAndMonth(date)
