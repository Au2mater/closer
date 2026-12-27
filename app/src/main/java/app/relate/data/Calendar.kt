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
            Calendars.VISIBLE, Calendars.SYNC_EVENTS, Calendars.OWNER_ACCOUNT), null, null, null).map {
            // Holidays, birthdays and what others share can often only be read. Those wait until the user asks for them.
            val own = getInt(3) >= Calendars.CAL_ACCESS_CONTRIBUTOR
            val account = getString(2).orEmpty()
            CalendarChoice(getLong(0), getString(1).orEmpty().ifBlank { account }, account, own, chosen[getLong(0)] ?: (own && getInt(4) == 1), getInt(5) == 1,
                getString(6)?.ifBlank { null })
        }.sortedWith(compareBy({ !it.own }, { it.name.lowercase() }))

    /** Entries that could be time with someone: on the calendars in use and not called off. */
    fun read(from: Long, to: Long, calendars: List<CalendarChoice>): List<Entry> {
        val used = calendars.filter { it.on }.associateBy { it.id }
        val uri = Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, from); ContentUris.appendId(it, to) }.build()
        class Row(val entry: Entry, val calendar: CalendarChoice, val declined: Boolean)
        val rows = cr.query(uri, arrayOf(Instances.EVENT_ID, Instances.BEGIN, Instances.END, Events.TITLE, Events.ALL_DAY, Events.STATUS,
            Events.SELF_ATTENDEE_STATUS, Events.CALENDAR_ID, Events.ORIGINAL_ID), null, null, null).map {
            val calendar = used[getLong(7)]
            if (calendar == null || !isNull(5) && getInt(5) == Events.STATUS_CANCELED) null
            else Row(Entry(getLong(0), getLong(1), getLong(2), getString(3).orEmpty(), allDay = getInt(4) == 1,
                series = if (isNull(8)) getLong(0) else getLong(8), own = calendar.own), calendar, getInt(6) == Attendees.ATTENDEE_STATUS_DECLINED)
        }.filterNotNull()
        // Someone who shares a calendar and also invites you has the same entry on both. Yours is kept, and so is your no.
        val seen = mutableSetOf<Any>()
        val calendarOf = rows.sortedBy { if (it.calendar.mine) 0 else if (it.calendar.own) 1 else 2 }
            .filter { r -> (r.entry.title.isBlank() || seen.add(Triple(r.entry.title, r.entry.begin, r.entry.end))) && !r.declined }.associate { it.entry to it.calendar }
        val found = calendarOf.keys.toList()
        val guests = found.map { it.id }.distinct().chunked(500).flatMap { ids ->
            cr.query(Attendees.CONTENT_URI, arrayOf(Attendees.EVENT_ID, Attendees.ATTENDEE_EMAIL, Attendees.ATTENDEE_STATUS),
                "${Attendees.EVENT_ID} IN (${ids.joinToString()})", null, null).map { Triple(getLong(0), getString(1), getInt(2)) }
        }.groupBy { it.first }.filterValues { it.size <= MANY }
        return found.map { e -> e.copy(emails = guests[e.id].orEmpty().filter { it.third != Attendees.ATTENDEE_STATUS_DECLINED }
            .mapNotNull { it.second?.let(::cleanName) }.toSet()
            // Whoever shares the calendar is part of everything on it, with or without you.
            .minus(setOfNotNull(calendarOf.getValue(e).owner?.let(::cleanName)))) }
    }

    /** Every entry made from now on gets a higher id. */
    fun lastId(): Long = cr.query(Events.CONTENT_URI, arrayOf(Events._ID), null, null, "${Events._ID} DESC")?.use { if (it.moveToFirst()) it.getLong(0) else null } ?: 0

    private companion object {
        /** Being invited along with more people than this says little about seeing any one of them. */
        const val MANY = 10
    }
}
