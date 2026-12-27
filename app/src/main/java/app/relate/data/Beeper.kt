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
import java.time.Instant
import java.time.ZoneId

const val READ_BEEPER = "com.beeper.android.permission.READ_PERMISSION"
private const val BEEPER = "com.beeper.api"

fun Context.hasBeeper() = packageManager.resolveContentProvider(BEEPER, 0) != null

/**
 * Messages the user sent through Beeper, to one person or a small group. What others send comes in as notifications, and reading
 * it here as well would mostly add noise. Beeper calls this interface experimental: anything unexpected
 * throws, and is tried again on the next sync. It reads little: the newest messages in chats that were active lately. The text of a message is never looked at.
 */
class BeeperSource(private val cr: ContentResolver) : ContactSource {
    override val id = Event.BEEPER
    override val permission = READ_BEEPER

    private data class Chat(val room: String, val title: String, val channel: Channel, val oneToOne: Boolean)

    override fun read(people: List<Watched>, since: Long): List<Event> = maxOf(since, System.currentTimeMillis() - LOOK_BACK).let { recent -> chats(recent).flatMap { chat -> read(chat, people, recent) } }

    private fun read(chat: Chat, people: List<Watched>, since: Long): List<Event> {
        fun find(name: String) = listOf(Channel.BEEPER, chat.channel).firstNotNullOfOrNull {
            // A name is linked to the app it was seen in, which can be Beeper or the network's own.
            match(people, Seen(it, name, null, Kind.TEXT, Direction.OUT, 0))
        }
        val with = (if (chat.oneToOne) listOf(chat.title) else members(chat.room)).mapNotNull(::find).distinctBy { it.person.id }
        if (with.isEmpty()) return emptyList()
        // Kept is only that the user wrote, once a day for each chat. In a group, all share the same moment.
        return sent(chat.room, since).groupBy { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay() }.flatMap { (day, times) ->
            with.map { m -> Event(personId = m.person.id, kind = Kind.TEXT, channel = chat.channel, direction = Direction.OUT, time = times.max(),
                source = id, sourceKey = "$day-${chat.room.hashCode()}", identityId = m.identity?.takeIf { it.origin == Origin.USER }?.id) }
        }
    }

    private fun chats(since: Long): List<Chat> {
        val all = mutableListOf<Chat?>()
        var before: List<Chat?>? = null
        while (true) {
            val page = query("chats", null, all.size) {
                if (time() < since) null
                else Chat(getString(column("roomId")), getString(column("title")).orEmpty(), channelOf(getString(column("protocol")).orEmpty()), getInt(column("oneToOne")) == 1)
            }
            all += page
            // Nothing recent on this page, or the same one again: enough.
            if (page.all { it == null } || page == before) break
            before = page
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

    /** Only the newest messages. Beeper does not promise an order, so look which end that is. */
    private fun sent(room: String, since: Long): List<Long> {
        fun page(offset: Int) = query("messages", room, offset, NEWEST) { time() to (getInt(column("isSentByMe")) == 1) }
        var page = page(0)
        if (page.size == NEWEST && page.first().first < page.last().first)
            page = page(query("messages/count", room, 0) { getInt(column("count")) }.first() - NEWEST)
        return page.filter { (time, mine) -> mine && time >= since }.map { it.first }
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
        const val PAGE = 100
        const val NEWEST = 50
        const val LOOK_BACK = 30 * 24 * 3_600_000L
        /** A smaller number is in seconds; which of the two it is, is not documented. */
        const val SECONDS_UNTIL = 10_000_000_000L
    }
}
