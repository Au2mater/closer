package app.closer.notify

import android.Manifest.permission.POST_NOTIFICATIONS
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
import app.closer.domain.Counts
import app.closer.domain.Kind
import app.closer.domain.MAX_REMINDERS
import app.closer.domain.REPEAT_REMINDER_DAYS
import app.closer.domain.Occasion
import app.closer.domain.PersonState
import app.closer.domain.Setting
import app.closer.domain.byAction
import app.closer.domain.near
import app.closer.domain.callLabel
import app.closer.domain.keepReminder
import app.closer.domain.nextReminder
import app.closer.domain.plural
import app.closer.domain.reminderTitle
import app.closer.domain.shouldNotify
import app.closer.domain.shortDate
import kotlinx.coroutines.launch
import java.time.ZoneId

const val EXTRA_PERSON = "person"
private const val SNOOZE = "app.closer.SNOOZE"
private const val RELAX = "app.closer.RELAX"
private const val DONE = "app.closer.DONE"
private const val MET = "app.closer.MET"
/** Marks the dates already mentioned today. */
private const val SHOWN = "occasion."
/** Marks who was reminded of today. */
private const val REMINDED = "reminded."
private const val EXTRA_KEY = "key"
private const val EXTRA_TIME = "time"
private const val EXTRA_WITH = "with"
private const val IMMUTABLE = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

class Reminders(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    /** Birthdays and other dates that are today, each mentioned once. */
    suspend fun occasions(repository: Repository, zone: ZoneId) {
        val today = repository.today().toEpochDay()
        val states = repository.states()
        for (o in states.filter { !it.person.isGroup }.flatMap { it.occasions }) if (o.remind && o.date.toEpochDay() == today) {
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

    /**
     * Reminds of one person a day, and clears reminders that no longer apply. Whoever the user asked to hear about today
     * comes first, then the order of the list. The others get their turn on the days after.
     */
    suspend fun update(repository: Repository, zone: ZoneId) {
        clearAnswered(repository, zone)
        val today = repository.today().toEpochDay()
        repository.dao.pruneSettings("$REMINDED%", today)
        val reminded = repository.dao.settings("$REMINDED%").map { it.key }
        for (state in repository.states().sortedWith(compareBy<PersonState> { !it.asked(today) }.then(byAction))) {
            val p = state.person
            if (reminded.any { it != "$REMINDED${p.id}" }) continue
            if (!keep(state, zone)) continue
            // A plan that came and went since the last reminder is something new to ask about.
            val news = state.toConfirm != null && state.toConfirm.date.toEpochDay() > (p.lastNotified ?: 0) && (p.snoozeUntil ?: 0) <= today
            // One reminder about someone is enough for a day.
            if (!news && state.near?.date?.toEpochDay() == today) continue
            if (news || shouldNotify(p, state.status, zone)) {
                val number = if (news) 1 else nextReminder(p, state.status)
                if (show(state, last = !p.everyday && number >= MAX_REMINDERS)) {
                    repository.dao.setNotified(p.id, today, number)
                    repository.dao.put(Setting("$REMINDED${p.id}", today))
                    return
                }
            }
        }
    }

    /** The user said "In 3 days", and that is now. */
    private fun PersonState.asked(today: Long) = person.snoozeUntil.let { it != null && it <= today && it > (person.lastNotified ?: 0) }

    private fun keep(state: PersonState, zone: ZoneId) = state.listed && (state.planned == null || state.toConfirm != null) && keepReminder(state.person, state.status, zone)

    fun cancel(personId: Long) = manager.cancel(personId.toInt())
    fun cancelAll() = manager.cancelAll()

    /** Takes down reminders that contact has answered since, without posting new ones. */
    suspend fun clearAnswered(repository: Repository, zone: ZoneId) {
        val shown = manager.activeNotifications.ifEmpty { return }
        val states = repository.states().associateBy { it.person.id }
        for (n in shown) {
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
        val midnight = o.date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val b = builder(if (o.named) o.title() else "It's ${o.title()}", o.person.id).setTimeoutAfter((midnight - context.app.clock.millis()).coerceAtLeast(1))
        state.phone?.let { b.addAction(0, "Call", PendingIntent.getActivity(context, o.person.id.toInt(), callIntent(it), IMMUTABLE)) }
        return post(o.label, o.person.id, b)
    }

    private fun ready(): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && !context.has(POST_NOTIFICATIONS) || !manager.areNotificationsEnabled()) return false
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("reminders", "Reminders", NotificationManager.IMPORTANCE_DEFAULT))
        return true
    }

    private fun show(state: PersonState, last: Boolean): Boolean {
        if (!ready()) return false
        val p = state.person
        val s = state.status
        val lead = state.lead
        val id = p.id.toInt()
        val asked = state.toConfirm
        fun action(name: String) = PendingIntent.getBroadcast(context, id, Intent(context, ReminderActions::class.java).setAction(name).putExtra(EXTRA_PERSON, p.id).apply {
            if (asked != null) putExtra(EXTRA_KEY, asked.entry.key).putExtra(EXTRA_TIME, asked.entry.metAt(state.zone)).putExtra(EXTRA_WITH, asked.with.map { it.id }.toLongArray())
        }, IMMUTABLE)

        val text = listOfNotNull(asked?.let { "It was planned for ${shortDate(it.date, s.today).replaceFirstChar(Char::lowercase)}." } ?: s.daysSince?.takeIf { !p.everyday }?.let { "It's been ${plural(it, "day")}." }, "Last reminder for now.".takeIf { last }).joinToString(" ")
        val b = builder(if (asked != null) "Did you meet ${p.name}?" else p.reminderTitle(), p.id).setContentText(text)
        // A small hello is enough, so writing comes first where it counts.
        val chat = state.chat.takeIf { !p.everyday && asked == null && p.counts == Counts.ANY && it.possible(context) }
        chat?.let { b.addAction(0, "Message", PendingIntent.getActivity(context, id, MessageActivity.intent(context, p.id, it), IMMUTABLE)) }
        if (!p.everyday && asked == null) lead.phone?.let { b.addAction(0, state.callLabel(), PendingIntent.getActivity(context, id, callIntent(it), IMMUTABLE)) }
        if (asked != null) {
            // If others seem to have been there too, the page shows who before anything is noted.
            if (asked.with.map { it.id }.toSet() == state.members.map { it.person.id }.ifEmpty { listOf(p.id) }.toSet()) b.addAction(0, "We met", action(MET))
        // There is room for three, and opening the reminder offers the rest.
        } else if (!last || chat == null || lead.phone == null) b.addAction(0, if (p.everyday) "We did" else if (p.counts == Counts.VISITS) "We met" else "Caught up", action(DONE))
        if (last) b.addAction(0, "Less often", action(RELAX)) else if (chat == null || lead.phone == null) b.addAction(0, "In $REPEAT_REMINDER_DAYS days", action(SNOOZE))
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
                else if (intent.action == RELAX) app.repository.relax(p.id)
                else {
                    val kind = if (p.everyday) Kind.MEET else when (p.counts) {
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
