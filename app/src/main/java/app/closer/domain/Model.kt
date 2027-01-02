package app.closer.domain

import androidx.room3.ColumnInfo
import androidx.room3.Embedded
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey
import androidx.room3.Relation
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames

/** DO is something the user did for them: a meal, a helping hand, a gift. */
enum class Kind { CALL, TEXT, MEET, DO }
enum class Direction { OUT, IN, UNKNOWN }
/** Whether there is a goal to be reminded of. Backups from before version 0.22 may say AVERAGE, a kind of goal there no longer is. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
enum class GoalMode { @JsonNames("AVERAGE") MAX, NONE }

/** Which kinds of contact reset the clock for a person. */
enum class Counts { ANY, CALLS, VISITS }

/** Where contact happened, and which apps belong to it. */
enum class Channel(private val en: String, vararg val packages: String) {
    /** For a name: valid in any app. For an event: logged by hand. */
    ANY(""),
    PHONE("Phone"),
    SMS("Text message", "com.google.android.apps.messaging", "com.samsung.android.messaging"),
    WHATSAPP("WhatsApp", "com.whatsapp", "com.whatsapp.w4b"),
    MESSENGER("Messenger", "com.facebook.orca", "com.facebook.mlite"),
    SIGNAL("Signal", "org.thoughtcrime.securesms"),
    TELEGRAM("Telegram", "org.telegram.messenger", "org.telegram.messenger.web"),
    INSTAGRAM("Instagram", "com.instagram.android"),
    SNAPCHAT("Snapchat", "com.snapchat.android"),
    VIBER("Viber", "com.viber.voip"),
    DISCORD("Discord", "com.discord"),
    TEAMS("Teams", "com.microsoft.teams"),
    MEET("Google Meet", "com.google.android.apps.tachyon"),
    /** Shows chats from many networks, and does not say here which one. */
    BEEPER("Beeper", "com.beeper.android");

    /** The others are names. */
    val label get() = when (this) { PHONE -> say(en, "Telefon"); SMS -> say(en, "Sms"); else -> en }

    companion object {
        fun ofPackage(pkg: String) = entries.firstOrNull { pkg in it.packages }
    }
}

enum class IdentityKind { PHONE, EMAIL, NAME }
enum class Origin { CONTACTS, USER }

/** Someone the user wants to stay in touch with, or a group of them. Dates are epoch days. */
@Serializable
@Entity(tableName = "person")
data class Person(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val contactId: Long = 0,
    val lookupKey: String = "",
    val name: String,
    val photoUri: String? = null,
    val goalMode: GoalMode = GoalMode.MAX,
    val goalDays: Int = 14,
    val counts: Counts = Counts.ANY,
    val countIncoming: Boolean = true,
    val snoozeUntil: Long? = null,
    val lastNotified: Long? = null,
    /** How often the user was reminded since the last contact. */
    @ColumnInfo(defaultValue = "0") val reminders: Int = 0,
    /** Resting: no goal, no reminders, no counting of days, for as long as the user likes. */
    @ColumnInfo(defaultValue = "0") val paused: Boolean = false,
    val created: Long,
    /** Set for someone the user sees anyway, at home or at work: nothing is counted or stored from this day on. */
    val everydaySince: Long? = null,
    /** The last day of seeing them every day, once that has ended. Counts as being in touch. */
    val seenUntil: Long? = null,
    /** How often to invite the user to set time aside for them; 0 is never. */
    @ColumnInfo(defaultValue = "0") val togetherDays: Int = 0,
    /** A couple, a family, a circle of friends. The name is blank unless the user gave one. */
    @ColumnInfo(defaultValue = "0") val isGroup: Boolean = false,
    /** For a group: contact with one is contact with all. Otherwise at least two have to be part of it. */
    @ColumnInfo(defaultValue = "1") val oneForAll: Boolean = true,
    /** For someone in a group: also has a row and a goal alone. */
    @ColumnInfo(defaultValue = "0") val solo: Boolean = false,
    /** Whether to remind of their birthday and other dates on the contact card, on the day. */
    @ColumnInfo(defaultValue = "1") val remindDates: Boolean = true,
    /** On which holidays to invite the user to greet them, by name and with commas between. See [greetedOn]. */
    @ColumnInfo(defaultValue = "") val holidays: String = "",
    /** Whether to suggest a next small step on the ladder. Off once the user said that it is fine as it is. */
    @ColumnInfo(defaultValue = "1") val climb: Boolean = true,
    /** Close without meeting up, for whatever reason: Closer never suggests it. */
    @ColumnInfo(defaultValue = "0") val afar: Boolean = false,
    /**
     * Without a phone of their own, such as a child: the person through whom the user reaches them, or 0 if nobody was chosen.
     * Null for everyone reached directly. Of a group it is only worked out, from the people in it.
     */
    val via: Long? = null,
    /** The day the user chose to say hello, whether or not it is time by then. Nothing once that day is over. */
    val helloOn: Long? = null,
) {
    /** Reached through someone else, so the rungs of the ladder go by other words. */
    val through get() = via != null
    val everyday get() = everydaySince != null
    /** Whoever is seen every day is not far, whatever was said before. */
    val apart get() = afar && !everyday
    /** What counts now. From afar a goal of meeting up would ask for just that, so then anything does; it is kept for when they are back. */
    val counting get() = if (apart && counts == Counts.VISITS) Counts.ANY else counts
}

@Serializable
@Entity(
    tableName = "membership", primaryKeys = ["groupId", "personId"],
    foreignKeys = [
        ForeignKey(entity = Person::class, parentColumns = ["id"], childColumns = ["groupId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Person::class, parentColumns = ["id"], childColumns = ["personId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("personId")],
)
data class Membership(val groupId: Long, val personId: Long, val joined: Long)

/** One way a person shows up: a number, an email address, or a name in some app. */
@Serializable
@Entity(
    tableName = "identity",
    foreignKeys = [ForeignKey(entity = Person::class, parentColumns = ["id"], childColumns = ["personId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["personId", "kind", "channel", "normalized"], unique = true)],
)
data class Identity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val personId: Long,
    val kind: IdentityKind,
    val channel: Channel = Channel.ANY,
    val value: String,
    val normalized: String,
    val origin: Origin,
)

fun identity(personId: Long, kind: IdentityKind, value: String, origin: Origin, channel: Channel = Channel.ANY) = Identity(
    personId = personId, kind = kind, channel = channel, value = value, origin = origin,
    normalized = if (kind == IdentityKind.PHONE) phoneDigits(value) else cleanName(value),
)

/** One moment of contact. Never holds what was said, only what the user wants to remember of what they did. */
@Serializable
@Entity(
    tableName = "event",
    foreignKeys = [
        ForeignKey(entity = Person::class, parentColumns = ["id"], childColumns = ["personId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Identity::class, parentColumns = ["id"], childColumns = ["identityId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index(value = ["personId", "source", "sourceKey"], unique = true), Index("identityId")],
)
data class Event(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val personId: Long,
    val kind: Kind,
    val channel: Channel,
    val direction: Direction,
    val time: Long,
    val source: String,
    val sourceKey: String,
    /** The hand-linked name that brought this in, so unlinking can take it out again. */
    val identityId: Long? = null,
    /** A few words of the user's own about something they did for them, if they like. Only for DO. */
    val note: String? = null,
) {
    companion object {
        const val CALLS = "calls"
        const val SMS = "sms"
        const val NOTIFICATION = "notification"
        const val MANUAL = "manual"
        const val BEEPER = "beeper"
    }
}

/** A chat name that matches nobody yet, kept so it can be linked on someone's page. [ignored] was set by hand until version 0.30. */
@Entity(tableName = "sender", indices = [Index(value = ["channel", "normalized"], unique = true)])
data class Sender(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val channel: Channel,
    val name: String,
    val normalized: String,
    val lastSeen: Long,
    @ColumnInfo(defaultValue = "0") val ignored: Boolean = false,
)

@Entity(
    tableName = "sighting",
    foreignKeys = [ForeignKey(entity = Sender::class, parentColumns = ["id"], childColumns = ["senderId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["senderId", "sourceKey"], unique = true)],
)
data class Sighting(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val senderId: Long,
    val kind: Kind,
    val direction: Direction,
    val time: Long,
    val sourceKey: String,
)

/** What the app reads, as the user can turn it on and off here. That stands apart from what Android allows. */
enum class Access(vararg val sources: String) {
    PHONE(Event.CALLS, Event.SMS), CHATS(Event.NOTIFICATION), BEEPER(Event.BEEPER), CALENDAR;
    val off get() = "off.$name"
}

@Entity(tableName = "setting")
data class Setting(@PrimaryKey val key: String, val value: Long)

data class Watched(
    @Embedded val person: Person,
    @Relation(parentColumns = ["id"], entityColumns = ["personId"]) val identities: List<Identity>,
) {
    val phones get() = identities.filter { it.kind == IdentityKind.PHONE }.map { it.value }
}
