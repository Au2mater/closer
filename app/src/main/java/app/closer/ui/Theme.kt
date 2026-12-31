package app.closer.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.closer.R

// Aubergine for things to do, honey only for the ring and the lights in the history. Honey is too light for text on white.
private val light = lightColorScheme(
    primary = Color(0xFF663A5F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFEFDCEB),
    onPrimaryContainer = Color(0xFF3C1B38),
    inversePrimary = Color(0xFFE3BBDA),
    secondary = Color(0xFF655661),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEFE8ED),
    onSecondaryContainer = Color(0xFF463A43),
    tertiary = Color(0xFFCF7A00),
    onTertiary = Color(0xFF1E1200),
    tertiaryContainer = Color(0xFFFFE0B5),
    onTertiaryContainer = Color(0xFF472A00),
    surface = Color(0xFFFCFBFC),
    onSurface = Color(0xFF1E1A1D),
    onSurfaceVariant = Color(0xFF5C545A),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8F5F7),
    surfaceContainer = Color(0xFFF5F1F4),
    surfaceContainerHigh = Color(0xFFF7F4F6),
    surfaceContainerHighest = Color(0xFFE8E3E7),
    outline = Color(0xFF81777E),
    outlineVariant = Color(0xFFD3CAD0),
    inverseSurface = Color(0xFF332E32),
    inverseOnSurface = Color(0xFFF6EFF4),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFFCFBFC),
    onBackground = Color(0xFF1E1A1D),
)

private val dark = darkColorScheme(
    primary = Color(0xFFE3BBDA),
    onPrimary = Color(0xFF432240),
    primaryContainer = Color(0xFF583653),
    onPrimaryContainer = Color(0xFFF8DDF1),
    inversePrimary = Color(0xFF663A5F),
    secondary = Color(0xFFD0C1CB),
    onSecondary = Color(0xFF372D35),
    secondaryContainer = Color(0xFF3A3338),
    onSecondaryContainer = Color(0xFFE9DFE6),
    tertiary = Color(0xFFFFB95C),
    onTertiary = Color(0xFF452800),
    tertiaryContainer = Color(0xFF633D00),
    onTertiaryContainer = Color(0xFFFFDDB3),
    surface = Color(0xFF141214),
    onSurface = Color(0xFFEAE5E8),
    onSurfaceVariant = Color(0xFFBCB2B9),
    surfaceContainerLowest = Color(0xFF0F0D0F),
    surfaceContainerLow = Color(0xFF1C191B),
    surfaceContainer = Color(0xFF201D20),
    surfaceContainerHigh = Color(0xFF262226),
    surfaceContainerHighest = Color(0xFF343034),
    outline = Color(0xFF968C93),
    outlineVariant = Color(0xFF4B444A),
    inverseSurface = Color(0xFFEAE5E8),
    inverseOnSurface = Color(0xFF332E32),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    background = Color(0xFF141214),
    onBackground = Color(0xFFEAE5E8),
)

@OptIn(ExperimentalTextApi::class)
private val figtree = FontFamily(listOf(400, 500, 600).map {
    Font(R.font.figtree, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})

private fun TextStyle.warm(weight: Int = 400) = copy(fontFamily = figtree, fontWeight = FontWeight(weight), letterSpacing = 0.sp)

private val type = Typography().run {
    copy(
        displayLarge = displayLarge.warm(), displayMedium = displayMedium.warm(), displaySmall = displaySmall.warm(),
        headlineLarge = headlineLarge.warm(500), headlineMedium = headlineMedium.warm(500), headlineSmall = headlineSmall.warm(500),
        titleLarge = titleLarge.warm(500).copy(fontSize = 20.sp, lineHeight = 26.sp), titleMedium = titleMedium.warm(500), titleSmall = titleSmall.warm(500),
        bodyLarge = bodyLarge.warm(), bodyMedium = bodyMedium.warm(), bodySmall = bodySmall.warm(),
        labelLarge = labelLarge.warm(600), labelMedium = labelMedium.warm(500), labelSmall = labelSmall.warm(500),
    )
}

/** Where the one invitation stands. Dark in both themes, so the honey of the ring is light enough on it. */
class FieldColors(val ground: Color, val ink: Color, val strong: Color, val onStrong: Color, val ring: Color)
val LocalField = staticCompositionLocalOf { FieldColors(Color(0xFF663A5F), Color(0xFFFFFFFF), Color(0xFFF8DDF1), Color(0xFF3C1B38), Color(0xFFFFB95C)) }
private val darkField = FieldColors(Color(0xFF46293F), Color(0xFFF8EDF5), Color(0xFFE3BBDA), Color(0xFF3C1B38), Color(0xFFFFB95C))

@Composable
fun CloserTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (dark) app.closer.ui.dark else light, typography = type) {
        if (dark) CompositionLocalProvider(LocalField provides darkField, content = content) else content()
    }
