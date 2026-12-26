package app.relate.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Something in the phone's calendar. Only held in memory: titles say a lot, so they are never stored. */
data class Entry(val id: Long, val begin: Long, val end: Long, val title: String, val emails: Set<String> = emptySet(), val allDay: Boolean = false) {
    val key get() = "calendar-$id-$begin"
    /** Whole days are given as days in UTC. */
    fun date(zone: ZoneId): LocalDate = Instant.ofEpochMilli(begin).atZone(if (allDay) ZoneOffset.UTC else zone).toLocalDate()
}

/** The calendar as last read, with what the user said about it. The answers are stored; they hold ids and no titles. */
data class Agenda(val entries: List<Entry> = emptyList(), val answers: Map<String, Long> = emptyMap()) {
    /** Whether the user said an entry, on all its dates, is with this person or group. Null if they never said. */
    fun about(e: Entry, id: Long) = answers[aboutKey(e.id, id)]?.let { it == 1L }
    fun notMet(e: Entry, id: Long) = notMetKey(e, id) in answers

    companion object {
        const val ANSWERS = "calendar."
        const val NOT_MET = "calendar.notMet."
        fun aboutKey(entry: Long, id: Long) = "calendar.with.$entry.$id"
        fun notMetKey(e: Entry, id: Long) = "$NOT_MET${e.key}.$id"
    }
}

/** A calendar entry, and everyone in the app who is or seems to be part of it. */
data class Plan(val entry: Entry, val with: Set<Long>, val date: LocalDate)

private val notLetters = Regex("""[^\p{L}\p{N}]+""")
private fun words(s: String) = cleanName(s).split(notLetters).filter { it.isNotEmpty() }
private fun List<String>.has(phrase: List<String>) = phrase.any { it.length > 1 } && windowed(phrase.size).any { it == phrase }

/**
 * Who an entry is about: guests by email address, or people named in the title. A first name is enough,
 * unless it fits more than one person here. This may be wrong, so it only ever leads to a question.
 */
private fun whoIsIn(e: Entry, people: List<PersonState>, groups: List<PersonState>): Set<Long> {
    val title = words(e.title)
    val guests = people.filter { p -> p.watched.identities.any { it.kind == IdentityKind.EMAIL && it.normalized in e.emails } }
    val named = people.filter { p ->
        val names = p.watched.identities.filter { it.kind == IdentityKind.NAME && it.channel == Channel.ANY }.map { it.value } + p.person.name
        names.any { title.has(words(it)) }
    }
    val firstNames = people.groupBy { words(it.person.name).firstOrNull() }
    val byFirstName = firstNames.filter { (name, who) -> name != null && who.size == 1 && title.has(listOf(name)) }.values.flatten()
    val together = groups.filter { it.named && title.has(words(it.person.name)) }.flatMap { it.members }.filter { it in people }
    return (guests + named + byFirstName + together).map { it.person.id }.toSet()
}

/** How long after a plan it still makes sense to ask whether it happened. */
private const val ASK_ABOUT = 30 * 86_400_000L

/** Adds what the calendar says: the next plan, and the last one that may have happened without being noted. */
fun withPlans(states: List<PersonState>, agenda: Agenda, now: Long): List<PersonState> {
    if (agenda.entries.isEmpty()) return states
    val people = states.filter { !it.person.isGroup && !it.person.everyday }
    val groups = states.filter { it.person.isGroup && !it.person.everyday }
    val byId = states.associateBy { it.person.id }
    fun ids(s: PersonState) = s.members.map { it.person.id }.ifEmpty { listOf(s.person.id) }

    class Read(val entry: Entry, val chosen: Set<Long>, val who: Set<Long>)
    val all = agenda.entries.filter { it.end > now - ASK_ABOUT }.sortedBy { it.begin }.map { e ->
        val chosen = states.filter { agenda.about(e, it.person.id) == true }.map { it.person.id }.toSet()
        val guessed = if (e.allDay) emptySet() else whoIsIn(e, people, groups).filter { agenda.about(e, it) != false }
        Read(e, chosen, chosen.flatMap { ids(byId.getValue(it)) }.toSet() + guessed)
    }.filter { it.who.isNotEmpty() }
    return states.map { s ->
        val p = s.person
        if (p.paused) return@map s
        val own = ids(s).toSet()
        val mine = all.filter { r ->
            // Someone seen every day is part of many entries; only a chosen one is time set aside for them.
            p.id in r.chosen || !p.everyday && agenda.about(r.entry, p.id) != false && r.who.count { it in own } >= s.needed
        }.map { r -> Plan(r.entry, r.who.filter { it == p.id || !agenda.notMet(r.entry, it) }.toSet(), r.entry.date(s.zone)) }
        val met = s.events.firstOrNull { it.kind == Kind.MEET }?.date(s.zone)
        val known = listOfNotNull(met, p.seenUntil?.let(LocalDate::ofEpochDay), p.everydaySince?.let { LocalDate.ofEpochDay(it - 1) }).maxOrNull()
        s.copy(next = mine.firstOrNull { it.entry.end > now },
            toConfirm = mine.lastOrNull { it.entry.end <= now && !agenda.notMet(it.entry, p.id) }?.takeIf { known == null || it.date > known })
    }
}
