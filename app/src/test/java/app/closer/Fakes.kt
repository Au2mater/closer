package app.closer

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import org.robolectric.Robolectric

/** Answers queries from rows given as maps, honouring the requested columns. */
class FakeProvider : ContentProvider() {
    var answer: (Uri, String?, Array<String>?) -> List<Map<String, Any?>> = { _, _, _ -> emptyList() }
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor {
        val rows = answer(uri, selection, args)
        // Like Beeper: without a choice, all columns.
        if (projection == null) return MatrixCursor(rows.firstOrNull().orEmpty().keys.toTypedArray()).apply { rows.forEach { addRow(it.values) } }
        return MatrixCursor(projection).apply { rows.forEach { r -> addRow(projection.map { require(it in r) { "No column $it for $uri" }; r[it] }) } }
    }
    override fun getType(uri: Uri): String? = null
    var onInsert: (Uri, ContentValues) -> Uri? = { _, _ -> null }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = onInsert(uri, values!!)
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

fun fake(authority: String, insert: (Uri, ContentValues) -> Uri? = { _, _ -> null }, answer: (Uri, String?, Array<String>?) -> List<Map<String, Any?>>) {
    Robolectric.buildContentProvider(FakeProvider::class.java).create(authority).get().let { it.onInsert = insert; it.answer = answer }
}

/** A row in the phone's list of calendars. */
fun fakeCalendar(id: Long = 1, name: String = "Mine", access: Int = 700, visible: Int = 1, owner: String = "me@example.com", synced: Int = 1) = mapOf("_id" to id,
    "calendar_displayName" to name, "account_name" to "me@example.com", "calendar_access_level" to access, "visible" to visible, "sync_events" to synced, "ownerAccount" to owner)

data class FakeContact(val id: Long, val name: String, val phones: List<String> = emptyList(), val rawNames: List<String> = listOf(name), val emails: List<String> = emptyList(),
    /** As written on the card, its type and label. */
    val dates: List<Triple<String?, Int, String?>> = emptyList(),
    /** Entries of chat apps, by type. */
    val chats: Map<String, Long> = emptyMap())

fun fakeContacts(/** Without it, adding one fails. */ onAdd: ((FakeContact) -> Unit)? = null, contacts: () -> List<FakeContact>) = fake("com.android.contacts", { uri, values ->
    // The contact is there once its name is.
    val new = (contacts().maxOfOrNull { it.id } ?: 0) + 1
    if (onAdd == null) null
    else if (uri.lastPathSegment == "raw_contacts") Uri.withAppendedPath(uri, "$new")
    else uri.also { onAdd(FakeContact(values.getAsLong("raw_contact_id"), values.getAsString("data1"))) }
}) { uri, _, args ->
    val path = uri.pathSegments
    val byArg = contacts().firstOrNull { "${it.id}" == args?.firstOrNull() }
    when {
        path[0] == "contacts" -> contacts().filter { "k${it.id}" in path || "${it.id}" == path.last() }
            .map { mapOf("_id" to it.id, "lookup" to "k${it.id}", "display_name" to it.name, "photo_thumb_uri" to null) }
        path == listOf("data") && args!![1] in byArg?.chats.orEmpty() -> listOf(mapOf("_id" to byArg!!.chats[args[1]]))
        path == listOf("data") && !args!![1].endsWith("contact_event") -> emptyList()
        path == listOf("data") -> byArg?.dates.orEmpty().map { (date, type, label) -> mapOf("data1" to date, "data2" to type, "data3" to label) }
        path[0] == "raw_contacts" && path.size == 2 -> listOf(mapOf("contact_id" to path[1].toLong()))
        path[0] == "raw_contacts" -> byArg?.rawNames.orEmpty().map { mapOf("display_name" to it) }
        path.contains("phones") -> byArg?.phones.orEmpty().map { mapOf("data1" to it) }
        path.contains("emails") -> byArg?.emails.orEmpty().map { mapOf("data1" to it) }
        else -> error("Unexpected $uri")
    }
}
