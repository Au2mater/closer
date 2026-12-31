package app.closer.data

import android.Manifest.permission.READ_CALL_LOG
import android.Manifest.permission.READ_SMS
import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.provider.CallLog.Calls
import android.provider.Telephony
import app.closer.domain.Channel
import app.closer.domain.Direction
import app.closer.domain.Event
import app.closer.domain.Kind
import app.closer.domain.Watched
import app.closer.domain.phoneDigits
import app.closer.domain.samePhone

/** A call counts once it lasted longer than this: a conversation, not an attempt. */
internal const val ATTEMPT_SECONDS = 20

/** A message to a group counts for each of them, up to ten people including the user. */
internal const val MAX_OTHERS = 9

/**
 * Somewhere past contact can be read from. Reading must be repeatable: the same moment always gets
 * the same source key.
 */
interface ContactSource {
    val id: String
    val permission: String
    fun read(people: List<Watched>, since: Long): List<Event>
    /** Source keys of what an earlier version took for contact, and is none. */
    fun attempts(since: Long): List<String> = emptyList()
}

internal fun <T> Cursor?.map(f: Cursor.() -> T): List<T> =
    this?.use { c -> buildList { while (c.moveToNext()) add(c.f()) } }.orEmpty()

private class PhoneIndex(people: List<Watched>) {
    private val byTail = people.flatMap { w -> w.phones.map { w.person.id to it } }.groupBy { phoneDigits(it.second).takeLast(7) }
    fun find(number: String?): List<Long> =
        if (number.isNullOrBlank()) emptyList()
        else byTail[phoneDigits(number).takeLast(7)].orEmpty().filter { samePhone(it.second, number) }.map { it.first }.distinct()
}

class CallLogSource(private val cr: ContentResolver) : ContactSource {
    override val id = Event.CALLS
    override val permission = READ_CALL_LOG

    override fun read(people: List<Watched>, since: Long): List<Event> {
        val index = PhoneIndex(people)
        return cr.query(Calls.CONTENT_URI, arrayOf(Calls.NUMBER, Calls.DATE, Calls.DURATION, Calls.TYPE),
            "${Calls.DATE} >= ?", arrayOf("$since"), null).map {
            val direction = when (getInt(3)) {
                Calls.OUTGOING_TYPE -> Direction.OUT
                Calls.INCOMING_TYPE, Calls.ANSWERED_EXTERNALLY_TYPE -> Direction.IN
                else -> null
            }
            // Missed, rejected, unanswered and very short calls are attempts, not contact.
            if (direction == null || getLong(2) <= ATTEMPT_SECONDS) emptyList()
            else index.find(getString(0)).map { person ->
                Event(personId = person, kind = Kind.CALL, channel = Channel.PHONE, direction = direction,
                    time = getLong(1), source = id, sourceKey = "${getLong(1)}")
            }
        }.flatten()
    }

    /** Before version 0.47 every call that was answered counted. */
    override fun attempts(since: Long): List<String> =
        cr.query(Calls.CONTENT_URI, arrayOf(Calls.DATE, Calls.DURATION), "${Calls.DATE} >= ?", arrayOf("$since"), null)
            .map { getLong(0) to getLong(1) }.groupBy({ it.first }, { it.second }).filterValues { it.max() <= ATTEMPT_SECONDS }.keys.map { "$it" }
}

class SmsMmsSource(private val cr: ContentResolver) : ContactSource {
    override val id = Event.SMS
    override val permission = READ_SMS

    override fun read(people: List<Watched>, since: Long): List<Event> {
        val index = PhoneIndex(people)
        return sms(index, since) + mms(index, since)
    }

    private fun sms(index: PhoneIndex, since: Long) = cr.query(Telephony.Sms.CONTENT_URI,
        arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.DATE, Telephony.Sms.TYPE),
        "${Telephony.Sms.DATE} >= ? AND ${Telephony.Sms.TYPE} IN ($RECEIVED, $SENT)", arrayOf("$since"), null)
        .map { index.find(getString(0)).map { text(it, getLong(1), getInt(2)) } }.flatten()

    private fun mms(index: PhoneIndex, since: Long) = cr.query(Telephony.Mms.CONTENT_URI,
        arrayOf(Telephony.Mms._ID, Telephony.Mms.DATE, Telephony.Mms.MESSAGE_BOX),
        "${Telephony.Mms.DATE} >= ? AND ${Telephony.Mms.MESSAGE_BOX} IN ($RECEIVED, $SENT)", arrayOf("${since / 1000}"), null)
        .map { Triple(getLong(0), getLong(1) * 1000, getInt(2)) }
        .flatMap { (id, time, box) -> otherParties(id, box).flatMap(index::find).distinct().map { text(it, time, box) } }

    /** What someone else sends to a group is not contact with one person. */
    private fun otherParties(mms: Long, box: Int): List<String?> {
        val addresses = cr.query(Uri.parse("content://mms/$mms/addr"), arrayOf("address", "type"), null, null, null)
            .map { getString(0) to getInt(1) }
        val to = addresses.filter { it.second == PDU_TO || it.second == PDU_CC }
        return if (box == SENT) to.map { it.first }.takeIf { it.size <= MAX_OTHERS }.orEmpty()
            else if (to.size > 1) emptyList()
            else listOf(addresses.firstOrNull { it.second == PDU_FROM }?.first)
    }

    private fun text(person: Long, time: Long, box: Int): Event {
        val direction = if (box == SENT) Direction.OUT else Direction.IN
        return Event(personId = person, kind = Kind.TEXT, channel = Channel.SMS, direction = direction, time = time,
            source = id, sourceKey = "$time-$direction")
    }

    private companion object {
        const val RECEIVED = 1
        const val SENT = 2
        // Address roles from the MMS standard, as stored by Android.
        const val PDU_CC = 130
        const val PDU_FROM = 137
        const val PDU_TO = 151
    }
}
