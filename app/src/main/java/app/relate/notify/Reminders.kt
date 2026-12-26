package app.relate.notify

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
import app.relate.MainActivity
import app.relate.R
import app.relate.app
import app.relate.data.Repository
import app.relate.data.has
import app.relate.domain.Counts
import app.relate.domain.Kind
import app.relate.domain.MAX_REMINDERS
import app.relate.domain.REPEAT_REMINDER_DAYS
import app.relate.domain.PersonState
import app.relate.domain.callLabel
import app.relate.domain.keepReminder
import app.relate.domain.nextReminder
import app.relate.domain.plural
import app.relate.domain.reminderTitle
import app.relate.domain.shouldNotify
import app.relate.domain.shortDate
import kotlinx.coroutines.launch
import java.time.ZoneId

const val EXTRA_PERSON = "person"
private const val SNOOZE = "app.relate.SNOOZE"
private const val RELAX = "app.relate.RELAX"
private const val DONE = "app.relate.DONE"
private const val MET = "app.relate.MET"
private const val EXTRA_KEY = "key"
private const val EXTRA_TIME = "time"
private const val EXTRA_WITH = "with"
private const val IMMUTABLE = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

class Reminders(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    /** Reminds about whoever is due, and clears reminders that no longer apply. */
    suspend fun update(repository: Repository, zone: ZoneId) {
        clearAnswered(repository, zone)
        val today = repository.today().toEpochDay()
        for (state in repository.states()) {
            val p = state.person
            if (!keep(state, zone)) continue
            // A plan that came and went since the last reminder is something new to ask about.
            val news = state.toConfirm != null && state.toConfirm.date.toEpochDay() > (p.lastNotified ?: 0) && (p.snoozeUntil ?: 0) <= today
            if (news || shouldNotify(p, state.status, zone)) {
                val number = if (news) 1 else nextReminder(p, state.status)
                if (show(state, last = !p.everyday && number >= MAX_REMINDERS)) repository.dao.setNotified(p.id, today, number)
            }
        }
    }

    private fun keep(state: PersonState, zone: ZoneId) = state.listed && (state.planned == null || state.toConfirm != null) && keepReminder(state.person, state.status, zone)

    fun cancel(personId: Long) = manager.cancel(personId.toInt())
    fun cancelAll() = manager.cancelAll()

    /** Takes down reminders that contact has answered since, without posting new ones. */
    suspend fun clearAnswered(repository: Repository, zone: ZoneId) {
        val shown = manager.activeNotifications.map { it.id.toLong() }.ifEmpty { return }
        val states = repository.states().associateBy { it.person.id }
        for (id in shown) if (states[id]?.let { keep(it, zone) } != true) cancel(id)
    }

    private fun show(state: PersonState, last: Boolean): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && !context.has(POST_NOTIFICATIONS) || !manager.areNotificationsEnabled()) return false
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("reminders", "Reminders", NotificationManager.IMPORTANCE_DEFAULT))
        val p = state.person
        val s = state.status
        val lead = state.lead
        val id = p.id.toInt()
        val open = Intent(context, MainActivity::class.java).putExtra(EXTRA_PERSON, p.id)
        val asked = state.toConfirm
        fun action(name: String) = PendingIntent.getBroadcast(context, id, Intent(context, ReminderActions::class.java).setAction(name).putExtra(EXTRA_PERSON, p.id).apply {
            if (asked != null) putExtra(EXTRA_KEY, asked.entry.key).putExtra(EXTRA_TIME, asked.entry.metAt(state.zone)).putExtra(EXTRA_WITH, asked.with.map { it.id }.toLongArray())
        }, IMMUTABLE)

        val text = listOfNotNull(asked?.let { "It was planned for ${shortDate(it.date, s.today).replaceFirstChar(Char::lowercase)}." } ?: s.daysSince?.takeIf { !p.everyday }?.let { "It's been ${plural(it, "day")}." }, "Last reminder for now.".takeIf { last }).joinToString(" ")
        val b = NotificationCompat.Builder(context, "reminders")
            .setSmallIcon(R.drawable.ic_people)
            .setContentTitle(if (asked != null) "Did you meet ${p.name}?" else p.reminderTitle())
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(PendingIntent.getActivity(context, id, open, IMMUTABLE))
            .setAutoCancel(true)
        if (!p.everyday && asked == null) lead.phone?.let { b.addAction(0, state.callLabel(), PendingIntent.getActivity(context, id, callIntent(it), IMMUTABLE)) }
        if (asked != null) {
            // If others seem to have been there too, the page shows who before anything is noted.
            if (asked.with.map { it.id }.toSet() == state.members.map { it.person.id }.ifEmpty { listOf(p.id) }.toSet()) b.addAction(0, "We met", action(MET))
        } else b.addAction(0, if (p.everyday) "We did" else if (p.counts == Counts.VISITS) "We met" else "Caught up", action(DONE))
        if (last) b.addAction(0, "Less often", action(RELAX)) else b.addAction(0, "In $REPEAT_REMINDER_DAYS days", action(SNOOZE))
        return try { manager.notify(id, b.build()); true } catch (e: SecurityException) { false }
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
