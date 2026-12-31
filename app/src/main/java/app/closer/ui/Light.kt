package app.closer.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** A soft ellipse without an outline. Everything is relative to the size of the light, except the angle. */
private class Glow(val x: Float, val y: Float, val width: Float, val height: Float, val angle: Float, color: Color, strength: Float) {
    val brush = Brush.radialGradient(0f to color.copy(alpha = strength), 0.45f to color.copy(alpha = strength * 0.45f), 1f to color.copy(alpha = 0f), center = Offset.Zero, radius = 1f)
}

/** Uneven on purpose, so no two are alike. The same seed always gives the same light. */
private fun glows(random: Random, dark: Boolean): List<Glow> {
    fun glow(reach: Float, width: Float, height: Float, color: Color, strength: Float): Glow {
        val towards = random.nextFloat() * 2 * PI.toFloat()
        return Glow(cos(towards) * reach, sin(towards) * reach, width, height, random.nextFloat() * 180, color, strength)
    }
    // Light cannot glow on white, so there it is honey all the way in.
    val halo = (if (dark) listOf(0xFFFFB054, 0xFFFFC478, 0xFFFFA05C) else listOf(0xFFF0A032, 0xFFF6B054, 0xFFEC9240)).random(random).let(::Color)
    val body = Color(if (dark) 0xFFFFD698 else 0xFFF2A640)
    val heart = Color(if (dark) 0xFFFFF6E4 else 0xFFEC982E)
    return List(4) { glow(0.15f + random.nextFloat() * 0.75f, 1.2f + random.nextFloat() * 1.3f, 0.8f + random.nextFloat() * 0.7f, halo, (if (dark) 0.4f else 0.5f) * (0.35f + random.nextFloat() * 0.45f)) } +
        List(3) { glow(random.nextFloat() * 0.22f, 0.7f + random.nextFloat() * 0.35f, 0.45f + random.nextFloat() * 0.25f, body, 0.65f) } +
        glow(0f, 0.42f, 0.32f, heart, 0.9f)
}

/**
 * A small warm light in the margin, level with the first line of the text it is put on. It says that this mattered, and nothing else:
 * only its size means something, [below] the highest rung or on it, and that by very little. The smaller, the fainter.
 */
@Composable
fun Modifier.warmLight(seed: Long, below: Int, isNew: Boolean, onLit: () -> Unit): Modifier {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val line = MaterialTheme.typography.bodyLarge.lineHeight
    val lit = remember { Animatable(if (isNew) 0f else 1f) }
    LaunchedEffect(Unit) { onLit(); lit.animateTo(1f, tween(900)) }
    return drawWithCache {
        val random = Random(seed)
        val margin = 12.dp.toPx() + (random.nextFloat() - 0.5f) * 4.dp.toPx()
        val x = if (layoutDirection == LayoutDirection.Ltr) -margin else size.width + margin
        val y = line.toPx() / 2 + (random.nextFloat() - 0.5f) * 3.dp.toPx()
        val scale = (7.6f - below).dp.toPx()
        val strength = 0.85f - 0.15f * below
        val glows = glows(random, dark)
        onDrawBehind {
            for (g in glows) withTransform({
                translate(x + g.x * scale, y + g.y * scale)
                rotate(g.angle, Offset.Zero)
                scale(g.width * scale, g.height * scale, Offset.Zero)
            }) { drawCircle(g.brush, 1f, Offset.Zero, alpha = strength * lit.value) }
        }
    }
}
