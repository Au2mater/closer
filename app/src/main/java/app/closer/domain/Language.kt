package app.closer.domain

import java.time.format.DateTimeFormatter
import java.util.Locale

/** Danish if that is the phone's language, or else English. Asked anew each time, since Closer can stay in memory while the user changes it. */
val danish get() = Locale.getDefault().language == "da"

/** Every text in the app, in both languages side by side, so neither can be forgotten. */
fun say(english: String, danish: String) = if (app.closer.domain.danish) danish else english

/** For the names of days and months, which have to match the words around them, whatever the phone speaks. */
val wordLocale: Locale get() = Locale.getDefault().takeIf { danish || it.language == "en" } ?: Locale.ENGLISH

internal fun pattern(pattern: String): DateTimeFormatter = DateTimeFormatter.ofPattern(pattern, wordLocale)
