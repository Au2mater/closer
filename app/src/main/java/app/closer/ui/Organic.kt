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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.closer.domain.Kind
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/*
 * Honey shapes as if made by hand: flat, in one colour, and none of them a perfect circle. The same seed always gives the same shape.
 */

private const val FULL = 2 * PI.toFloat()
private const val RADIANS = PI.toFloat() / 180
private fun Offset.towards(angle: Float, far: Float) = this + Offset(cos(angle) * far, sin(angle) * far)
private fun Path.line(points: List<Offset>) = points.forEach { if (isEmpty) moveTo(it.x, it.y) else lineTo(it.x, it.y) }
private fun Path.closed(points: List<Offset>) { points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }; close() }

/** Nearly a circle, about [radius] large, as if drawn by a steady hand. More uneven than this and a small one looks like gravel. */
private fun dot(random: Random, at: Offset, radius: Float) = Path().apply {
    val (a, b) = List(2) { random.nextFloat() * FULL }
    val uneven = 0.85f + random.nextFloat() * 0.3f
    closed(List(48) { val turn = it * FULL / 48; at.towards(turn, radius * (1 + uneven * (0.04f * sin(2 * turn + a) + 0.022f * sin(3 * turn + b)))) })
}

/**
 * The ring around a face, a little thicker here and thinner there. [seed] gives everyone a ring of their own, all as wide on the whole.
 * [honey] is null for a ring that says nothing. The [sweep] is centred at the bottom.
 */
fun DrawScope.organicRing(seed: Long, stroke: Float, track: Color, honey: Color?, sweep: Float) {
    val random = Random(seed)
    val (a, b, c) = List(3) { random.nextFloat() * FULL }
    val radius = size.minDimension / 2 - stroke * 0.75f
    fun half(at: Float) = stroke / 2 * (1 + 0.22f * sin(2 * at + a) + 0.11f * sin(3 * at + b) + 0.04f * sin(7 * at + c))
    fun middle(at: Float) = radius + stroke * 0.06f * sin(3 * at + c)
    fun band(sweep: Float) = Path().apply {
        val angles = List(121) { (90f - sweep / 2 + sweep * it / 120) * RADIANS }
        val outer = angles.map { center.towards(it, middle(it) + half(it)) }
        val inner = angles.map { center.towards(it, middle(it) - half(it)) }
        // Round ends, so the opening looks meant.
        fun end(at: Float, from: Float) = (1..7).map { center.towards(at, middle(at)).towards(from + it * PI.toFloat() / 8, half(at)) }
        if (sweep >= 360f) { fillType = PathFillType.EvenOdd; closed(outer); closed(inner) }
        else { line(outer); line(end(angles.last(), angles.last())); line(inner.reversed()); line(end(angles.first(), angles.first() + PI.toFloat())); close() }
    }
    drawPath(band(360f), track)
    if (honey != null) drawPath(band(sweep), honey)
}

/** One star, always in the same place. It is there once the sky is [from] full. */
private class Star(val at: Offset, val from: Float, val shape: Path)

/**
 * The night sky behind the invitation. The same stars in the same places every day, and more of them the fuller it is. Some are always there.
 */
class NightSky(density: Density) {
    private val dp = density.density
    // Made once and kept, since the field changes height while it is on screen.
    private val stars = HashMap<Pair<Int, Int>, Star>()
    // One in each square of a grid, somewhere: scattered, but never in a heap.
    private fun star(row: Int, column: Int) = stars.getOrPut(row to column) {
        val random = Random(row * 1009L + column)
        val at = Offset((column + random.nextFloat()) * SQUARE * dp, (row + random.nextFloat()) * SQUARE * dp)
        val from = random.nextFloat()
        Star(at, from, dot(random, at, (if (random.nextFloat() < 0.2f) 1.9f else 0.8f + random.nextFloat() * 0.5f) * dp))
    }

    /** [full] from 0 to 1. Stars keep clear of [corner] and of [around], a face or words if there are any, and end where it does if there is more to read [below] it. */
    fun DrawScope.draw(color: Color, full: Float, around: Rect?, corner: Rect, below: Boolean) {
        val clear = around?.inflate(10 * dp)
        for (row in 0..(size.height / (SQUARE * dp)).toInt()) for (column in 0..(size.width / (SQUARE * dp)).toInt()) {
            val s = star(row, column)
            if (corner.contains(s.at) || clear != null && (clear.contains(s.at) || below && s.at.y > around.bottom)) continue
            val there = ((0.15f + 0.85f * full - s.from) / 0.1f).coerceIn(0f, 1f)
            if (there > 0f) scale(there, s.at) { drawPath(s.shape, color) }
        }
    }
    private companion object { const val SQUARE = 40 }
}

/** A step further up the ladder is a little more than the last, so that each can be told apart without the others next to it. */
private fun Kind.size() = when (this) { Kind.TEXT -> 2.6f; Kind.CALL -> 3.6f; Kind.MEET -> 4.7f; Kind.DO -> 6f }

/**
 * A honey dot in the margin, level with the first line of the text it is put on. It says that this mattered, and nothing else:
 * only its size means something, the same for everyone.
 */
@Composable
fun Modifier.dot(seed: Long, kind: Kind, isNew: Boolean, onShown: () -> Unit): Modifier {
    val honey = MaterialTheme.colorScheme.tertiary
    val line = MaterialTheme.typography.bodyLarge.lineHeight
    val grown = remember { Animatable(if (isNew) 0f else 1f) }
    LaunchedEffect(Unit) { onShown(); grown.animateTo(1f, tween(400)) }
    return drawWithCache {
        val at = Offset(if (layoutDirection == LayoutDirection.Ltr) -12.dp.toPx() else size.width + 12.dp.toPx(), line.toPx() / 2)
        val shape = dot(Random(seed), at, kind.size().dp.toPx())
        onDrawBehind { scale(grown.value, at) { drawPath(shape, honey) } }
    }
}
