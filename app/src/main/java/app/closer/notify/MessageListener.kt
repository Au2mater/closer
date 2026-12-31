package app.closer.notify

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat.MessagingStyle
import app.closer.app
import app.closer.data.ATTEMPT_SECONDS
import app.closer.domain.Channel
import app.closer.domain.Direction
import app.closer.domain.Kind
import app.closer.domain.Seen
import app.closer.domain.cleanName
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

/**
 * Chat apps keep their messages private, but their notifications say who wrote and when.
 * Only the apps listed in Channel are looked at, and the message text is never kept.
 */
class MessageListener : NotificationListenerService() {
    override fun onListenerConnected() {
        try { activeNotifications?.forEach(::handle) } catch (e: RuntimeException) { Log.w("Closer", "Backlog", e) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    private fun handle(sbn: StatusBarNotification) {
        val channel = Channel.ofPackage(sbn.packageName) ?: return
        app.scope.launch {
            try {
                val seen = parseNotification(channel, sbn.notification, sbn.postTime)
                val counts = lasted(seen) { getActiveNotifications(arrayOf(sbn.key))?.firstOrNull()?.let { parseNotification(channel, it.notification, it.postTime) }.orEmpty() }
                if (!counts) return@launch
                app.repository.record(seen)
                Reminders(app).clearAnswered(app.repository, app.clock.zone)
            }
            catch (e: RuntimeException) { Log.w("Closer", "Skipped a notification", e) }
        }
    }

    companion object {
        /** Asks for this very class: access given to an earlier one, from before version 0.23, no longer works. */
        fun enabled(context: Context) = context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(component(context))
        fun component(context: Context) = ComponentName(context, MessageListener::class.java)
    }
}

private const val CALL_TYPE_ONGOING = 2

/** A chat app does not say how long a call was, so a call counts if it is still going on after a while. [now] is what the notification says by then. */
internal suspend fun lasted(seen: List<Seen>, now: () -> List<Seen>): Boolean {
    val call = seen.singleOrNull { it.kind == Kind.CALL } ?: return true
    delay(ATTEMPT_SECONDS.seconds)
    return now().any { it.kind == Kind.CALL && it.name == call.name }
}

fun parseNotification(channel: Channel, n: Notification, postTime: Long): List<Seen> {
    if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return emptyList()
    val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.takeIf { it.isNotBlank() }

    if (n.category == Notification.CATEGORY_CALL) {
        // A running timer means someone picked up; ringing does not count.
        val connected = n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) ||
            n.extras.getInt("android.callType") == CALL_TYPE_ONGOING
        return if (!connected || title == null) emptyList()
            else listOf(Seen(channel, title, null, Kind.CALL, Direction.UNKNOWN, postTime))
    }

    val style = MessagingStyle.extractMessagingStyleFromNotification(n)
    if (style != null) {
        if (style.isGroupConversation) return emptyList()
        val self = style.user.name?.toString()
        // Android marks the phone owner's own messages by leaving the sender out.
        fun mine(m: MessagingStyle.Message) = m.person == null || self != null && m.person?.name?.toString() == self
        val others = style.messages.filterNot(::mine).mapNotNull { it.person }
        val names = others.mapNotNull { it.name?.toString() }.distinct()
        if (names.size > 1) return emptyList()
        val name = names.firstOrNull() ?: title ?: return emptyList()
        // Beeper gathers many networks, so a group may not be marked. A title other than the sender's name gives it away.
        val conversation = style.conversationTitle?.toString().orEmpty()
        if (channel == Channel.BEEPER && names.isNotEmpty() && conversation.isNotBlank() && cleanName(conversation) != cleanName(name)) return emptyList()
        val uri = others.firstNotNullOfOrNull { it.uri }
        return style.messages.map {
            Seen(channel, name, uri, Kind.TEXT, if (mine(it)) Direction.OUT else Direction.IN, it.timestamp.takeIf { t -> t > 0 } ?: postTime)
        }
    }
    if (n.category == Notification.CATEGORY_MESSAGE && title != null)
        return listOf(Seen(channel, title, null, Kind.TEXT, Direction.IN, n.`when`.takeIf { it > 0 } ?: postTime))
    return emptyList()
}
