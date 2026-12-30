package app.closer.ui

import app.closer.ui.ThemeOfDay.*
import java.time.LocalDate

// The order is the rotation. Keep the last and first themes different, too.
// The same local day always gives the same line, even after a restart or a busy morning.
internal fun dailyReflection(today: LocalDate): String =
    reflections[today.toEpochDay().mod(reflections.size)].second

internal enum class ThemeOfDay { Gratitude, Affirmation, Reflection, Reassurance, Appreciation, Generosity }

internal val reflections = listOf(
    Affirmation to "What you nurture grows.",
    Reflection to "Who’s on your mind today?",
    Reassurance to "It’s okay to take time for yourself.",
    Gratitude to "Who made you smile recently?",
    Appreciation to "A familiar voice can shorten the miles.",
    Gratitude to "What small kindness stayed with you?",
    Affirmation to "Your presence matters.",
    Reflection to "What makes a good conversation?",
    Reassurance to "Friendship has room for pauses.",
    Gratitude to "Who helped you feel welcome?",
    Appreciation to "Some friends feel like home.",
    Generosity to "What do you enjoy sharing?",
    Affirmation to "The way you listen matters.",
    Reflection to "Who do you feel at ease with?",
    Reassurance to "You can care deeply and need space.",
    Gratitude to "What’s a moment you’re glad you shared?",
    Appreciation to "A photo can bring back a whole afternoon.",
    Reflection to "What does feeling close mean to you?",
    Affirmation to "Your pace is yours to choose.",
    Gratitude to "Who are you grateful for today?",
)
