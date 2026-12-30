package app.closer.data

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import app.closer.domain.Channel
import app.closer.domain.Direction
import app.closer.domain.Event
import app.closer.domain.Kind
import app.closer.domain.Origin
import app.closer.domain.Seen
import app.closer.domain.Watched
import app.closer.domain.Match
import app.closer.domain.cleanName
import app.closer.domain.match
import java.time.Instant
import java.time.ZoneId

const val READ_BEEPER = "com.beeper.android.permission.READ_PERMISSION"
private const val BEEPER = "com.beeper.api"
internal const val BEEPER_LOOK_BACK = 30 * 24 * 3_600_000L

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

    override fun read(people: List<Watched>, since: Long): List<Event> = maxOf(since, System.currentTimeMillis() - BEEPER_LOOK_BACK).let { recent -> chats(recent).flatMap { chat -> read(chat, people, recent) } }

    private fun read(chat: Chat, people: List<Watched>, since: Long): List<Event> {
        // A name is linked to the app it was seen in, which can be Beeper or the network's own. That comes before a contact who happens to be called the same.
        fun linked(name: String) = people.firstNotNullOfOrNull { w ->
            w.identities.firstOrNull { it.origin == Origin.USER && it.channel in setOf(Channel.BEEPER, chat.channel) && it.normalized == cleanName(name) }?.let { Match(w.person, it) }
        }
        fun find(name: String) = linked(name) ?: match(people, Seen(chat.channel, name, null, Kind.TEXT, Direction.OUT, 0))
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
        val seenPages = mutableSetOf<Set<String>>()
        while (true) {
            val page = query("chats", null, all.size) {
                if (time() < since) null
                else Chat(getString(column("roomId")), getString(column("title")).orEmpty(), channelOf(getString(column("protocol")).orEmpty()), getInt(column("oneToOne")) == 1)
            }
            all += page
            // Some providers ignore offsets or cycle between pages. Titles and order can change.
            val rooms = page.mapNotNull { it?.room }.toSet()
            if (rooms.isEmpty() || !seenPages.add(rooms)) break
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

    /** Only the newest messages. Beeper does not promise an order, so if they may be at the other end, look there too. */
    private fun sent(room: String, since: Long): List<Long> {
        fun page(offset: Int) = query("messages", room, offset, NEWEST) { time() to (getInt(column("isSentByMe")) == 1) }
        var page = page(0) // Kept either way: it may be the newest ones, oldest first.
        if (page.size == NEWEST && page.first().first < page.last().first)
            page = page + page(query("messages/count", room, 0) { getInt(column("count")) }.first() - NEWEST)
        return page.distinct().sortedByDescending { it.first }.take(NEWEST).filter { (time, mine) -> mine && time >= since }.map { it.first }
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
        /** A smaller number is in seconds; which of the two it is, is not documented. */
        const val SECONDS_UNTIL = 10_000_000_000L
    }
}
