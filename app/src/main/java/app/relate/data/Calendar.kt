package app.relate.data

import android.content.ContentResolver
import android.content.ContentUris
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import app.relate.domain.Entry
import app.relate.domain.cleanName

/** The calendar store every calendar app on the phone shares, Samsung's and Google's included. */
class PhoneCalendar(private val cr: ContentResolver) {
    /** Entries that could be time with someone: on your own calendars and not called off. */
    fun read(from: Long, to: Long): List<Entry> {
        val uri = Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, from); ContentUris.appendId(it, to) }.build()
        val found = cr.query(uri, arrayOf(Instances.EVENT_ID, Instances.BEGIN, Instances.END, Events.TITLE, Events.ALL_DAY, Events.STATUS,
            Events.SELF_ATTENDEE_STATUS, Calendars.VISIBLE, Calendars.CALENDAR_ACCESS_LEVEL, Events.ORIGINAL_ID), null, null, null).map {
            val open = (isNull(5) || getInt(5) != Events.STATUS_CANCELED) && getInt(6) != Attendees.ATTENDEE_STATUS_DECLINED
            // Holidays, birthdays and other people's calendars can only be read.
            val own = getInt(7) == 1 && getInt(8) >= Calendars.CAL_ACCESS_CONTRIBUTOR
            if (open && own) Entry(getLong(0), getLong(1), getLong(2), getString(3).orEmpty(), allDay = getInt(4) == 1,
                series = if (isNull(9)) getLong(0) else getLong(9)) else null
        }.filterNotNull()
        val guests = found.map { it.id }.distinct().chunked(500).flatMap { ids ->
            cr.query(Attendees.CONTENT_URI, arrayOf(Attendees.EVENT_ID, Attendees.ATTENDEE_EMAIL, Attendees.ATTENDEE_STATUS),
                "${Attendees.EVENT_ID} IN (${ids.joinToString()})", null, null).map { Triple(getLong(0), getString(1), getInt(2)) }
        }.groupBy { it.first }.filterValues { it.size <= MANY }
        return found.map { e -> e.copy(emails = guests[e.id].orEmpty().filter { it.third != Attendees.ATTENDEE_STATUS_DECLINED }
            .mapNotNull { it.second?.let(::cleanName) }.toSet()) }
    }

    /** Every entry made from now on gets a higher id. */
    fun lastId(): Long = cr.query(Events.CONTENT_URI, arrayOf(Events._ID), null, null, "${Events._ID} DESC")?.use { if (it.moveToFirst()) it.getLong(0) else null } ?: 0

    private companion object {
        /** Being invited along with more people than this says little about seeing any one of them. */
        const val MANY = 10
    }
}
