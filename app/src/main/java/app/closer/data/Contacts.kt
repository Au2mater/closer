package app.closer.data

import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.RawContacts
import android.util.Log
import app.closer.domain.Identity
import app.closer.domain.IdentityKind
import app.closer.domain.Origin
import app.closer.domain.Person
import app.closer.domain.YearlyDate
import app.closer.domain.identity
import app.closer.domain.yearlyDay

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
        val dates = cr.query(ContactsContract.Data.CONTENT_URI, arrayOf(Event.START_DATE, Event.TYPE, Event.LABEL),
            "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?", args + Event.CONTENT_ITEM_TYPE, null).map {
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

    /**
     * New contacts with just these names, where the phone keeps new contacts, all or none. Null if that failed.
     * Not joined with a namesake: Android would otherwise take this Emil for another one.
     */
    fun create(names: List<String>): List<ContactCard>? = try {
        val each = names.map { name -> listOf(
            ContentProviderOperation.newInsert(RawContacts.CONTENT_URI).withValue(RawContacts.AGGREGATION_MODE, RawContacts.AGGREGATION_MODE_DISABLED),
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI).withValue(ContactsContract.Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE).withValue(StructuredName.DISPLAY_NAME, name)) }
        val all = each.flatMapIndexed { i, (raw, data) -> listOf(raw.build(), data.withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 2 * i).build()) }
        cr.applyBatch(ContactsContract.AUTHORITY, ArrayList(all)).filterIndexed { i, _ -> i % 2 == 0 }.map { made ->
            val id = cr.query(made.uri!!, arrayOf(RawContacts.CONTACT_ID), null, null, null).map { getLong(0) }.single()
            read(ContentUris.withAppendedId(Contacts.CONTENT_URI, id))!!
        }
    } catch (e: Exception) { Log.w("Closer", "Could not add a contact", e); null }

    /** Follows a contact through renames and merges. Null if it is gone from the address book. */
    fun find(p: Person): ContactCard? {
        if (p.lookupKey.isEmpty()) return null
        return Contacts.lookupContact(cr, Contacts.getLookupUri(p.contactId, p.lookupKey))?.let(::read)
    }
}
