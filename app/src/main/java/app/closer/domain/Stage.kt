package app.closer.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit.DAYS

/** On how many days an invitation is seen and not taken up, before someone else gets their turn. */
private const val STAY_DAYS = 3
/** How long someone steps back after "Not today", or after being passed over that long. */
private const val STEP_BACK_DAYS = 7

/**
 * Whom Closer invites to say hello to, one person at a time. Usually whoever is easiest. After a hello it is the turn
 * of whoever has waited longest, but not the same day: a hello makes the harder one easier (Aknin & Sandstrom 2024,
 * study 7; that it still does a night later is our guess). Days are epoch days.
 */
data class Stage(
    val day: Long = 0, val id: Long? = null,
    /** The first day of this invitation. */
    val since: Long = 0,
    /** On how many days it was on screen, and the last of them. */
    val seen: Int = 0, val seenOn: Long = 0,
    /** This was the turn of whoever waited longest. */
    val hard: Boolean = false,
    /** The invitation led to a hello. */
    val hello: Boolean = false,
    /** Enough for this day. */
    val quiet: Boolean = false,
    /** Whom the hello was to, until their ring was seen to close. */
    val closing: Long? = null,
    /** Who stepped back, and until when. */
    val aside: Map<Long, Long> = emptyMap(),
) {
    /** For the settings table. */
    fun rows() = mapOf("day" to day, "id" to (id ?: 0), "since" to since, "seen" to seen.toLong(), "seenOn" to seenOn, "hard" to hard.long, "hello" to hello.long, "quiet" to quiet.long, "closing" to (closing ?: 0))
        .mapKeys { "$KEY${it.key}" } + aside.mapKeys { "$ASIDE${it.key}" }

    companion object {
        const val KEY = "stage."
        const val ASIDE = "stage.aside."
        private val Boolean.long get() = if (this) 1L else 0L
        fun of(rows: List<Setting>): Stage {
            val v = rows.associate { it.key to it.value }
            fun get(name: String) = v["$KEY$name"] ?: 0
            return Stage(get("day"), get("id").takeIf { it != 0L }, get("since"), get("seen").toInt(), get("seenOn"), get("hard") == 1L, get("hello") == 1L, get("quiet") == 1L, get("closing").takeIf { it != 0L },
                v.filterKeys { it.startsWith(ASIDE) }.mapKeys { it.key.removePrefix(ASIDE).toLong() })
        }
    }
}

/** Something the user did, not something they received. */
val Event.isHello get() = kind != Kind.TEXT || direction != Direction.IN

/** The user said "In 3 days", and that is now. Not a round later, when it was answered long ago. */
fun PersonState.asked(today: Long) = person.snoozeUntil.let { it != null && it <= today && it > (person.lastNotified ?: 0) && (status.due?.toEpochDay() ?: 0) <= it }

/** Also for someone new: then since they were added. */
private fun PersonState.silence() = status.daysSince ?: DAYS.between(LocalDate.ofEpochDay(person.created), status.today).toInt()

/** Shorter while there are reminders left. After those they come back now and then, on the home screen only. */
fun PersonState.stepBack() = if (ranOut(person, status)) restDays(person) else STEP_BACK_DAYS

private fun PersonState.saidHello() = events.any { it.isHello && it.date(zone) == status.today }

/** It was time, and the user said hello today. */
private fun PersonState.reached() = listed && !status.isDue && saidHello() && status(person, events.filter { it.date(zone) < status.today }, status.today, zone).isDue

private fun PersonState.inviting() = listed && status.isDue && !awaits && toConfirm == null && !resting(person, status)

/** The invitation as it should be now. Asked again with its own answer it stays the same, so it can be worked out anywhere. */
fun chooseStage(was: Stage, states: List<PersonState>): Stage {
    val today = states.firstOrNull()?.status?.today?.toEpochDay() ?: return was
    // Around midnight one of those asking can still be in yesterday.
    if (was.day == today + 1) return was
    // Over once they were in touch. Longer than it can be now means that the reason is gone, or that the clock was wrong.
    val due = states.filter { it.status.isDue }.associateBy { it.person.id }
    val old = was.copy(since = minOf(was.since, today), aside = was.aside.filter { (id, until) -> id in due && until > today && until <= today + due[id]!!.stepBack() },
        closing = was.closing?.takeIf { id -> states.any { it.person.id == id && !it.status.isDue } })
    // Whoever it was, invited or not, seen by Closer at once or only now: that was the hello for today.
    if (old.day != today || !old.hello) states.filter { it.reached() }.let { all -> all.firstOrNull { it.person.id == old.id } ?: all.firstOrNull() }?.let {
        return Stage(today, it.person.id, today, hard = old.hard && it.person.id == old.id, hello = true, quiet = true, closing = it.person.id, aside = old.aside)
    }
    val last = states.firstOrNull { it.person.id == old.id }
    val since = last?.events.orEmpty().filter { it.date(last!!.zone).toEpochDay() >= old.since }
    val hello = old.hello || since.any { it.isHello }
    // A message received closes the ring too, but without a word about it.
    val before = if (hello && !old.hello) old.copy(hello = true, closing = last!!.person.id.takeIf { !last.status.isDue }) else old
    // An invitation that was answered is over, and the next one to the same person is a new one.
    val stands = last != null && last.inviting() && last.person.id !in before.aside && (before.day == today || !before.quiet)

    if (before.day == today) {
        if (before.quiet) return before
        // Reached, planned with or put off: enough for today, and nobody else moves up.
        if (last != null && (hello || !last.status.isDue && since.isNotEmpty() || last.listed && last.status.isDue && !stands)) return before.copy(quiet = true)
        if (stands) return before
    }
    // Heard from them today, or written to them where a call was wanted.
    else if (last != null && (last.saidHello() || !last.status.isDue && since.any { it.date(last.zone).toEpochDay() == today })) return before.copy(day = today, quiet = true)
    val passed = before.day != today && stands && !hello && before.seen >= STAY_DAYS
    val aside = if (passed) before.aside + (last!!.person.id to today + last.stepBack()) else before.aside
    val able = states.filter { it.inviting() && !it.saidHello() }
    val pool = able.filter { it.person.id !in aside }
    // "In 3 days" is a date, whatever was said before it.
    val asked = able.firstOrNull { it.asked(today) && (it in pool || it.person.snoozeUntil == today) }
    // Whoever came back after a pause makes room for someone who has not been asked about yet.
    val yields = before.day != today && last != null && ranOut(last.person, last.status) && pool.any { !ranOut(it.person, it.status) }
    if ((asked == null || asked === last) && stands && !passed && !hello && !yields) return before.copy(day = today, quiet = false)
    val hard = hello && !before.hard
    val easiest = compareBy<PersonState>({ ranOut(it.person, it.status) }, { !it.waiting }, { it.silence() }, { it.person.name.lowercase() })
    val next = asked ?: if (hard) pool.maxWithOrNull(compareBy({ it.silence() }, { it.person.name.lowercase() })) else pool.minWithOrNull(easiest)
    // With nobody to invite, the hello is remembered until there is.
    return if (next == null) before.copy(day = today, id = null, since = today, quiet = false, aside = aside)
        else Stage(today, next.person.id, today, hard = hard && asked == null, closing = before.closing, aside = aside - next.person.id)
}

/** Seen by the user, which counts once a day. While Closer stays closed, nobody loses their turn. */
fun Stage.shown(today: Long) = if (day != today || quiet || seenOn == today) this else copy(seen = seen + 1, seenOn = today)

/** The user is not up to it today. That is an answer, and it is not asked again tomorrow. */
fun Stage.notToday(s: PersonState) = letRest(s).copy(day = s.status.today.toEpochDay(), quiet = true)
/** Not invited to for a while, whoever's turn it is now. */
fun Stage.letRest(s: PersonState) = copy(aside = aside + (s.person.id to s.status.today.toEpochDay() + s.stepBack()))

/** What the home screen opens with. */
sealed interface Card {
    /** Who is on it, if anyone. */
    val state: PersonState? get() = null
    /** You said hello, and see the ring close. */
    data class Closing(override val state: PersonState) : Card
    data class Congratulate(override val state: PersonState, val occasion: Occasion) : Card
    /** The user chose today to say hello. */
    data class Chosen(override val state: PersonState) : Card
    data class Confirm(override val state: PersonState, val plan: Plan) : Card
    data class Invite(override val state: PersonState) : Card
    data object Quiet : Card
}

fun card(stage: Stage, states: List<PersonState>): Card {
    states.firstOrNull { it.person.id == stage.closing && it.listed && !it.status.isDue }?.let { return Card.Closing(it) }
    states.filter { it.listed && it.toCongratulate }.minByOrNull { it.near!!.holiday != null }?.let { return Card.Congratulate(it, it.near!!) }
    // Also someone without a row of their own: the day was chosen on their page.
    toGreetToday(states).firstOrNull()?.let { return Card.Chosen(it) }
    val met = states.filter { it.listed && it.toConfirm != null }.maxByOrNull { it.toConfirm!!.date }?.let { Card.Confirm(it, it.toConfirm!!) }
    // Left unanswered, it does not stand in the way of a hello for long.
    if (met != null && met.plan.date >= met.state.status.today.minusDays(1)) return met
    // A birthday or holiday hello is a hello, and so is one on a chosen day: enough for today. So is "Not today" to one, or a hello out of sight.
    val greeted = states.any { s -> (s.near?.date == s.status.today && s.saidHello()) || s.greetingDone || s.person.helloOn == s.status.today.toEpochDay() && s.greeted }
    return states.firstOrNull { it.person.id == stage.id }?.takeIf { !stage.quiet && !greeted && it.inviting() }?.let(Card::Invite) ?: met.takeIf { !stage.quiet && !greeted } ?: Card.Quiet
}

/** Whom the user chose today to say hello to, and has not yet. */
fun toGreetToday(states: List<PersonState>) = states.filter { it.helloDay == it.status.today }.sortedWith(byName)

/** A short line under a face, only when there is something to know. No days: the ring says enough. */
fun PersonState.note(): String? = near.let { near ->
    if (person.paused) say("Paused", "På pause")
    else if (toConfirm != null && near?.date != status.today) person.askedAbout()
    else if (near != null) "${if (person.isGroup && near.person.id != person.id) near.title(near.person.name.substringBefore(' ')) else near.shown}${if (near.date == status.today) "" else " · ${near.on(status.today)}"}"
    else if (hasPlan && status.isDue) say("Planned", "Planlagt") + ": ${shortDate(listOfNotNull(planned?.date, helloDay).min(), status.today)}"
    else if (waiting) wroteLast() else null
}

/** A prompt only when a hello fits. An open ring never grows more urgent. */
enum class Ring { NEUTRAL, CLOSED, OPEN }

fun PersonState.ring(): Ring {
    val today = status.today.toEpochDay()
    return when {
        person.paused -> Ring.NEUTRAL
        person.everyday -> Ring.CLOSED
        status.due == null -> Ring.NEUTRAL
        !status.isDue -> if (status.daysSince == null) Ring.NEUTRAL else Ring.CLOSED
        !inviting() -> Ring.NEUTRAL
        (asideUntil ?: today) > today -> Ring.NEUTRAL
        else -> Ring.OPEN
    }
}

/** The name and any note are already spoken separately. */
fun PersonState.ringDescription(): String? = when (ring()) {
    Ring.OPEN -> say("Time to ${person.nudge().replaceFirstChar(Char::lowercase)}", "Tid til at " + when (person.counting) {
        Counts.ANY -> "sige hej"; Counts.CALLS -> "ringe og få en snak"; Counts.VISITS -> if (person.through) "planlægge noget" else "aftale noget"
    })
    Ring.CLOSED -> if (person.everyday) say("See every day", "Ses hver dag") else say("In touch", "I kontakt")
    Ring.NEUTRAL -> when {
        person.paused -> null
        status.due == null -> say("No regular reminders", "Ingen faste påmindelser")
        !status.isDue -> say("No reminder due", "Ingen påmindelse lige nu")
        hasPlan || toConfirm != null -> null
        !listed -> null
        else -> say("Reminder set aside", "Påmindelsen er udskudt")
    }
}

fun PersonState.spoken(): String = listOfNotNull(person.name, note(), ringDescription()).joinToString(", ")

/** Everyone in the same place every day. By name, since any other order would be a ranking. */
val byName: Comparator<PersonState> = compareBy({ it.person.paused }, { it.person.name.lowercase() })
