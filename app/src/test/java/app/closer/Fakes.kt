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
    var onUpdate: (Uri, ContentValues) -> Int = { _, _ -> 0 }
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = onUpdate(uri, v!!)
}

fun fake(authority: String, insert: (Uri, ContentValues) -> Uri? = { _, _ -> null }, update: (Uri, ContentValues) -> Int = { _, _ -> 0 }, answer: (Uri, String?, Array<String>?) -> List<Map<String, Any?>>) {
    Robolectric.buildContentProvider(FakeProvider::class.java).create(authority).get().let { it.onInsert = insert; it.onUpdate = update; it.answer = answer }
}

/** A row in the phone's list of calendars. */
fun fakeCalendar(id: Long = 1, name: String = "Mine", access: Int = 700, visible: Int = 1, owner: String = "me@example.com", synced: Int = 1) = mapOf("_id" to id,
    "calendar_displayName" to name, "account_name" to "me@example.com", "calendar_access_level" to access, "visible" to visible, "sync_events" to synced, "ownerAccount" to owner)

data class FakeContact(val id: Long, val name: String, val phones: List<String> = emptyList(), val rawNames: List<String> = listOf(name), val emails: List<String> = emptyList(),
    /** As written on the card, its type and label. */
    val dates: List<Triple<String?, Int, String?>> = emptyList(),
    /** Entries of chat apps, by type. */
    val chats: Map<String, Long> = emptyMap())

fun fakeContacts(/** Takes the place of the one with that id, if any. Without it, saving fails. */ onSave: ((FakeContact) -> Unit)? = null, onQuery: () -> Unit = {}, contacts: () -> List<FakeContact>) = fake("com.android.contacts", { uri, values ->
    // The contact is there once its name is.
    val new = (contacts().maxOfOrNull { it.id } ?: 0) + 1
    if (onSave == null) null
    else if (uri.lastPathSegment == "raw_contacts") Uri.withAppendedPath(uri, "$new")
    else uri.also { values.getAsLong("raw_contact_id").let { id ->
        val old = contacts().firstOrNull { it.id == id }
        onSave(if (old == null) FakeContact(id, values.getAsString("data1")) else old.copy(dates = old.dates + Triple(values.getAsString("data1"), values.getAsInteger("data2"), null)))
    } }
}, { uri, values ->
    // The only thing changed is a date.
    val id = uri.lastPathSegment!!.toLong()
    val old = contacts().firstOrNull { it.id == id / 100 }
    if (onSave == null || old == null) 0 else 1.also { onSave(old.copy(dates = old.dates.mapIndexed { i, d -> if (i.toLong() == id % 100) d.copy(first = values.getAsString("data1")) else d })) }
}) { uri, _, args ->
    val path = uri.pathSegments
    onQuery()
    val selected = contacts().filter { it.id.toString() in args.orEmpty() }
    val byArg = contacts().firstOrNull { "${it.id}" == args?.firstOrNull() }
    when {
        path[0] == "contacts" -> contacts().filter { if ("lookup" in path) "k${it.id}" in path else it in selected || "${it.id}" == path.last() }
            .map { mapOf("_id" to it.id, "lookup" to "k${it.id}", "display_name" to it.name, "photo_thumb_uri" to null, "name_raw_contact_id" to it.id) }
        path == listOf("data") && args!!.last() in byArg?.chats.orEmpty() -> listOf(mapOf("_id" to byArg!!.chats[args.last()]))
        path == listOf("data") && !args!!.last().endsWith("contact_event") -> emptyList()
        path == listOf("data") -> selected.flatMap { c -> c.dates.mapIndexed { i, (date, type, label) -> mapOf("contact_id" to c.id, "_id" to c.id * 100 + i, "data1" to date, "data2" to type, "data3" to label) } }
        path[0] == "raw_contacts" && path.size == 2 -> listOf(mapOf("contact_id" to path[1].toLong()))
        path[0] == "raw_contacts" -> selected.flatMap { c -> c.rawNames.map { mapOf("contact_id" to c.id, "_id" to c.id, "display_name" to it) } }
        path.contains("phones") -> selected.flatMap { c -> c.phones.map { mapOf("contact_id" to c.id, "data1" to it) } }
        path.contains("emails") -> selected.flatMap { c -> c.emails.map { mapOf("contact_id" to c.id, "data1" to it) } }
        else -> error("Unexpected $uri")
    }
}
