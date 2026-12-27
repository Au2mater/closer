package app.relate.data

import android.content.ContentResolver
import android.content.ContentUris
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import app.relate.domain.CalendarChoice
import app.relate.domain.Entry
import app.relate.domain.cleanName

/** The calendar store every calendar app on the phone shares, Samsung's and Google's included. */
class PhoneCalendar(private val cr: ContentResolver) {
    /** Every calendar on the phone, your own first. [chosen] holds what the user said about some of them. */
    fun calendars(chosen: Map<Long, Boolean>): List<CalendarChoice> =
        cr.query(Calendars.CONTENT_URI, arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.CALENDAR_ACCESS_LEVEL,
            Calendars.VISIBLE, Calendars.SYNC_EVENTS), null, null, null).map {
            // Holidays, birthdays and what others share can often only be read. Those wait until the user asks for them.
            val own = getInt(3) >= Calendars.CAL_ACCESS_CONTRIBUTOR
            val account = getString(2).orEmpty()
            CalendarChoice(getLong(0), getString(1).orEmpty().ifBlank { account }, account, own, chosen[getLong(0)] ?: (own && getInt(4) == 1), getInt(5) == 1)
        }.sortedWith(compareBy({ !it.own }, { it.name.lowercase() }))

    /** Entries that could be time with someone: on the calendars in use and not called off. */
    fun read(from: Long, to: Long, calendars: List<CalendarChoice>): List<Entry> {
        val used = calendars.filter { it.on }.associateBy { it.id }
        val uri = Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, from); ContentUris.appendId(it, to) }.build()
        val all = cr.query(uri, arrayOf(Instances.EVENT_ID, Instances.BEGIN, Instances.END, Events.TITLE, Events.ALL_DAY, Events.STATUS,
            Events.SELF_ATTENDEE_STATUS, Events.CALENDAR_ID, Events.ORIGINAL_ID), null, null, null).map {
            val open = (isNull(5) || getInt(5) != Events.STATUS_CANCELED) && getInt(6) != Attendees.ATTENDEE_STATUS_DECLINED
            val calendar = used[getLong(7)]
            if (open && calendar != null) Entry(getLong(0), getLong(1), getLong(2), getString(3).orEmpty(), allDay = getInt(4) == 1,
                series = if (isNull(8)) getLong(0) else getLong(8), own = calendar.own) to calendar.id else null
        }.filterNotNull()
        // Someone who shares a calendar and also invites you has the same entry on both. Yours is kept.
        fun Entry.what() = listOf(title, begin, end)
        val (own, shared) = all.partition { it.first.own }
        val seen = own.mapTo(mutableSetOf()) { it.first.what() }
        val calendarOf = (own + shared.filter { (e, _) -> e.title.isBlank() || seen.add(e.what()) }).toMap()
        val found = calendarOf.keys.toList()
        val owners = cr.query(Calendars.CONTENT_URI, arrayOf(Calendars._ID, Calendars.OWNER_ACCOUNT), null, null, null)
            .map { getLong(0) to getString(1)?.let(::cleanName) }.toMap()
        val guests = found.map { it.id }.distinct().chunked(500).flatMap { ids ->
            cr.query(Attendees.CONTENT_URI, arrayOf(Attendees.EVENT_ID, Attendees.ATTENDEE_EMAIL, Attendees.ATTENDEE_STATUS),
                "${Attendees.EVENT_ID} IN (${ids.joinToString()})", null, null).map { Triple(getLong(0), getString(1), getInt(2)) }
        }.groupBy { it.first }.filterValues { it.size <= MANY }
        return found.map { e -> e.copy(emails = guests[e.id].orEmpty().filter { it.third != Attendees.ATTENDEE_STATUS_DECLINED }
            .mapNotNull { it.second?.let(::cleanName) }.toSet().let { who ->
                // Whoever shares the calendar is part of everything on it, with or without you.
                if (e.own) who else who - setOfNotNull(owners[calendarOf[e]])
            }) }
    }

    /** Every entry made from now on gets a higher id. */
    fun lastId(): Long = cr.query(Events.CONTENT_URI, arrayOf(Events._ID), null, null, "${Events._ID} DESC")?.use { if (it.moveToFirst()) it.getLong(0) else null } ?: 0

    private companion object {
        /** Being invited along with more people than this says little about seeing any one of them. */
        const val MANY = 10
    }
}
