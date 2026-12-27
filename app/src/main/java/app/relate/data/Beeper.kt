package app.relate.data

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import app.relate.domain.Channel
import app.relate.domain.Direction
import app.relate.domain.Event
import app.relate.domain.Kind
import app.relate.domain.Origin
import app.relate.domain.Seen
import app.relate.domain.Watched
import app.relate.domain.match

const val READ_BEEPER = "com.beeper.android.permission.READ_PERMISSION"
private const val BEEPER = "com.beeper.api"

fun Context.hasBeeper() = packageManager.resolveContentProvider(BEEPER, 0) != null

/**
 * Messages the user sent through Beeper, to one person or a small group. What others send comes in as notifications, and reading
 * it here as well would mostly add noise. Beeper calls this interface experimental: anything unexpected
 * throws, and is tried again on the next sync. The text of a message is never looked at.
 */
class BeeperSource(private val cr: ContentResolver) : ContactSource {
    override val id = Event.BEEPER
    override val permission = READ_BEEPER

    private class Chat(val room: String, val title: String, val channel: Channel, val oneToOne: Boolean)
    private class Message(val time: Long, val mine: Boolean)

    override fun read(people: List<Watched>, since: Long): List<Event> = chats(since).flatMap { chat ->
        fun find(name: String) = listOf(Channel.BEEPER, chat.channel).firstNotNullOfOrNull {
            // A name is linked to the app it was seen in, which can be Beeper or the network's own.
            match(people, Seen(it, name, null, Kind.TEXT, Direction.OUT, 0))
        }
        val with = (if (chat.oneToOne) listOf(chat.title) else members(chat.room)).mapNotNull(::find).distinctBy { it.person.id }
        if (with.isEmpty()) return@flatMap emptyList()
        // One an hour says as much as fifty. In a group, all share the same moment.
        sent(chat.room, since).groupBy { it / HOUR }.values.map { it.max() }.flatMap { time ->
            with.map { m -> Event(personId = m.person.id, kind = Kind.TEXT, channel = chat.channel, direction = Direction.OUT, time = time,
                source = id, sourceKey = "${chat.channel}-$time", identityId = m.identity?.takeIf { it.origin == Origin.USER }?.id) }
        }
    }

    private fun chats(since: Long): List<Chat> {
        val all = mutableListOf<Chat?>()
        while (true) {
            val page = query("chats", null, all.size) {
                if (time() < since) null
                else Chat(getString(column("roomId")), getString(column("title")).orEmpty(), channelOf(getString(column("protocol")).orEmpty()), getInt(column("oneToOne")) == 1)
            }
            if (page.isEmpty()) break
            all += page
        }
        // Beeper gives nothing while signed out. Not an answer, or what was missed would be skipped later.
        check(all.isNotEmpty()) { "No chats" }
        return all.filterNotNull().distinctBy { it.room }
    }

    /** The others in a group, or nobody if it is too large for a message to mean much to each. */
    private fun members(room: String): List<String> {
        val others = query("contacts", room, 0) { if (getInt(column("itsMe")) == 1) null else getString(column("displayName")).orEmpty() }.filterNotNull()
        return if (others.size > MAX_OTHERS) emptyList() else others.filter { it.isNotBlank() }
    }

    /** Beeper does not promise an order, so look which end is the newest and read from there until it gets too old. */
    private fun sent(room: String, since: Long): List<Long> {
        val times = mutableListOf<Long>()
        /** Whether there may be more beyond this page. */
        fun take(page: List<Message>): Boolean {
            times += page.filter { it.mine && it.time >= since }.map { it.time }
            return page.isNotEmpty() && page.minOf { it.time } >= since
        }
        fun page(offset: Int, limit: Int = PAGE) = query("messages", room, offset, limit) { Message(time(), getInt(column("isSentByMe")) == 1) }

        val first = page(0)
        if (first.isEmpty()) return times
        if (first.first().time >= first.last().time) {
            var at = 0
            var next = first
            while (take(next)) { at += next.size; next = page(at) }
        } else {
            var end = query("messages/count", room, 0) { getInt(column("count")) }.first()
            while (end > 0) {
                val start = (end - PAGE).coerceAtLeast(0)
                if (!take(page(start, end - start))) break
                end = start
            }
        }
        return times
    }

    private fun <T> query(path: String, room: String?, offset: Int, limit: Int = PAGE, row: Cursor.() -> T): List<T> {
        val uri = Uri.parse("content://$BEEPER/$path").buildUpon()
            .appendQueryParameter("limit", "$limit").appendQueryParameter("offset", "$offset")
        if (room != null) uri.appendQueryParameter("roomIds", room)
        return checkNotNull(cr.query(uri.build(), null, null, null, null)) { "No answer" }.map(row)
    }

    private fun Cursor.column(name: String) = getColumnIndexOrThrow(name)
    private fun Cursor.time() = getLong(column("timestamp")).let { if (it < SECONDS_UNTIL) it * 1000 else it }

    private fun channelOf(protocol: String) = protocol.lowercase().let { p ->
        when {
            "whatsapp" in p -> Channel.WHATSAPP
            "signal" in p -> Channel.SIGNAL
            "telegram" in p -> Channel.TELEGRAM
            "facebook" in p || "messenger" in p -> Channel.MESSENGER
            "instagram" in p -> Channel.INSTAGRAM
            "discord" in p -> Channel.DISCORD
            "gmessages" in p -> Channel.SMS
            else -> Channel.BEEPER
        }
    }

    private companion object {
        const val PAGE = 200
        const val HOUR = 3_600_000L
        /** A smaller number is in seconds; which of the two it is, is not documented. */
        const val SECONDS_UNTIL = 10_000_000_000L
    }
}
