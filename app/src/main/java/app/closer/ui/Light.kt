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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Density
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

private fun DrawScope.shine(glows: List<Glow>, x: Float, y: Float, scale: Float, alpha: Float) {
    for (g in glows) withTransform({
        translate(x + g.x * scale, y + g.y * scale)
        rotate(g.angle, Offset.Zero)
        scale(g.width * scale, g.height * scale, Offset.Zero)
    }) { drawCircle(g.brush, 1f, Offset.Zero, alpha = alpha) }
}

/**
 * The ring around a face, from the same light as the rest: a little thicker here and warmer there, with an uneven glow. [seed] gives everyone
 * a ring of their own. The band is as wide and as clear for all; only the light around it follows [warmth], and it never goes out.
 * [lit] is null for a ring without light. The [sweep] is centred at the bottom.
 */
fun DrawScope.glowingRing(seed: Long, stroke: Float, track: Color, lit: Color?, sweep: Float, warmth: Float, dark: Boolean) {
    val random = Random(seed)
    val (a, b, c) = List(3) { random.nextFloat() * 2 * PI.toFloat() }
    val radius = size.minDimension / 2 - stroke * 0.6f
    fun half(at: Float) = stroke / 2 * (1 + 0.22f * sin(2 * at + a) + 0.11f * sin(3 * at + b) + 0.04f * sin(7 * at + c))
    fun middle(at: Float) = radius + stroke * 0.06f * sin(3 * at + c)
    fun on(at: Float, from: Float) = center + Offset(cos(at) * from, sin(at) * from)
    fun band(sweep: Float) = Path().apply {
        val start = (90f - sweep / 2) * RADIANS
        val steps = 120
        fun point(i: Int) = start + sweep * RADIANS * i / steps
        fun line(points: Iterable<Offset>) = points.forEachIndexed { i, p -> if (i == 0 && isEmpty) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
        val outer = (0..steps).map { on(point(it), middle(point(it)) + half(point(it))) }
        val inner = (0..steps).map { on(point(it), middle(point(it)) - half(point(it))) }
        if (sweep >= 360f) { fillType = PathFillType.EvenOdd; addPolygon(outer); addPolygon(inner) }
        else {
            line(outer)
            // Round ends, so the opening looks meant.
            for ((i, way) in listOf(steps to 1, 0 to -1)) {
                val at = point(i)
                val end = on(at, middle(at))
                line((1..7).map { val turn = at + (if (way > 0) 0f else PI.toFloat()) + it * PI.toFloat() / 8; end + Offset(cos(turn) * half(at), sin(turn) * half(at)) })
                if (way > 0) line(inner.reversed())
            }
            close()
        }
    }
    drawPath(band(360f), track)
    if (lit == null) return
    val glow = (if (dark) 0.2f else 0.13f) * (0.3f + 0.9f * warmth)
    var at = 90f - sweep / 2
    while (at < 90f + sweep / 2) {
        val r = stroke * (1.5f + 1.1f * warmth) * (0.85f + random.nextFloat() * 0.4f)
        val spot = on(at * RADIANS, radius + (random.nextFloat() - 0.5f) * stroke * 0.5f)
        val strength = glow * (0.75f + random.nextFloat() * 0.5f)
        drawCircle(Brush.radialGradient(0f to lit.copy(alpha = strength), 0.5f to lit.copy(alpha = strength * 0.4f), 1f to lit.copy(alpha = 0f), center = spot, radius = r), r, spot)
        at += 5f + random.nextFloat() * 3f
    }
    val tones = List(6) { lerp(lit, if (random.nextBoolean()) Color(0xFFFFE9C4) else Color(0xFFE8801E), random.nextFloat() * 0.32f) }
    drawPath(band(sweep), Brush.sweepGradient(tones + tones.first(), center))
    // Where it is warmest the band itself catches light, in the part that is there when the ring is open too.
    repeat(5) { i ->
        val there = ((warmth - 0.3f - i * 0.12f) / 0.2f).coerceIn(0f, 1f)
        val where = (-30f + (i * 2 % 5 + random.nextFloat() * 0.8f) * 48f) * RADIANS
        shine(glows(random, dark), on(where, middle(where)).x, on(where, middle(where)).y, stroke * (0.9f + random.nextFloat() * 0.5f), there * 0.9f)
    }
}
private const val RADIANS = PI.toFloat() / 180
private fun Path.addPolygon(points: List<Offset>) { points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }; close() }

/** One star, always in the same place. It is there once the sky is [from] full. */
private class Star(val x: Float, val y: Float, val from: Float, val size: Float, val strength: Float, val glows: List<Glow>)

/**
 * The night sky behind the invitation. The same stars in the same places every day, and more of them the fuller it is, so it never looks
 * like something was taken away. Some are always there.
 */
class NightSky(density: Density, private val width: Float, private val height: Float, private val dark: Boolean) {
    private val dp = density.density
    // One in each square of a grid, somewhere: scattered, but never in a heap.
    private val stars = (0..(height / (SQUARE * dp)).toInt()).flatMap { row -> (0..(width / (SQUARE * dp)).toInt()).map { column ->
        val random = Random(row * 1009L + column)
        val x = (column + random.nextFloat()) * SQUARE * dp
        val y = (row + random.nextFloat()) * SQUARE * dp
        val from = random.nextFloat()
        val large = random.nextFloat() < 0.2f
        Star(x, y, from, (if (large) 3.2f + random.nextFloat() * 2.2f else 1.3f + random.nextFloat() * 1.1f) * dp, 0.5f + random.nextFloat() * 0.5f, glows(random, dark))
    } }
    private val haze = Color(if (dark) 0xFFFFC478 else 0xFFF6B054)
    private val band = Brush.radialGradient(0f to haze.copy(alpha = 1f), 0.5f to haze.copy(alpha = 0.4f), 1f to haze.copy(alpha = 0f), center = Offset.Zero, radius = 1f)

    /** [full] from 0 to 1. Stars keep clear of [corner] and of [around], a face or words, and end where it does if there is more to read [below] it. */
    fun DrawScope.draw(full: Float, around: Rect, corner: Rect, below: Boolean) {
        val level = 0.15f + 0.85f * full
        // A faint band across, like the Milky Way, for a sky that is nearly full.
        withTransform({
            translate(width * 0.5f, minOf(height, around.bottom) * 0.42f)
            rotate(-14f, Offset.Zero)
            scale(width * 0.75f, 80 * dp, Offset.Zero)
        }) { drawCircle(band, 1f, Offset.Zero, alpha = (if (dark) 0.13f else 0.06f) * full * full) }
        val clear = around.inflate(10 * dp)
        for (s in stars) {
            if (clear.contains(Offset(s.x, s.y)) || corner.contains(Offset(s.x, s.y)) || below && s.y > around.bottom) continue
            val there = ((level - s.from) / 0.1f).coerceIn(0f, 1f)
            if (there > 0f) shine(s.glows, s.x, s.y, s.size, there * s.strength * (0.55f + 0.4f * full))
        }
    }
    private companion object { const val SQUARE = 40 }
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
            shine(glows, x, y, scale, strength * lit.value)
        }
    }
}
