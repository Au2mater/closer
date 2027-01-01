package app.closer.data

import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.AggregationExceptions
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import android.util.Log
import app.closer.domain.ANNIVERSARY
import app.closer.domain.BIRTHDAY
import app.closer.domain.Identity
import app.closer.domain.IdentityKind
import app.closer.domain.Origin
import app.closer.domain.Person
import app.closer.domain.SPECIAL_DAY
import app.closer.domain.YearlyDate
import app.closer.domain.identity
import app.closer.domain.say
import app.closer.domain.yearlyDay
import java.time.MonthDay

data class ContactCard(val contactId: Long, val lookupKey: String, val name: String, val photoUri: String?, val identities: List<Identity>, val dates: List<YearlyDate> = emptyList())

/**
 * Reads one address book contact, or adds one. Reads it with everything linked into it: Android joins the entries
 * from Google, Samsung, WhatsApp and so on, and Samsung's "Link contacts" adds to that.
 */
class AddressBook(private val cr: ContentResolver) {
    // The full photo, since a face can be large. Without one, Android gives the thumbnail here.
    private val columns = arrayOf(Contacts._ID, Contacts.LOOKUP_KEY, Contacts.DISPLAY_NAME, Contacts.PHOTO_URI)
    private fun Cursor.head() =
        ContactCard(getLong(0), getString(1).orEmpty(), getString(2) ?: say("No name", "Uden navn"), getString(3), emptyList())

    fun read(picked: Uri): ContactCard? {
        val head = cr.query(picked, columns, null, null, null).map { head() }.firstOrNull() ?: return null
        return details(listOf(head)).single()
    }

    /** Only IDs whose lookup key still matches are safe to use directly. Resolve the rest with find. */
    internal fun current(people: List<Person>): Map<Long, ContactCard> {
        val keys = people.associate { it.contactId to it.lookupKey }
        val selection = "${Contacts._ID} IN (${keys.keys.joinToString { "?" }})"
        val heads = checkNotNull(cr.query(Contacts.CONTENT_URI, columns, selection, keys.keys.map { it.toString() }.toTypedArray(), null))
            .map { head() }.filter { keys[it.contactId] == it.lookupKey }
        return details(heads).associateBy { it.contactId }
    }

    private fun details(heads: List<ContactCard>): List<ContactCard> {
        if (heads.isEmpty()) return emptyList()
        val args = heads.map { it.contactId.toString() }.toTypedArray()
        val ids = if (args.size == 1) "${Data.CONTACT_ID} = ?" else "${Data.CONTACT_ID} IN (${args.joinToString { "?" }})"
        fun values(uri: Uri, column: String, extra: String = "") =
            checkNotNull(cr.query(uri, arrayOf(column, Data.CONTACT_ID), ids + extra, args, null))
                .map { getLong(1) to getString(0) }.groupBy({ it.first }, { it.second })
        val phones = values(Phone.CONTENT_URI, Phone.NUMBER)
        val emails = values(Email.CONTENT_URI, Email.ADDRESS)
        val names = values(RawContacts.CONTENT_URI, RawContacts.DISPLAY_NAME_PRIMARY, " AND ${RawContacts.DELETED} = 0")
        fun rows(kind: IdentityKind, values: List<String?>) = values.filterNot { it.isNullOrBlank() }.map { identity(0, kind, it!!, Origin.CONTACTS) }
        val dates = checkNotNull(cr.query(Data.CONTENT_URI, arrayOf(Event.START_DATE, Event.TYPE, Event.LABEL, Data.CONTACT_ID),
            "$ids AND ${Data.MIMETYPE} = ?", args + Event.CONTENT_ITEM_TYPE, null)).map {
            val birthday = isBirthday(getInt(1), getString(2))
            val label = if (birthday) BIRTHDAY else when (getInt(1)) {
                Event.TYPE_ANNIVERSARY -> ANNIVERSARY
                Event.TYPE_CUSTOM -> getString(2)?.trim()?.ifEmpty { null }
                else -> null
            }
            getLong(3) to getString(0)?.let(::yearlyDay)?.let { YearlyDate(label ?: SPECIAL_DAY, it, named = !birthday && getInt(1) == Event.TYPE_CUSTOM && label != null) }
        }.groupBy({ it.first }, { it.second })
        return heads.map { head ->
            val id = head.contactId
            val all = rows(IdentityKind.PHONE, phones[id].orEmpty()) + rows(IdentityKind.EMAIL, emails[id].orEmpty()) +
                rows(IdentityKind.NAME, names[id].orEmpty() + head.name)
            head.copy(identities = all.filter { it.normalized.isNotEmpty() }.distinctBy { it.kind to it.normalized },
                dates = dates[id].orEmpty().filterNotNull().distinctBy { it.label.lowercase() to it.day })
        }
    }

    /** New contacts with just these names, where the phone keeps new contacts, all or none. Null if that failed. */
    fun create(names: List<String>): List<ContactCard>? = attempt {
        val all = names.flatMapIndexed { i, name -> listOf(
            // Without an account, Android takes the one for new contacts.
            ContentProviderOperation.newInsert(RawContacts.CONTENT_URI).withValue(RawContacts.STARRED, 0).build(),
            ContentProviderOperation.newInsert(Data.CONTENT_URI).withValueBackReference(Data.RAW_CONTACT_ID, 2 * i)
                .withValue(Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE).withValue(StructuredName.DISPLAY_NAME, name).build()) }
        val made = cr.applyBatch(ContactsContract.AUTHORITY, ArrayList(all)).filterIndexed { i, _ -> i % 2 == 0 }.map { ContentUris.parseId(it.uri!!) }
        try {
            made.map { raw ->
                // Joined with a namesake is a pity, and can be undone in Contacts.
                attempt { keepApart(raw) }
                read(ContentUris.withAppendedId(Contacts.CONTENT_URI, contactOf(raw)))!!
            }
        } catch (e: Exception) {
            // Or trying again would add them twice.
            for (raw in made) cr.delete(ContentUris.withAppendedId(RawContacts.CONTENT_URI, raw), null, null)
            throw e
        }
    }

    private fun contactOf(raw: Long) = cr.query(ContentUris.withAppendedId(RawContacts.CONTENT_URI, raw), arrayOf(RawContacts.CONTACT_ID), null, null, null).map { getLong(0) }.single()
    /** The entries joined into a contact. First the one it has its name from, which is hardly that of a chat app. */
    private fun rawsOf(contact: Long): List<Long> {
        val main = cr.query(ContentUris.withAppendedId(Contacts.CONTENT_URI, contact), arrayOf(Contacts.NAME_RAW_CONTACT_ID), null, null, null).map { getLong(0) }.firstOrNull()
        return cr.query(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID), "${RawContacts.CONTACT_ID} = ? AND ${RawContacts.DELETED} = 0", arrayOf("$contact"), null)
            .map { getLong(0) }.sortedBy { it != main }
    }

    /** Android joins namesakes, and would take this Emil for another one. */
    private fun keepApart(raw: Long) {
        val others = rawsOf(contactOf(raw)) - raw
        if (others.isNotEmpty()) cr.applyBatch(ContactsContract.AUTHORITY, ArrayList(others.map {
            ContentProviderOperation.newUpdate(AggregationExceptions.CONTENT_URI).withValue(AggregationExceptions.TYPE, AggregationExceptions.TYPE_KEEP_SEPARATE)
                .withValue(AggregationExceptions.RAW_CONTACT_ID1, raw).withValue(AggregationExceptions.RAW_CONTACT_ID2, it).build()
        }))
    }

    /** Also one typed as a label of its own, or there would be two. */
    private fun isBirthday(type: Int, label: String?) = type == Event.TYPE_BIRTHDAY || type == Event.TYPE_CUSTOM && label?.trim()?.lowercase() in setOf("birthday", "fødselsdag")

    /** The year of a birthday as written on a card. One we cannot read the day of, such as 14.03.1980, can still have one. */
    private fun yearOf(written: String) = (if (yearlyDay(written) != null) Regex("^\\d{4}(?=-?\\d\\d)") else Regex("(?<!\\d)\\d{4}(?!\\d)")).find(written.trim())?.value?.toInt()

    /** Puts a birthday, a day and a month, on this contact. A year that is there already stays. Returns whether it worked. */
    fun setBirthday(contact: Long, day: MonthDay): Boolean = attempt {
        val there = cr.query(Data.CONTENT_URI, arrayOf(Data._ID, Event.START_DATE, Event.TYPE, Event.LABEL), "${Data.CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?", arrayOf("$contact", Event.CONTENT_ITEM_TYPE), null)
            .map { Triple(getLong(0), getString(1).orEmpty(), isBirthday(getInt(2), getString(3))) }.filter { it.third }
        if (there.isEmpty()) cr.insert(Data.CONTENT_URI, ContentValues().apply {
            put(Data.RAW_CONTACT_ID, rawsOf(contact).first()); put(Data.MIMETYPE, Event.CONTENT_ITEM_TYPE); put(Event.TYPE, Event.TYPE_BIRTHDAY); put(Event.START_DATE, "$day")
        }) != null
        else there.map { (id, old, _) ->
            val year = yearOf(old)?.takeIf(day::isValidYear)
            cr.update(ContentUris.withAppendedId(Data.CONTENT_URI, id), ContentValues().apply { put(Event.START_DATE, year?.let { "${day.atYear(it)}" } ?: "$day") }, null, null) > 0
        }.any { it }
    } ?: false

    private fun <T> attempt(block: () -> T): T? = try { block() } catch (e: Exception) { Log.w("Closer", "Could not save to the contacts", e); null }

    /** Follows a contact through renames and merges. Null if it is gone from the address book. */
    fun find(p: Person): ContactCard? {
        if (p.lookupKey.isEmpty()) return null
        return Contacts.lookupContact(cr, Contacts.getLookupUri(p.contactId, p.lookupKey))?.let(::read)
    }
}
