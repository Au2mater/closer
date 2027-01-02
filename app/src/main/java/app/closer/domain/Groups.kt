package app.closer.domain

import java.time.LocalDate
import java.time.ZoneId

/** A group someone belongs to, and how to call it on their own page. */
data class GroupRef(val id: Long, val label: String)

/**
 * Someone, or a group, as the app shows them: name, goal and history after groups are taken into account.
 * For changes, edit the stored row; the person here can carry values that come from a group.
 */
data class PersonState(
    val watched: Watched, val events: List<Event>, val status: Status, val zone: ZoneId,
    val members: List<PersonState> = emptyList(), val groups: List<GroupRef> = emptyList(),
    /** Seen every day because a group is, not by their own setting. */
    val everydayViaGroup: Boolean = false,
    /** The group has a name of its own instead of its members' names. */
    val named: Boolean = false,
    /** What the calendar holds, soonest first. Of a repeating entry only the next date. */
    val plans: List<Plan> = emptyList(),
    /** Was in the calendar and is over; only the user knows whether it happened. */
    val toConfirm: Plan? = null,
    /** Birthdays and other dates on the contact card, soonest first; for a group, those of everyone in it. */
    val occasions: List<Occasion> = emptyList(),
    /** Today's holiday is over for them or someone in the group: "Not today", or greeted where Closer does not look. Also once it is no longer chosen. */
    val greetingDone: Boolean = false,
    /** The one through whom the user reaches them. */
    val via: PersonState? = null,
    /** For a group: who was part of each moment. */
    private val present: Map<Pair<String, String>, Set<Long>> = emptyMap(),
    /** For presentation only. The stage still owns the invitation schedule. */
    val asideUntil: Long? = null,
) {
    val person get() = watched.person
    /** Has a row and reminders of their own, rather than through a group. */
    val listed get() = groups.isEmpty() || person.solo
    /** They wrote last. Only for texts, where the app also sees the user's replies; in chat apps it would often be wrong. */
    val waiting get() = status.theyWroteLast && status.last?.source == Event.SMS && !person.paused && !person.everyday
    /** Seeing each other within one round of the goal, so there is no need to ask for more. */
    val planned get() = plans.firstOrNull()?.takeIf { it.date <= status.today.plusDays((if (person.everyday) person.togetherDays else person.goalDays).toLong()) }
    /** The day chosen to say hello, until it is done or over. A hello before that day does not replace it: it may be about something on the day itself. */
    val helloDay get() = person.helloOn?.let(LocalDate::ofEpochDay)?.takeIf { !person.paused && canGreet && it >= status.today && !(it == status.today && greeted) }
    /** Said hello today, to any of them: on a chosen day one is enough, also in a circle. */
    val greeted get() = (members + this).any { s -> s.events.any { it.isHello && it.date(zone) == status.today } }
    /** A plan, or a day to say hello, soon enough to leave it at that. */
    val hasPlan get() = planned != null || helloDay?.let { it <= status.today.plusDays(person.goalDays.toLong()) } == true
    /** Something to wait for. On the chosen day itself there is no more waiting. */
    val awaits get() = planned != null || hasPlan && helloDay != status.today
    /** Whether there is a way to say hello: someone without a phone may have nobody in between. */
    val canGreet get() = !person.everyday && (!person.through || via != null)
    /** The people behind it: one, or everyone in the group. */
    val own get() = members.map { it.person.id }.ifEmpty { listOf(person.id) }.toSet()
    /** How many of a group have to take part before it counts. */
    val needed get() = if (person.isGroup && !person.oneForAll && !person.everyday) 2 else 1
    /** A small hello is enough to begin, unless the goal asks for a call or a visit, or for more than one of them. */
    val writeFirst get() = person.counting == Counts.ANY && needed == 1
    /** Nothing was seen, and the app has not looked for a year yet: they may well be in touch in a way it cannot see. */
    val unknown get() = events.isEmpty() && status.daysSince == null && person.created > historyStart(status.today).toEpochDay()
    val phone get() = watched.phones.firstOrNull()
    /** Whom to call or write: for a group, whoever of them was in touch last. */
    val lead: PersonState get() = members.sortedWith(compareBy({ it.person.everyday }, { -(it.status.last?.time ?: 0) })).let { m -> m.firstOrNull { it.phone != null } ?: m.firstOrNull() } ?: this

    /** Whom the buttons call or write. Not who is credited with it: that a parent was called does not mean that the child was. */
    val reach: PersonState get() = if (person.through) via ?: this else lead

    /** Who took part, when that was not simply everyone. */
    fun who(events: List<Event>): String? = events.flatMap { present[it.moment].orEmpty() }.toSet().let { who -> members.filter { it.person.id in who } }
        .takeIf { it.isNotEmpty() && it.size < members.size }?.let { joinNames(it.map { m -> m.person.name }) }
}

/** Whether someone reached through others was with the one in between that time. */
fun PersonState.withVia(events: List<Event>) = via?.takeIf { v -> v.events.any { a -> events.any { it.moment == a.moment } } }?.person?.name?.let { say("With", "Med") + " ${it.substringBefore(' ')}" }

/**
 * Who may have been there as well: for a child the parent, and for a parent the children. Offered, never assumed.
 * Not someone seen every day, about whom nothing is stored, nor someone who is here only to reach others.
 */
fun PersonState.alongside(all: List<PersonState>): List<PersonState> = when {
    person.everyday -> emptyList()
    person.through -> all.filter { it.person.id == via?.person?.id && (!it.listed || it.person.goalMode != GoalMode.NONE) }
    else -> all.filter { it.listed && it.person.through && it.via?.person?.id in own }
}.filter { !it.person.everyday && it.members.none { m -> m.person.everyday } }

/** The same call, message or meeting, whoever it is stored with. */
val Event.moment get() = source to sourceKey

fun joinNames(names: List<String>, short: List<String> = names.map { it.substringBefore(' ') }): String {
    fun join(n: List<String>) = when {
        n.size < 2 -> n.firstOrNull().orEmpty()
        n.size < 4 -> n.dropLast(1).joinToString(", ") + " & " + n.last()
        else -> "${n[0]}, ${n[1]} & ${n.size - 2} ${say("more", "andre")}"
    }
    return join(names).takeIf { it.length <= 24 } ?: join(short)
}
/** The first word of what a group is called would leave someone out. */
fun joinPeople(people: List<PersonState>) = joinNames(people.map { it.person.name }, people.map { if (it.person.isGroup) it.person.name else it.person.name.substringBefore(' ') })

/**
 * One counts for all: any contact with any member. Otherwise only what at least two of them shared: something logged, or a message to a group chat.
 */
private fun groupEvents(oneForAll: Boolean, byMoment: Map<Pair<String, String>, List<Event>>): List<Event> {
    val counted = if (oneForAll) byMoment.values
        else byMoment.values.filter { same -> same.first().let { it.source == Event.MANUAL || it.kind == Kind.TEXT && it.direction == Direction.OUT } && same.distinctBy { it.personId }.size > 1 }
    return counted.map { it.first() }.sortedByDescending { it.time }
}

fun states(all: List<Watched>, memberships: List<Membership>, events: List<Event>, today: LocalDate, zone: ZoneId): List<PersonState> {
    val groups = all.filter { it.person.isGroup }.associateBy { it.person.id }
    val singles = all.filterNot { it.person.isGroup }
    val names = singles.associate { it.person.id to it.person.name }
    val memberIds = memberships.groupBy({ it.groupId }, { it.personId })
    val groupIds = memberships.groupBy({ it.personId }, { it.groupId })
    val byPerson = events.groupBy { it.personId }

    fun label(g: Person, without: Long? = null) =
        g.name.ifBlank { joinNames(memberIds[g.id].orEmpty().filter { it != without }.mapNotNull { names[it] }.sortedBy { it.lowercase() }) }

    val alone = singles.map { w ->
        val own = w.person
        val mine = groupIds[own.id].orEmpty().mapNotNull { groups[it]?.person }
        val viaGroup = mine.mapNotNull { it.everydaySince }.minOrNull().takeIf { own.everydaySince == null }
        val listed = mine.isEmpty() || own.solo
        // Without a row of their own they are as far away as the group, where that is said.
        val shown = own.copy(everydaySince = own.everydaySince ?: viaGroup, afar = own.afar || !listed && mine.any { it.afar }, goalMode = if (listed) own.goalMode else GoalMode.NONE,
            togetherDays = if (listed) own.togetherDays else 0)
        val history = byPerson[own.id].orEmpty()
        PersonState(w.copy(person = shown), visible(shown, history, zone), status(shown, history, today, zone), zone,
            groups = mine.map { GroupRef(it.id, label(it, own.id)) }, everydayViaGroup = viaGroup != null)
    }
    val between = alone.associateBy { it.person.id }
    val people = alone.map { s -> s.person.via?.let { s.copy(via = between[it]) } ?: s }
    val byId = people.associateBy { it.person.id }
    return people + groups.values.map { w ->
        val members = memberIds[w.person.id].orEmpty().mapNotNull { byId[it] }.sortedBy { it.person.name.lowercase() }
        val via = members.takeIf { all -> all.isNotEmpty() && all.all { it.person.through } }?.let { all -> all.firstNotNullOfOrNull { it.via } }
        val shown = w.person.copy(name = label(w.person), via = if (members.isNotEmpty() && members.all { it.person.through }) via?.person?.id ?: 0 else null)
        // A meeting with others stays theirs too, even if one of them has become everyday since.
        val stored = members.flatMap { m -> if (m.person.everyday) byPerson[m.person.id].orEmpty().filter { it.kind covers Kind.MEET } else m.events }.groupBy { it.moment }
        val open = members.flatMap { it.events }.map { it.moment }.toSet()
        val moments = stored.filter { (moment, same) -> moment in open || same.size > 1 }
        val history = groupEvents(shown.oneForAll || shown.everyday, moments)
        PersonState(w.copy(person = shown), visible(shown, history, zone), status(shown, history, today, zone), zone,
            members = members, via = via, present = moments.mapValues { (_, same) -> same.map { it.personId }.toSet() }, named = w.person.name.isNotBlank())
    }
}
