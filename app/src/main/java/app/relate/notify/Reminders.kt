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
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.relate.MainActivity
import app.relate.R
import app.relate.app
import app.relate.data.Repository
import app.relate.data.has
import app.relate.domain.Counts
import app.relate.domain.Direction
import app.relate.domain.Kind
import app.relate.domain.MAX_REMINDERS
import app.relate.domain.REPEAT_REMINDER_DAYS
import app.relate.domain.Status
import app.relate.domain.Watched
import app.relate.domain.keepReminder
import app.relate.domain.nextReminder
import app.relate.domain.plural
import app.relate.domain.reminderTitle
import app.relate.domain.shouldNotify
import app.relate.domain.status
import kotlinx.coroutines.launch
import java.time.ZoneId

const val EXTRA_PERSON = "person"
private const val SNOOZE = "app.relate.SNOOZE"
private const val RELAX = "app.relate.RELAX"
private const val DONE = "app.relate.DONE"
private const val IMMUTABLE = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

class Reminders(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    /** Reminds about whoever is due, and clears reminders that no longer apply. */
    suspend fun update(repository: Repository, zone: ZoneId) {
        val today = repository.today()
        for (w in repository.dao.people()) {
            val s = status(w.person, repository.dao.events(w.person.id), today, zone)
            if (!keepReminder(w.person, s, zone)) cancel(w.person.id)
            else if (shouldNotify(w.person, s, zone)) {
                val number = nextReminder(w.person, s, zone)
                if (show(w, s, last = !w.person.everyday && number >= MAX_REMINDERS)) repository.dao.setNotified(w.person.id, today.toEpochDay(), number)
            }
        }
    }

    fun cancel(personId: Long) = manager.cancel(personId.toInt())
    fun cancelAll() = manager.cancelAll()

    /** Takes down reminders that contact has answered since, without posting new ones. */
    suspend fun clearAnswered(repository: Repository, zone: ZoneId) {
        for (shown in manager.activeNotifications.map { it.id.toLong() }) {
            val p = repository.dao.person(shown)
            if (p == null || !keepReminder(p, status(p, repository.dao.events(shown), repository.today(), zone), zone)) cancel(shown)
        }
    }

    private fun show(w: Watched, s: Status, last: Boolean): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && !context.has(POST_NOTIFICATIONS) || !manager.areNotificationsEnabled()) return false
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("reminders", "Reminders", NotificationManager.IMPORTANCE_DEFAULT))
        val p = w.person
        val id = p.id.toInt()
        val open = Intent(context, MainActivity::class.java).putExtra(EXTRA_PERSON, p.id)
        fun action(name: String) = PendingIntent.getBroadcast(context, id,
            Intent(context, ReminderActions::class.java).setAction(name).putExtra(EXTRA_PERSON, p.id), IMMUTABLE)

        val text = listOfNotNull(s.daysSince?.takeIf { !p.everyday }?.let { "It's been ${plural(it, "day")}." }, "Last reminder for now.".takeIf { last }).joinToString(" ")
        val b = NotificationCompat.Builder(context, "reminders")
            .setSmallIcon(R.drawable.ic_people)
            .setContentTitle(p.reminderTitle())
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(PendingIntent.getActivity(context, id, open, IMMUTABLE))
            .setAutoCancel(true)
        if (!p.everyday) w.phones.firstOrNull()?.let { b.addAction(0, "Call", PendingIntent.getActivity(context, id, callIntent(it), IMMUTABLE)) }
        b.addAction(0, if (p.everyday) "We did" else if (p.counts == Counts.VISITS) "We met" else "Caught up", action(DONE))
        if (last) b.addAction(0, "Less often", action(RELAX)) else b.addAction(0, "In $REPEAT_REMINDER_DAYS days", action(SNOOZE))
        return try { manager.notify(id, b.build()); true } catch (e: SecurityException) { false }
    }
}

fun callIntent(phone: String) = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phone, null))
fun textIntent(phone: String) = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", phone, null))

/** The buttons on a reminder. */
class ReminderActions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.app
        val pending = goAsync()
        app.scope.launch {
            try {
                val dao = app.repository.dao
                val p = dao.person(intent.getLongExtra(EXTRA_PERSON, 0)) ?: return@launch
                val today = app.repository.today()
                if (intent.action == SNOOZE) dao.setSnooze(p.id, today.toEpochDay() + REPEAT_REMINDER_DAYS)
                else if (intent.action == RELAX) app.repository.relax(p.id)
                else {
                    val kind = if (p.everyday) Kind.MEET else when (p.counts) {
                        Counts.ANY -> Kind.TEXT; Counts.CALLS -> Kind.CALL; Counts.VISITS -> Kind.MEET
                    }
                    app.repository.log(p.id, kind, today, if (kind == Kind.MEET) Direction.UNKNOWN else Direction.OUT)
                }
                Reminders(app).cancel(p.id)
            } finally { pending.finish() }
        }
    }
}
