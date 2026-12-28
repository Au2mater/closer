package app.closer.ui

import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.closer.R
import app.closer.domain.PersonState
import app.closer.domain.Status
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.temporal.ChronoUnit

/** How much of the time between last contact and due date has passed. */
fun Status.progress(created: Long): Float {
    val due = due ?: return 0f
    val from = daysSince?.let { today.minusDays(it.toLong()) } ?: java.time.LocalDate.ofEpochDay(created)
    val whole = ChronoUnit.DAYS.between(from, due)
    if (whole <= 0) return 1f
    return (ChronoUnit.DAYS.between(from, today).toFloat() / whole).coerceIn(0f, 1f)
}

/**
 * The person's face, held by a ring. Closed when you were just in touch, it opens from the top as
 * days pass, and rests as a cradle underneath when it is time again. Logging contact closes it.
 */
@Composable
fun RingAvatar(state: PersonState, size: Dp, modifier: Modifier = Modifier, onField: Boolean = false, closed: () -> Float = { 1f }) {
    val c = MaterialTheme.colorScheme
    val field = LocalField.current
    val track = if (onField) field.ink.copy(alpha = 0.18f) else c.surfaceContainerHighest
    val honey = if (onField) field.ring else c.tertiary
    val s = state.status
    val whole = state.person.everyday && !state.person.paused
    val held = whole || s.due != null && (s.daysSince != null || s.isDue)
    val sweep by animateFloatAsState(60f + 300f * (1f - s.progress(state.person.created)), tween(700, easing = FastOutSlowInEasing), label = "ring")
    val stroke = if (size > 100.dp) 7.dp else 3.5.dp
    Box(modifier.size(size).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            // From the cradle to where it is.
            val sweep = 60f + (sweep - 60f) * closed()
            val w = stroke.toPx()
            val at = Offset(w / 2, w / 2)
            val box = Size(this.size.width - w, this.size.height - w)
            drawArc(track, 0f, 360f, false, at, box, style = Stroke(w))
            if (held) drawArc(honey, 90f - sweep / 2, sweep, false, at, box, style = Stroke(w, cap = StrokeCap.Round))
        }
        if (state.members.size < 2) Face(state, size * 0.76f)
        else {
            // Two faces side by side inside one ring; the one in front keeps a thin gap.
            Face(state.members[1], size * 0.42f, Modifier.offset(size * 0.15f, size * 0.08f))
            Box(Modifier.offset(size * -0.13f, size * -0.08f).background(if (onField) field.ground else c.surface, CircleShape).padding(size * 0.02f)) { Face(state.members[0], size * 0.42f) }
        }
    }
}

@Composable
private fun Face(state: PersonState, size: Dp, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val photo by rememberPhoto(state.person.photoUri)
    val shape = modifier.size(size).clip(CircleShape)
    photo?.let { Image(it, null, shape, contentScale = ContentScale.Crop) }
        ?: Box(shape.background(c.secondaryContainer), contentAlignment = Alignment.Center) {
            Text(initials(state.person.name), color = c.onSecondaryContainer, fontWeight = FontWeight.SemiBold, fontSize = (size.value * 0.355f).sp)
        }
}

fun initials(name: String) = name.split(' ').filter { it.isNotBlank() }.let { p ->
    if (p.size > 1) "${p.first().first()}${p.last().first()}" else p.firstOrNull()?.take(1).orEmpty()
}.uppercase()

/** So a face does not blink when it moves to another place. */
private val photos = object : LruCache<String, ImageBitmap>(16_000_000) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

@Composable
private fun rememberPhoto(uri: String?) = LocalContext.current.contentResolver.let { cr ->
    produceState(uri?.let(photos::get), uri) {
        value = if (uri == null) null else withContext(Dispatchers.IO) {
            try { cr.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it)?.asImageBitmap() }?.also { photos.put(uri, it) } }
            catch (e: IOException) { null } catch (e: SecurityException) { null }
        }
    }
}

@Composable
fun Glyph(id: Int, description: String?, modifier: Modifier = Modifier) = Icon(painterResource(id), description, modifier)

@Composable
fun BackButton(onBack: () -> Unit) = IconButton(onClick = onBack) { Glyph(R.drawable.ic_back, "Back") }

/** The one kind of list row used outside the home screen. */
@Composable
fun Line(title: String, sub: String? = null, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    val tap = if (onClick == null) Modifier else Modifier.clickable(onClick = onClick)
    Row(Modifier.fillMaxWidth().then(tap).heightIn(min = 64.dp).padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing()
    }
}

@Composable
fun Stepper(text: String, less: String, more: String, onLess: (() -> Unit)?, onMore: (() -> Unit)?, big: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onLess?.invoke() }, enabled = onLess != null) { Glyph(R.drawable.ic_remove, less) }
        Text(text, Modifier.padding(horizontal = if (big) 16.dp else 4.dp),
            style = if (big) MaterialTheme.typography.displaySmall else MaterialTheme.typography.bodyLarge)
        IconButton(onClick = { onMore?.invoke() }, enabled = onMore != null) { Glyph(R.drawable.ic_add, more) }
    }
}
