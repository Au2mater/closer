package app.closer.domain

import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit.DAYS
import kotlin.math.abs

/** Within this many days the name of a day can only mean one. */
private const val NEARBY_DAYS = 6L
/** A longer title from the calendar is more than a glance. */
private const val SHORT_TITLE = 40

/** Something that happened with someone, or is planned. */
private class Moment(val date: LocalDate, val ahead: Boolean, val rung: Int, val time: Long, val say: (String) -> String)

/**
 * What the home screen says when there is nobody to invite: whatever is nearest to today, a plan or something that was, in a plain sentence.
 * Null if there is nothing within a few days, and then it says nothing. It never leads to a task: whoever it is time for is left out
 * unless there is a plan, and so are messages, of which there can be many and some still wait for a reply.
 */
fun quietLine(people: List<PersonState>): String? {
    val today = people.firstOrNull()?.status?.today ?: return null
    val shown = people.filter { !it.person.paused && !it.person.everyday && (!it.status.isDue || it.planned != null) }
    val was = shown.flatMap { s -> s.events.filter { it.kind != Kind.TEXT }.map { s to it } }.map { (s, e) ->
        Moment(e.date(s.zone), false, ladder.indexOf(e.kind), e.time) { day -> "${e.did(s.person.through)} ${together(shown, e)} $day" }
    }
    // In the user's own words, since who it is about is only a guess. One that lasts for days may have begun already.
    val planned = shown.flatMap { it.plans }.filter { it.entry.title.trim().length in 1..SHORT_TITLE }.map { p ->
        Moment(maxOf(p.date, today), true, 0, -p.entry.begin) { day -> "${p.entry.title.trim()} $day" }
    }
    return (was + planned).filter { abs(DAYS.between(today, it.date)) <= NEARBY_DAYS && (it.ahead || it.date <= today) }
        .maxWithOrNull(compareBy({ -abs(DAYS.between(today, it.date)) }, { it.ahead }, { it.rung }, { it.time }))
        ?.let { it.say(dayName(it.date, today)) }
}

private fun Event.did(through: Boolean) = when (kind) {
    Kind.DO -> if (through) say("You did something with", "Du lavede noget med") else say("You did something for", "Du gjorde noget for")
    Kind.MEET -> say("You saw", "Du så")
    else -> say("You talked with", "Du talte med")
}

/** Everyone who was part of it, each once: not also as someone in a group that is named already. */
private fun together(people: List<PersonState>, e: Event): String {
    val there = people.filter { s -> s.events.any { it.moment == e.moment } }
    val inGroups = there.filter { it.person.isGroup }.flatMap { it.own }.toSet()
    val named = there.filter { it.person.isGroup || it.person.id !in inGroups }
    // Of a group, only those who were there.
    return named.singleOrNull()?.let { it.who(listOf(e)) } ?: joinPeople(named)
}

/** In the language of the sentence, whatever the phone speaks. Danish tells the Sunday that was from the one to come. */
private fun dayName(date: LocalDate, today: LocalDate) = when (date) {
    today -> say("today", "i dag")
    today.minusDays(1) -> say("yesterday", "i går")
    today.plusDays(1) -> say("tomorrow", "i morgen")
    else -> date.dayOfWeek.getDisplayName(TextStyle.FULL, wordLocale).let { say("on $it", if (date < today) "i ${it}s" else "på $it") }
}
