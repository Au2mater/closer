package app.closer.domain

/** Digits without the international or trunk prefix, so "+45 12 34 56 78" and "12345678" compare. */
fun phoneDigits(raw: String): String =
    (if (international.containsMatchIn(raw)) raw.replace("(0)", "") else raw).filter { it.isDigit() }.trimStart('0')

/** After a country code, "(0)" is a hint for callers at home and not part of the number. */
private val international = Regex("""^\s*(\+|00)""")

fun samePhone(a: String, b: String): Boolean {
    val x = phoneDigits(a)
    val y = phoneDigits(b)
    val (short, long) = if (x.length <= y.length) x to y else y to x
    return if (short.length < 7) short.isNotEmpty() && short == long else long.endsWith(short)
}

private val unreadCount = Regex("""\s*\(\d+[^)]*\)\s*$""")
private val invisible = Regex("""[\u200B-\u200F\u202A-\u202E\u2066-\u2069]""")
private val spaces = Regex("""\s+""")

fun displayName(s: String) = s.replace(unreadCount, "").replace(invisible, "").trim().replace(spaces, " ")
fun cleanName(s: String) = displayName(s).lowercase()

/** Someone seen in a chat notification. */
data class Seen(
    val channel: Channel,
    val name: String,
    val uri: String?,
    val kind: Kind,
    val direction: Direction,
    val time: Long,
) {
    val key get() = "$channel-$kind-$time-$direction"
}

data class Match(val person: Person, val identity: Identity?)

/**
 * Strongest evidence first: the address book entry or number, then a name linked for this very app,
 * then a phone number shown as the name, then the contact's own name.
 * Two candidates at the same level means no match; better to ask than to guess.
 */
fun match(people: List<Watched>, seen: Seen): Match? {
    fun pick(test: (Watched) -> Identity?): Pair<Boolean, Match?> {
        val hits = people.mapNotNull { w -> test(w)?.let { Match(w.person, it) } }
        return hits.isNotEmpty() to hits.singleOrNull()
    }
    fun byPhone(number: String) = pick { w -> w.identities.firstOrNull { it.kind == IdentityKind.PHONE && samePhone(it.value, number) } }
    fun byName(channel: Channel) = cleanName(seen.name).let { n ->
        pick { w -> w.identities.firstOrNull { it.kind == IdentityKind.NAME && it.channel == channel && it.normalized == n } }
    }

    val uri = seen.uri
    if (uri != null) {
        if (uri.startsWith("tel:")) {
            byPhone(uri.removePrefix("tel:").replace("%2B", "+")).let { (hit, m) -> if (hit) return m }
            // A number of nobody here: someone else, even with the same name in the address book.
            return byName(seen.channel).second
        }
        val key = uri.substringAfter("/lookup/", "").substringBefore('/').substringBefore('?')
        // On a child's card it is the parent who writes.
        if (key.isNotEmpty()) people.singleOrNull { it.person.lookupKey == key && !it.person.through }?.let { return Match(it.person, null) }
    }
    byName(seen.channel).let { (hit, m) -> if (hit) return m }
    if (seen.name.none { it.isLetter() }) return byPhone(seen.name).second
    return byName(Channel.ANY).second
}

/** Rough likeness of two names, for putting likely candidates first. */
fun nameLikeness(a: String, b: String): Int {
    val x = cleanName(a).split(' ', '-').filter { it.length > 1 }
    val y = cleanName(b).split(' ', '-').filter { it.length > 1 }
    return x.sumOf { p -> y.maxOfOrNull { q -> if (p == q) 3 else if (p.startsWith(q) || q.startsWith(p)) 2 else 0 } ?: 0 }
}
