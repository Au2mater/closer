package app.closer.notify

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.Manifest.permission.READ_CONTACTS
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.widget.Toast
import app.closer.app
import app.closer.data.has
import app.closer.domain.Channel
import app.closer.domain.Event
import app.closer.domain.Kind
import app.closer.domain.PersonState
import app.closer.domain.say
import kotlinx.coroutines.launch

/**
 * What these apps call a chat on someone's contact card. Not documented by them, so anything else is left alone:
 * the card also has entries that start a call.
 */
private val chatEntry = mapOf(
    "com.whatsapp" to "vnd.android.cursor.item/vnd.com.whatsapp.profile",
    "com.whatsapp.w4b" to "vnd.android.cursor.item/vnd.com.whatsapp.w4b.profile",
    "org.thoughtcrime.securesms" to "vnd.android.cursor.item/vnd.org.thoughtcrime.securesms.contact",
    "org.telegram.messenger" to "vnd.android.cursor.item/vnd.org.telegram.messenger.android.profile",
    "org.telegram.messenger.web" to "vnd.android.cursor.item/vnd.org.telegram.messenger.android.profile",
    "com.viber.voip" to "vnd.android.cursor.item/vnd.com.viber.voip.viber_number_message",
)

/** Where to write to someone. */
data class ChatWith(val id: Long, val contactId: Long, val lookupKey: String, val phone: String?, val channel: Channel?)

/** For a group, whoever of them was in touch last. The app is the one last written in. */
val PersonState.chat get() = reach.let { l ->
    ChatWith(l.person.id, l.person.contactId, l.person.lookupKey, l.phone, l.events.firstOrNull { it.kind == Kind.TEXT && it.channel != Channel.ANY }?.let { if (it.source == Event.BEEPER) Channel.BEEPER else it.channel })
}

private fun ChatWith.installed(c: Context) = channel?.takeIf { it != Channel.SMS }?.packages.orEmpty().mapNotNull { pkg -> c.packageManager.getLaunchIntentForPackage(pkg)?.let { pkg to it } }
fun ChatWith.possible(c: Context) = phone != null || installed(c).isNotEmpty()

/** Best first: the chat itself, then the app it is in, then an ordinary text message. */
fun ChatWith.ways(c: Context): List<Intent> = installed(c).let { apps ->
    apps.mapNotNull { (pkg, _) -> chatEntry[pkg]?.let { entry(c, it) }?.setPackage(pkg) } +
        apps.mapNotNull { (pkg, _) -> whatsAppLink(phone)?.takeIf { channel == Channel.WHATSAPP }?.setPackage(pkg) } +
        apps.map { it.second } + listOfNotNull(phone?.let(::textIntent))
}

/** The number of a card can change, and then belong to someone else, so the card is looked up again first. */
private fun ChatWith.entry(c: Context, type: String): Intent? = try {
    val card = if (!c.has(READ_CONTACTS) || lookupKey.isEmpty()) null else Contacts.lookupContact(c.contentResolver, Contacts.getLookupUri(contactId, lookupKey))?.let(ContentUris::parseId)
    if (card == null) null
    else c.contentResolver.query(Data.CONTENT_URI, arrayOf(Data._ID), "${Data.CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?", arrayOf("$card", type), null)?.use {
        if (it.moveToFirst()) Intent(Intent.ACTION_VIEW).setDataAndType(ContentUris.withAppendedId(Data.CONTENT_URI, it.getLong(0)), type) else null
    }
} catch (e: RuntimeException) { null }

/** Only for a number with its country, which the link needs. Opened by the app itself, not by a browser. */
private fun whatsAppLink(phone: String?): Intent? {
    val digits = phone.orEmpty().replace("(0)", "").trim().let { if (it.startsWith("+")) it.drop(1) else if (it.startsWith("00")) it.drop(2) else return null }.filter(Char::isDigit)
    return if (digits.length < 8) null else Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits"))
}

/** The first of these that works, in a window of its own, so that coming back to Closer is coming back to Closer. */
fun openFirst(c: Context, ways: List<Intent>): Boolean {
    for (i in ways) try { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true } catch (e: ActivityNotFoundException) {} catch (e: SecurityException) {}
    Toast.makeText(c, say("No app on this phone can do that.", "Der er ingen app på telefonen til det."), Toast.LENGTH_LONG).show()
    return false
}

/** Behind "Message" on a reminder: remembers it, so Closer can ask about it later, and opens the chat. Also behind "Call" on one for a holiday or about someone reached through others, as that can be all there is to see of it. Never seen itself. */
class MessageActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = app
        val about = intent.getLongExtra(EXTRA_PERSON, 0)
        suspend fun greeted() {
            app.repository.greeting(about)
            val asked = app.repository.askedVia(about)
            if (asked.isNotEmpty()) (asked + about).forEach(Reminders(app)::cancelAbout)
            Reminders(app).clearAnswered(app.repository, app.clock.zone)
        }
        intent.getStringExtra(CALL)?.let { phone ->
            if (openFirst(this, listOf(callIntent(phone)))) app.scope.launch { greeted() }
            finish()
            return
        }
        val to = ChatWith(intent.getLongExtra(ID, 0), intent.getLongExtra(CONTACT, 0), intent.getStringExtra(LOOKUP).orEmpty(), intent.getStringExtra(PHONE), intent.getStringExtra(CHANNEL)?.let(Channel::valueOf))
        Reminders(app).cancelAbout(about)
        if (openFirst(this, to.ways(this))) app.scope.launch { app.repository.messaging(to.id); greeted() }
        finish()
    }

    companion object {
        private const val ID = "id"
        private const val CONTACT = "contact"
        private const val LOOKUP = "lookup"
        private const val PHONE = "phone"
        private const val CHANNEL = "channel"
        private const val CALL = "call"
        /** With an action, or Android would take it for the one behind "Message". */
        fun call(c: Context, reminderOf: Long, phone: String) = Intent(c, MessageActivity::class.java).setAction(Intent.ACTION_DIAL).putExtra(EXTRA_PERSON, reminderOf).putExtra(CALL, phone)
        fun intent(c: Context, reminderOf: Long, to: ChatWith) = Intent(c, MessageActivity::class.java).putExtra(EXTRA_PERSON, reminderOf)
            .putExtra(ID, to.id).putExtra(CONTACT, to.contactId).putExtra(LOOKUP, to.lookupKey).putExtra(PHONE, to.phone).putExtra(CHANNEL, to.channel?.name)
    }
}
