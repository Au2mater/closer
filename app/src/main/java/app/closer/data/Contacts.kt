package app.closer.data

import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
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
import app.closer.domain.Identity
import app.closer.domain.IdentityKind
import app.closer.domain.Origin
import app.closer.domain.Person
import app.closer.domain.YearlyDate
import app.closer.domain.identity
import app.closer.domain.yearlyDay
import java.time.MonthDay

data class ContactCard(val contactId: Long, val lookupKey: String, val name: String, val photoUri: String?, val identities: List<Identity>, val dates: List<YearlyDate> = emptyList())

/**
 * Reads one address book contact, or adds one. Reads it with everything linked into it: Android joins the entries
 * from Google, Samsung, WhatsApp and so on, and Samsung's "Link contacts" adds to that.
 */
class AddressBook(private val cr: ContentResolver) {
    fun read(picked: Uri): ContactCard? {
        val head = cr.query(picked, arrayOf(Contacts._ID, Contacts.LOOKUP_KEY, Contacts.DISPLAY_NAME, Contacts.PHOTO_THUMBNAIL_URI), null, null, null)
            .map { ContactCard(getLong(0), getString(1).orEmpty(), getString(2) ?: "No name", getString(3), emptyList()) }
            .firstOrNull() ?: return null
        val args = arrayOf("${head.contactId}")
        val phones = cr.query(Phone.CONTENT_URI, arrayOf(Phone.NUMBER), "${Phone.CONTACT_ID} = ?", args, null).map { getString(0) }
        val emails = cr.query(Email.CONTENT_URI, arrayOf(Email.ADDRESS), "${Email.CONTACT_ID} = ?", args, null).map { getString(0) }
        val names = cr.query(ContactsContract.RawContacts.CONTENT_URI, arrayOf(ContactsContract.RawContacts.DISPLAY_NAME_PRIMARY),
            "${ContactsContract.RawContacts.CONTACT_ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0", args, null).map { getString(0) }
        fun rows(kind: IdentityKind, values: List<String?>) = values.filterNot { it.isNullOrBlank() }.map { identity(0, kind, it!!, Origin.CONTACTS) }
        val all = rows(IdentityKind.PHONE, phones) + rows(IdentityKind.EMAIL, emails) + rows(IdentityKind.NAME, names + head.name)
        // Linked accounts often repeat the same date.
        val dates = cr.query(Data.CONTENT_URI, arrayOf(Event.START_DATE, Event.TYPE, Event.LABEL),
            "${Data.CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?", args + Event.CONTENT_ITEM_TYPE, null).map {
            val label = when (getInt(1)) {
                Event.TYPE_BIRTHDAY -> "Birthday"
                Event.TYPE_ANNIVERSARY -> "Anniversary"
                Event.TYPE_CUSTOM -> getString(2)?.trim()?.ifEmpty { null }
                else -> null
            }
            getString(0)?.let(::yearlyDay)?.let { YearlyDate(label ?: "Special day", it, named = getInt(1) == Event.TYPE_CUSTOM && label != null) }
        }.filterNotNull().distinctBy { it.label.lowercase() to it.day }
        return head.copy(identities = all.filter { it.normalized.isNotEmpty() }.distinctBy { it.kind to it.normalized }, dates = dates)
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

    /** Puts a birthday, a day and a month, on this contact. A year that is there already stays. Returns whether it worked. */
    fun setBirthday(contact: Long, day: MonthDay): Boolean = attempt {
        val there = cr.query(Data.CONTENT_URI, arrayOf(Data._ID, Event.START_DATE, Event.TYPE), "${Data.CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?", arrayOf("$contact", Event.CONTENT_ITEM_TYPE), null)
            .map { Triple(getLong(0), getString(1).orEmpty(), getInt(2)) }.filter { it.third == Event.TYPE_BIRTHDAY }
        if (there.isEmpty()) cr.insert(Data.CONTENT_URI, ContentValues().apply {
            put(Data.RAW_CONTACT_ID, rawsOf(contact).first()); put(Data.MIMETYPE, Event.CONTENT_ITEM_TYPE); put(Event.TYPE, Event.TYPE_BIRTHDAY); put(Event.START_DATE, "$day")
        }) != null
        else there.map { (id, old, _) ->
            val year = Regex("^\\d{4}(?=-?\\d\\d)").find(old)?.value?.toInt()?.takeIf(day::isValidYear)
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
