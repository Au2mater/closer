package app.closer.notify

import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.CalendarContract
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.closer.MainActivity
import app.closer.R
import app.closer.app
import app.closer.data.Repository
import app.closer.data.has
import app.closer.domain.askedAbout
import app.closer.domain.Counts
import app.closer.domain.Holiday
import app.closer.domain.Kind
import app.closer.domain.joinPeople
import app.closer.domain.key
import app.closer.domain.say
import app.closer.domain.toGreet
import app.closer.domain.MAX_REMINDERS
import app.closer.domain.REPEAT_REMINDER_DAYS
import app.closer.domain.Occasion
import app.closer.domain.PersonState
import app.closer.domain.Setting
import app.closer.domain.Card
import app.closer.domain.card
import app.closer.domain.near
import app.closer.domain.callLabel
import app.closer.domain.chatLabel
import app.closer.domain.keepReminder
import app.closer.domain.helloTitle
import app.closer.domain.nextReminder
import app.closer.domain.toGreetToday
import app.closer.domain.reminderTitle
import app.closer.domain.shouldNotify
import app.closer.domain.shortDate
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

const val EXTRA_PERSON = "person"
private const val SNOOZE = "app.closer.SNOOZE"
private const val RELAX = "app.closer.RELAX"
private const val DONE = "app.closer.DONE"
private const val MET = "app.closer.MET"
private const val TALKED = "app.closer.TALKED"
/** Marks the dates already mentioned today. */
private const val SHOWN = "occasion."
/** Marks who was reminded of today. */
private const val REMINDED = "reminded."
/** Marks a reminder of a day the user chose to say hello. */
private const val CHOSEN = "chosen"
/** Stands for no one person: a reminder about several. */
private const val EVERYONE = 0
private const val EXTRA_KEY = "key"
private const val EXTRA_TIME = "time"
private const val EXTRA_SERIES = "series"
private const val EXTRA_BEGIN = "begin"
private const val EXTRA_WITH = "with"
private const val IMMUTABLE = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

class Reminders(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    /** Birthdays, other dates and holidays that are today, each mentioned once. */
    suspend fun occasions(repository: Repository, zone: ZoneId) {
        val today = repository.today().toEpochDay()
        val states = repository.states()
        greetings(repository, states, today, zone)
        for (o in states.filter { !it.person.isGroup }.flatMap { it.occasions }) if (o.holiday == null && o.remind && o.date.toEpochDay() == today) {
            val key = "$SHOWN${o.person.id}.${o.label}"
            val state = states.first { it.person.id == o.person.id }
            if (repository.dao.setting(key) != today && show(o, state, zone)) {
                repository.dao.put(Setting(key, today))
                // Instead of one still showing from before.
                cancel(o.person.id); state.groups.forEach { cancel(it.id) }
            }
        }
        repository.dao.pruneSettings("$SHOWN%", today)
    }

    /** One for each holiday that is today, however many people it is about. */
    private suspend fun greetings(repository: Repository, states: List<PersonState>, today: Long, zone: ZoneId) {
        for ((holiday, people) in toGreet(states)) {
            fun mark(s: PersonState) = "$SHOWN${s.person.id}.${holiday.key}"
            if (people.all { repository.dao.setting(mark(it)) == today }) continue
            // Someone can have been chosen since the last one, which this one then replaces.
            val shown = if (people.size == 1) show(people.single().near!!, people.single(), zone) else show(holiday, people, zone)
            if (!shown) continue
            for (s in people) {
                repository.dao.put(Setting(mark(s), today))
                cancel(s.person.id); s.groups.forEach { cancel(it.id) }
                if (people.size > 1) manager.cancel(holiday.key, s.person.id.toInt())
            }
            if (people.size == 1) manager.cancel(holiday.key, EVERYONE)
        }
    }

    /**
     * Reminds of one person a day, and clears reminders that no longer apply. First whether a plan happened, then the
     * one person the home screen invites the user to say hello to, then time with someone seen every day.
     */
    suspend fun update(repository: Repository, zone: ZoneId) {
        clearAnswered(repository, zone)
        val today = repository.today().toEpochDay()
        repository.dao.pruneSettings("$REMINDED%", today)
        val reminded = repository.dao.settings("$REMINDED%").map { it.key }
        val states = repository.states()
        val invited = (card(repository.stage(states).copy(closing = null), states) as? Card.Invite)?.state
        // The user's own plan for today, so nobody else comes up.
        val chosen = toGreetToday(states)
        if (chosen.isNotEmpty()) {
            remindChosen(repository, states, chosen.filter { "$REMINDED${it.person.id}" !in reminded }, today, zone)
            return
        }
        // Someone else's turn: one invitation at a time here too.
        if (invited != null) for (s in states) if (s.person.id != invited.person.id && s.toConfirm == null && !s.person.everyday) cancel(s.person.id)
        for (state in states.filter { it.toConfirm != null }.sortedBy { it.toConfirm!!.date } + listOfNotNull(invited) + states.filter { it.person.everyday && it.toConfirm == null }) {
            val p = state.person
            if (reminded.any { it != "$REMINDED${p.id}" }) continue
            if (!keep(state, zone)) continue
            // A plan that came and went since the last reminder is something new to ask about.
            val news = state.toConfirm != null && state.toConfirm.date.toEpochDay() > (p.lastNotified ?: 0) && (p.snoozeUntil ?: 0) <= today
            // One reminder about someone is enough for a day, also once the greeting is done.
            if (!news && (state.near?.date?.toEpochDay() == today || state.greetingDone)) continue
            if (news || shouldNotify(p, state.status, zone)) {
                // A question about a plan is no new start: nobody was in touch as far as we know.
                val number = if (news) nextReminder(p, state.status).coerceAtMost(MAX_REMINDERS) else nextReminder(p, state.status)
                if (show(state, last = !news && !p.everyday && number >= MAX_REMINDERS)) {
                    repository.dao.setNotified(p.id, today, number)
                    repository.dao.put(Setting("$REMINDED${p.id}", today))
                    return
                }
            }
        }
    }

    /** One for all of them. Whoever had their birthday or holiday reminder this morning needs no second. */
    private suspend fun remindChosen(repository: Repository, states: List<PersonState>, chosen: List<PersonState>, today: Long, zone: ZoneId) {
        val people = chosen.filterNot { it.remindedThisMorning() }.ifEmpty { return }
        if (!showChosen(people, zone)) return
        for (s in people) {
            // Not one of the reminders that run out, but reason enough to leave them alone for the next days.
            // Not where there is a plan to ask about, which would then seem to have been asked about already.
            if (s.toConfirm == null && s.plans.none { it.date.toEpochDay() <= today }) repository.dao.setNotified(s.person.id, today, nextReminder(s.person, s.status) - 1)
            repository.dao.put(Setting("$REMINDED${s.person.id}", today))
        }
        // Instead of any still showing from before.
        for (s in states) if (s.toConfirm == null && !s.person.everyday) cancel(s.person.id)
    }

    private fun PersonState.remindedThisMorning() = near?.date == status.today || greetingDone

    /** [again] is for one that only changes, which is no news. */
    private fun showChosen(people: List<PersonState>, zone: ZoneId, again: Boolean = false): Boolean {
        if (!ready()) return false
        val s = people.singleOrNull()
        val id = s?.person?.id ?: EVERYONE.toLong()
        val b = builder(if (s != null) s.person.helloTitle() else names(people), id).setContentText(say("As you planned", "Som du har planlagt")).setOnlyAlertOnce(true).setSilent(again).untilMidnight(people.first().status.today, zone)
        s?.chat?.takeIf { it.possible(context) }?.let { b.addAction(0, s.chatLabel(), PendingIntent.getActivity(context, id.toInt(), MessageActivity.intent(context, id, it), IMMUTABLE)) }
        s?.reach?.phone?.let { b.addAction(0, s.callLabel(), PendingIntent.getActivity(context, id.toInt(), if (s.person.through || s.lead.person.everyday) MessageActivity.call(context, id, it) else callIntent(it), IMMUTABLE)) }
        return post(CHOSEN, id, b)
    }

    private fun keep(state: PersonState, zone: ZoneId) = state.listed && (!state.awaits || state.toConfirm != null) && keepReminder(state.person, state.status, zone)

    fun cancel(personId: Long) = manager.cancel(personId.toInt())
    /** Also the one for a holiday. */
    fun cancelAbout(personId: Long) { for (n in manager.activeNotifications) if (n.id == personId.toInt()) manager.cancel(n.tag, n.id) }
    fun cancelAll() = manager.cancelAll()

    /** Takes down reminders that contact has answered since, without posting new ones. */
    suspend fun clearAnswered(repository: Repository, zone: ZoneId) {
        val shown = manager.activeNotifications.ifEmpty { return }
        val states = repository.states().associateBy { it.person.id }
        val greet = toGreet(states.values.toList())
        for (n in shown) {
            val holiday = Holiday.entries.firstOrNull { it.key == n.tag }
            if (holiday != null) {
                val left = greet[holiday].orEmpty()
                if (n.id == EVERYONE && left.isNotEmpty()) {
                    // Without those who were greeted meanwhile.
                    if (n.notification.extras.getString(Notification.EXTRA_TEXT) != names(left)) show(holiday, left, zone)
                } else if (left.none { it.person.id.toInt() == n.id }) manager.cancel(n.tag, n.id)
                continue
            }
            if (n.tag == CHOSEN) {
                val left = toGreetToday(states.values.toList()).filterNot { it.remindedThisMorning() }
                if (n.id != EVERYONE) { if (left.none { it.person.id.toInt() == n.id }) manager.cancel(n.tag, n.id) }
                else if (left.isEmpty()) manager.cancel(n.tag, n.id)
                // Without those who were greeted meanwhile.
                else if (n.notification.extras.getString(Notification.EXTRA_TITLE) != names(left)) { if (left.size == 1) manager.cancel(n.tag, n.id); showChosen(left, zone, again = true) }
                continue
            }
            val state = states[n.id.toLong()]
            val stays = when {
                state == null -> false
                n.tag == null -> keep(state, zone)
                // Not read yet since the app started, so there is nothing to compare with.
                state.person.id !in repository.dates.value -> true
                else -> state.occasions.any { it.label == n.tag && it.remind && it.date == repository.today() }
            }
            if (!stays) manager.cancel(n.tag, n.id)
        }
    }

    private fun builder(title: String, id: Long) = NotificationCompat.Builder(context, "reminders")
        .setSmallIcon(R.drawable.ic_people)
        .setContentTitle(title)
        .setCategory(NotificationCompat.CATEGORY_REMINDER)
        .setContentIntent(PendingIntent.getActivity(context, id.toInt(), Intent(context, MainActivity::class.java).putExtra(EXTRA_PERSON, id), IMMUTABLE))
        .setAutoCancel(true)

    private fun post(tag: String?, id: Long, b: NotificationCompat.Builder) = try { manager.notify(tag, id.toInt(), b.build()); true } catch (e: SecurityException) { false }

    /** A birthday or other date, on the day and gone after it. */
    private fun show(o: Occasion, state: PersonState, zone: ZoneId): Boolean {
        if (!ready()) return false
        val id = o.person.id
        val b = builder(o.headline(), id).untilMidnight(o.date, zone)
        val chat = state.chat.takeIf { (o.holiday != null || state.person.through) && it.possible(context) }
        chat?.let { b.addAction(0, state.chatLabel(), PendingIntent.getActivity(context, id.toInt(), MessageActivity.intent(context, id, it), IMMUTABLE)) }
        state.reach.phone?.let { b.addAction(0, state.callLabel(), PendingIntent.getActivity(context, id.toInt(), if (o.holiday != null || state.person.through) MessageActivity.call(context, id, it) else callIntent(it), IMMUTABLE)) }
        return post(o.key, id, b)
    }

    /** A holiday with several people to greet. It opens the home screen, which goes through them one by one. */
    private fun show(holiday: Holiday, people: List<PersonState>, zone: ZoneId): Boolean {
        if (!ready()) return false
        return post(holiday.key, EVERYONE.toLong(), builder(say("It's", "Det er") + " ${holiday.inside}", EVERYONE.toLong()).setContentText(names(people)).setOnlyAlertOnce(true).untilMidnight(people.first().status.today, zone))
    }
    private fun names(people: List<PersonState>) = say("Say hello to", "Sig hej til") + " ${joinPeople(people)}"

    private fun NotificationCompat.Builder.untilMidnight(day: LocalDate, zone: ZoneId) =
        setTimeoutAfter((day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - context.app.clock.millis()).coerceAtLeast(1))

    private fun ready(): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && !context.has(POST_NOTIFICATIONS) || !manager.areNotificationsEnabled()) return false
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("reminders", say("Reminders", "Påmindelser"), NotificationManager.IMPORTANCE_DEFAULT))
        return true
    }

    private fun show(state: PersonState, last: Boolean): Boolean {
        if (!ready()) return false
        val p = state.person
        val s = state.status
        /** Seeing them starts with a word to whoever is in between, so that takes the place of a call. */
        val ask = p.through && p.counting == Counts.VISITS
        val id = p.id.toInt()
        val asked = state.toConfirm
        fun action(name: String) = PendingIntent.getBroadcast(context, id, Intent(context, ReminderActions::class.java).setAction(name).putExtra(EXTRA_PERSON, p.id).apply {
            if (asked != null) putExtra(EXTRA_KEY, asked.entry.key).putExtra(EXTRA_TIME, asked.entry.metAt(state.zone)).putExtra(EXTRA_SERIES, asked.entry.series).putExtra(EXTRA_BEGIN, asked.entry.begin).putExtra(EXTRA_WITH, asked.with.map { it.id }.toLongArray())
        }, IMMUTABLE)

        val text = listOfNotNull(asked?.let { shortDate(it.date, s.today).replaceFirstChar(Char::lowercase).let { day -> say("It was planned for $day.", "Det var planlagt til $day.") } }, say("Last reminder for now.", "Sidste påmindelse i denne omgang.").takeIf { last }).joinToString(" ")
        val b = builder(if (asked != null) p.askedAbout(p.name) else p.reminderTitle(), p.id).setContentText(text)
        val chat = state.chat.takeIf { !p.everyday && asked == null && (state.writeFirst || ask) && it.possible(context) }
        val phone = state.reach.phone.takeIf { !ask || chat == null }
        chat?.let { b.addAction(0, state.chatLabel(), PendingIntent.getActivity(context, id, MessageActivity.intent(context, p.id, it), IMMUTABLE)) }
        if (!p.everyday && asked == null) phone?.let { b.addAction(0, state.callLabel(), PendingIntent.getActivity(context, id, if (p.through) MessageActivity.call(context, p.id, it) else callIntent(it), IMMUTABLE)) }
        if (asked != null) {
            // If others seem to have been there too, the page shows who before anything is noted.
            if (asked.with.map { it.id }.toSet() == state.own) {
                val ways = listOfNotNull(say("We met", "Vi sås") to MET, (say("We talked", "Vi talte sammen") to TALKED).takeIf { !p.everyday })
                // From afar it was probably a call.
                for ((label, way) in if (p.apart) ways.reversed() else ways) b.addAction(0, label, action(way))
            }
        // There is room for three, and opening the reminder offers the rest.
        } else if (!last || chat == null || phone == null) b.addAction(0, if (p.everyday) say("We did", "Det har jeg gjort") else if (p.counting == Counts.VISITS) say("We met", "Vi sås") else say("Been in touch", "Vi har været i kontakt"), action(DONE))
        if (last) b.addAction(0, say("Less often", "Sjældnere"), action(RELAX)) else if (chat == null || phone == null) b.addAction(0, say("In $REPEAT_REMINDER_DAYS days", "Om $REPEAT_REMINDER_DAYS dage"), action(SNOOZE))
        return post(null, p.id, b)
    }
}

fun callIntent(phone: String) = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phone, null))
fun textIntent(phone: String) = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", phone, null))
/** A new entry in the calendar app. The name in the title is how it is recognised afterwards. */
fun planIntent(name: String) = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.Events.TITLE, name)

/** The buttons on a reminder. */
class ReminderActions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.app
        val pending = goAsync()
        app.scope.launch {
            try {
                val dao = app.repository.dao
                val id = intent.getLongExtra(EXTRA_PERSON, 0)
                Reminders(app).cancel(id)
                val p = dao.person(id) ?: return@launch
                val today = app.repository.today()
                if (intent.action == SNOOZE) dao.setSnooze(p.id, today.toEpochDay() + REPEAT_REMINDER_DAYS)
                else if (intent.action == MET) app.repository.met(intent.getStringExtra(EXTRA_KEY)!!, intent.getLongExtra(EXTRA_TIME, 0),
                    intent.getLongArrayExtra(EXTRA_WITH)!!.filter { dao.person(it) != null })
                else if (intent.action == TALKED) app.repository.talked(intent.getStringExtra(EXTRA_KEY)!!, intent.getLongExtra(EXTRA_SERIES, 0), intent.getLongExtra(EXTRA_BEGIN, 0),
                    intent.getLongExtra(EXTRA_TIME, 0), intent.getLongArrayExtra(EXTRA_WITH)!!.filter { dao.person(it) != null })
                else if (intent.action == RELAX) app.repository.relax(p.id)
                else {
                    val kind = if (p.everyday) Kind.MEET else when (p.counting) {
                        Counts.ANY, Counts.CALLS -> Kind.CALL; Counts.VISITS -> Kind.MEET
                    }
                    // A call was with one of them, unless it takes more to count; a meeting with everyone.
                    val state = app.repository.states().first { it.person.id == p.id }
                    val with = if ((kind == Kind.MEET || state.needed > 1) && state.members.isNotEmpty()) state.members.map { it.person.id } else listOf(state.lead.person.id)
                    app.repository.log(with, kind, today)
                }
            } finally { pending.finish() }
        }
    }
}
