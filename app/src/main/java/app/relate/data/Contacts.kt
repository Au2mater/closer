package app.relate.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.Contacts
import app.relate.domain.Identity
import app.relate.domain.IdentityKind
import app.relate.domain.Origin
import app.relate.domain.Person
import app.relate.domain.identity

data class ContactCard(val contactId: Long, val lookupKey: String, val name: String, val photoUri: String?, val identities: List<Identity>)

/**
 * Reads one address book contact with everything linked into it: Android joins the entries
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
        return head.copy(identities = all.filter { it.normalized.isNotEmpty() }.distinctBy { it.kind to it.normalized })
    }

    /** Follows a contact through renames and merges. Null if it is gone from the address book. */
    fun find(p: Person): ContactCard? {
        if (p.lookupKey.isEmpty()) return null
        return Contacts.lookupContact(cr, Contacts.getLookupUri(p.contactId, p.lookupKey))?.let(::read)
    }
}
