package app.closer.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Something in the phone's calendar. Only held in memory: titles say a lot, so they are never stored. */
data class Entry(
    val id: Long, val begin: Long, val end: Long, val title: String, val emails: Set<String> = emptySet(), val allDay: Boolean = false,
    /** The repeating entry this is one date of; a date moved on its own gets another id. */
    val series: Long = id,
    /** Whether the user could have written it. Not so on a calendar someone only lets them read. */
    val own: Boolean = true,
) {
    val key get() = "calendar-$id-$begin"
    /** Whole days are given as days in UTC. */
    fun date(zone: ZoneId): LocalDate = Instant.ofEpochMilli(begin).atZone(if (allDay) ZoneOffset.UTC else zone).toLocalDate()
    /** When you last saw each other, if it happened: a holiday together lasts until its last day. */
    fun metAt(zone: ZoneId): Long = if (!allDay) begin
        else Instant.ofEpochMilli(end - 1).atZone(ZoneOffset.UTC).toLocalDate().atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
}

/** One of the calendars on the phone, and whether Closer reads it. [own] means the user can add to it, which others can also allow on theirs. */
data class CalendarChoice(val id: Long, val name: String, val account: String, val own: Boolean, val on: Boolean, val synced: Boolean = true, val owner: String? = null) {
    val mine get() = own && (owner == null || owner.equals(account, ignoreCase = true))
    companion object {
        const val CHOSEN = "reads.calendar."
        fun key(id: Long) = "$CHOSEN$id"
    }
}

/** The calendar as last read, with what the user said about it. The answers are stored; they hold ids and no titles. */
data class Agenda(val entries: List<Entry> = emptyList(), val answers: Map<String, Long> = emptyMap(), val loaded: Boolean = false,
    val calendars: List<CalendarChoice> = emptyList()) {
    /** Whether the user said an entry, on all its dates, is with this person or group. Null if they never said. */
    fun about(e: Entry, id: Long) = answers[aboutKey(e.series, id)]?.let { it == 1L }
    /** A no also settles the earlier dates of a repeating entry. */
    fun notMet(e: Entry, id: Long) = answers[notMetKey(e.series, id)].let { it != null && it >= e.begin }

    companion object {
        const val ANSWERS = "calendar."
        const val NOT_MET = "calendar.notMet."
        fun aboutKey(series: Long, id: Long) = "calendar.with.$series.$id"
        fun notMetKey(series: Long, id: Long) = "$NOT_MET$series.$id"
    }
}

/** A calendar entry, and everyone in the app who is or seems to be part of it. */
data class Plan(val entry: Entry, val with: List<Person>, val date: LocalDate)

private val notLetters = Regex("""[^\p{L}\p{N}]+""")
private fun words(s: String) = cleanName(s).split(notLetters).filter { it.isNotEmpty() }
private fun List<String>.has(phrase: List<String>) = phrase.any { it.length > 1 } && windowed(phrase.size).any { it == phrase }

/**
 * Who an entry is about: guests by email address, or people named in the title. A first name is enough,
 * unless it fits more than one person here. This may be wrong, so it only ever leads to a question.
 */
private class Names(private val people: List<PersonState>, groups: List<PersonState>) {
    private val names = people.map { p -> p to (p.watched.identities.filter { it.kind == IdentityKind.NAME && it.channel == Channel.ANY }.map { it.value } + p.person.name).map(::words)
        // "Emil" is often all there is of a child's name, and then only a first name: "Lunch with Emil Berg" is about someone else, if he is here too.
        .filter { !p.person.through || it.size > 1 } }
    private val firstNames = people.groupBy { words(it.person.name).firstOrNull() }.filter { (name, who) -> name != null && who.size == 1 }.map { (name, who) -> listOf(name!!) to who }
    private val groupNames = groups.filter { it.named }.map { g -> words(g.person.name) to g.members.filter { it in people } }

    fun whoIsIn(e: Entry): Set<Long> {
        val title = words(e.title)
        val guests = if (e.emails.isEmpty()) emptyList() else people.filter { p -> p.watched.identities.any { it.kind == IdentityKind.EMAIL && it.normalized in e.emails } }
        val named = names.filter { (_, all) -> all.any(title::has) }.map { it.first }
        val others = (firstNames + groupNames).filter { (name, _) -> title.has(name) }.flatMap { it.second }
        return (guests + named + others).map { it.person.id }.toSet()
    }
}

/** How long after a plan it still makes sense to ask whether it happened. */
private const val ASK_ABOUT = 30 * 86_400_000L

/** Adds what the calendar says: the next plan, and the last one that may have happened without being noted. */
fun withPlans(states: List<PersonState>, agenda: Agenda, now: Long): List<PersonState> {
    if (agenda.entries.isEmpty()) return states
    val people = states.filter { !it.person.isGroup && !it.person.everyday }
    val groups = states.filter { it.person.isGroup && !it.person.everyday }
    val names = Names(people, groups)
    val byId = states.associateBy { it.person.id }
    fun ids(s: PersonState) = s.members.map { it.person.id }.ifEmpty { listOf(s.person.id) }

    class Read(val entry: Entry, val chosen: Set<Long>, val who: Set<Long>)
    val all = agenda.entries.filter { it.end > now - ASK_ABOUT }.sortedBy { it.begin }.map { e ->
        val chosen = states.filter { agenda.about(e, it.person.id) == true }.map { it.person.id }.toSet()
        val guessed = if (e.allDay) emptySet() else names.whoIsIn(e)
        Read(e, chosen, (chosen.flatMap { ids(byId.getValue(it)) } + guessed).filter { agenda.about(e, it) != false && !agenda.notMet(e, it) }.toSet())
    }.filter { it.who.isNotEmpty() }
    return states.map { s ->
        val p = s.person
        if (p.paused) return@map s
        val own = ids(s).toSet()
        val mine = all.filter { r ->
            // Someone seen every day is part of many entries; only a chosen one is time set aside for them.
            (p.id in r.chosen || !p.everyday && agenda.about(r.entry, p.id) != false) && r.who.count { it in own } >= s.needed
        }.map { r -> Plan(r.entry, r.who.map { byId.getValue(it).person }.sortedBy { it.name.lowercase() }, r.entry.date(s.zone)) }
        // From afar a call is what it was about.
        val met = s.events.filter { it.kind covers if (p.apart) Kind.CALL else Kind.MEET }.maxOfOrNull { it.date(s.zone) }
        val known = listOfNotNull(met, p.seenUntil?.let(LocalDate::ofEpochDay), p.everydaySince?.let { LocalDate.ofEpochDay(it - 1) }).maxOrNull()
        s.copy(plans = mine.filter { it.entry.end > now }.distinctBy { it.entry.series },
            toConfirm = mine.lastOrNull { it.entry.end <= now && !agenda.notMet(it.entry, p.id) }?.takeIf { known == null || it.date > known })
    }
}
