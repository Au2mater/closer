package app.closer.ui

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.text.style.LineBreak
import app.closer.R
import app.closer.domain.askedAbout
import app.closer.domain.Card
import app.closer.domain.Counts
import app.closer.domain.Kind
import app.closer.domain.PersonState
import app.closer.domain.Plan
import app.closer.domain.callLabel
import app.closer.domain.chatLabel
import app.closer.domain.aside
import app.closer.domain.Occasion
import app.closer.domain.dayCount
import app.closer.domain.longAgo
import app.closer.domain.near
import app.closer.domain.note
import app.closer.domain.onDay
import app.closer.domain.quietLine
import app.closer.domain.helloInvitation
import app.closer.domain.invitation
import app.closer.domain.wroteLast
import app.closer.domain.say
import app.closer.domain.shortDate
import app.closer.domain.sky
import app.closer.domain.spoken
import app.closer.domain.step
import app.closer.notify.ChatWith
import app.closer.notify.chat
import app.closer.notify.possible
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** What can be done from the invitation. */
class HomeActions(
    /** What comes last is done once the other app opened. */
    val message: (ChatWith, () -> Unit) -> Unit = { _, _ -> }, val call: (String, () -> Unit) -> Unit = { _, _ -> }, val plan: (Long) -> Unit = {},
    val answer: (Plan, Long, List<Long>?, Kind) -> Unit = { _, _, _, _ -> }, val notToday: (Long) -> Unit = {}, val greeting: (Long) -> Unit = {}, val skip: (Occasion, Long) -> Unit = { _, _ -> }, val closed: (Long) -> Unit = {}, val shown: (Long) -> Unit = {},
)

/** One person to say hello to, and below everyone in their own place. No days here: they are a prompt, not a measure. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeContent(
    people: List<PersonState>?, card: Card?, ready: Boolean, canAdd: Boolean,
    onAdd: () -> Unit, onOpen: (Long) -> Unit, onSetup: () -> Unit, onSettings: () -> Unit,
    updating: Boolean, onUpdate: () -> Unit, act: HomeActions = HomeActions(),
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val refresh = rememberPullToRefreshState()
    val invited = (card as? Card.Invite)?.state
    // Each time it is looked at, also when Closer stayed open since yesterday.
    if (invited != null) LaunchedEffect(invited.person.id, invited.status.today) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { act.shown(invited.person.id) } }
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        floatingActionButton = {
            if (!people.isNullOrEmpty()) FloatingActionButton(onClick = onAdd, shape = CircleShape,
                elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp)) { Glyph(R.drawable.ic_add, say("Add person", "Tilføj person")) }
        },
    ) { inner ->
        when {
            people == null -> Unit
            people.isEmpty() -> Column {
                TopAppBar(title = {}, actions = { IconButton(onClick = onSettings) { Glyph(R.drawable.ic_tune, say("Settings", "Indstillinger")) } })
                Empty(ready, canAdd, onAdd, onSetup, Modifier.padding(bottom = inner.calculateBottomPadding()))
            }
            // Nobody moves under the finger once they are shown, so all of it waits for who is invited.
            card == null -> Unit
            else -> PullToRefreshBox(updating, onUpdate, Modifier.fillMaxSize(), state = refresh, indicator = {
                // Leave the invitation and the line on a quiet day readable during refresh.
                val start = inner.calculateStartPadding(LocalLayoutDirection.current)
                PullToRefreshDefaults.Indicator(refresh, updating, Modifier.align(Alignment.TopStart).padding(start = start + 12.dp))
            }) {
                val top = inner.calculateTopPadding()
                val sides = LocalLayoutDirection.current.let { inner.calculateStartPadding(it) to inner.calculateEndPadding(it) }
                val list = rememberLazyListState()
                val behind = with(LocalDensity.current) { (top + FIELD_GAP).toPx() }
                val past by remember(behind) { derivedStateOf { list.layoutInfo.visibleItemsInfo.let { all -> all.isNotEmpty() && all.none { it.index == 0 && it.offset + it.size > behind } } } }
                LightStatusBar(card != Card.Quiet && !past)
                val full = remember(people) { sky(people) ?: 0f }
                val line = remember(people) { quietLine(people) }
                val others = people.filter { it.person.id != card.state?.person?.id }
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val bottom = inner.calculateBottomPadding() + 96.dp
                    val width = maxWidth - sides.first - sides.second
                    // By how many there are in all, so nobody grows or shrinks when someone is invited.
                    val face = faceFor(people.size).let { if (low()) minOf(it, 72.dp) else it }
                    val least = maxOf(face + 12.dp, if (LocalDensity.current.fontScale > 1.15f) 120.dp else 84.dp)
                    val fit = (width / least).toInt().coerceAtLeast(1)
                    val columns = if (card == Card.Quiet && !low()) minOf(fit, columnsFor(others.size)) else fit
                    val cell = minOf(width / columns, maxOf(face * 1.5f, least))
                    LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(sides.first, 0.dp, sides.second, bottom), verticalArrangement = Gathered) {
                        // With nobody else to show, the invitation has the room to itself.
                        item { Field(card, line, full, people.first().status.today, top, sides, if (others.isEmpty()) maxHeight - bottom else 0.dp, onSettings, onOpen, act) { refresh.distanceFraction } }
                        items(rows(others, columns)) { row ->
                            Row(Modifier.fillMaxWidth(), Arrangement.Center) { row.forEach { key(it.person.id) { Small(it, face, Modifier.width(cell), onOpen) } } }
                        }
                        if (!ready) item { Quiet(say("Finish setup", "Færdiggør opsætningen"), onSetup) }
                    }
                }
                // Faces do not run into the clock.
                if (past) Box(Modifier.fillMaxWidth().height(top).background(MaterialTheme.colorScheme.surface))
            }
        }
    }
}

@Composable
private fun Quiet(text: String, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth(), Arrangement.Center) { TextButton(onClick, Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { Text(text) } }

/** Few people get larger faces, so one or two do not look like the start of a list. Everyone's is the same size. */
private fun faceFor(count: Int) = when (count) { 1 -> 168.dp; 2 -> 136.dp; 3 -> 124.dp; 4 -> 104.dp; 5, 6 -> 92.dp; in 7..9 -> 84.dp; in 10..12 -> 72.dp; else -> 64.dp }

/** At most this many side by side on a quiet day, so a few people form a group instead of a line. */
private fun columnsFor(count: Int) = when (count) { 0, 1 -> 1; in 2..4 -> 2; in 5..9 -> 3; else -> Int.MAX_VALUE }

/** Full rows, except that the last two share what is left, so nobody ends up alone below a crowd. */
internal fun <T> rows(all: List<T>, columns: Int): List<List<T>> {
    val left = all.size % columns
    if (left == 0 || all.size < columns) return all.chunked(columns)
    val shared = columns + left
    val (full, rest) = all.take(all.size - shared) to all.takeLast(shared)
    return full.chunked(columns) + rest.chunked((shared + 1) / 2)
}

/** The field stays at the top; whoever is below it rests in the middle of the room left. Only matters while it all fits. */
private object Gathered : Arrangement.Vertical {
    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) {
        if (sizes.isEmpty()) return
        outPositions[0] = 0
        var y = sizes[0] + ((totalSize - sizes.sum()) / 2).coerceAtLeast(0)
        for (i in 1 until sizes.size) { outPositions[i] = y; y += sizes[i] }
    }
}

/** The top of the screen: aubergine with someone in it, or pale and small when there is nothing to do. */
@Composable
private fun Field(card: Card, line: String?, full: Float, today: LocalDate, top: Dp, sides: Pair<Dp, Dp>, height: Dp, onSettings: () -> Unit, onOpen: (Long) -> Unit, act: HomeActions, pull: () -> Float) {
    val colors = LocalField.current
    val busy = card != Card.Quiet
    val depth by animateDpAsState(if (busy && card !is Card.Closing) 16.dp else 5.dp, tween(300), label = "field depth")
    val edge = remember { Path() }
    var declined by remember(today) { mutableStateOf(false) }
    val ground by animateColorAsState(if (busy) colors.ground else MaterialTheme.colorScheme.primaryContainer, tween(500), label = "field")
    val ink by animateColorAsState(if (busy) colors.ink else MaterialTheme.colorScheme.onPrimaryContainer, tween(500), label = "ink")
    // More stars come in slowly, after a hello. Fewer are simply that, the next time.
    val stars = remember { Animatable(full) }
    LaunchedEffect(full) { if (full > stars.value) stars.animateTo(full, tween(1500)) else stars.snapTo(full) }
    val density = LocalDensity.current
    val sky = remember(density) { NightSky(density) }
    val honey by animateColorAsState(if (busy) colors.ring else MaterialTheme.colorScheme.tertiary, tween(500), label = "stars")
    var field by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var middle by remember { mutableStateOf(Rect.Zero) }
    var corner by remember { mutableStateOf(Rect.Zero) }
    val centre = Modifier.onGloballyPositioned { at -> field?.takeIf { it.isAttached }?.let { middle = it.localBoundingBoxOf(at) } }
    CompositionLocalProvider(LocalContentColor provides ink) {
        // The colour reaches the edges, also beside a camera or buttons at the side; what is in it does not.
        Box(Modifier.layout { it, c ->
            val (start, end) = sides.first.roundToPx() to sides.second.roundToPx()
            val p = it.measure(c.copy(minWidth = c.maxWidth + start + end, maxWidth = c.maxWidth + start + end))
            layout(c.maxWidth, p.height) { p.placeRelative(-start, 0) }
        }.fillMaxWidth().onPlaced { field = it }.drawBehind {
            // Let the edge follow the pull within the gap, keeping every tap target still.
            val side = size.height - FIELD_GAP.toPx() - depth.toPx()
            val dip = depth.toPx() + 10.dp.toPx() * pull().coerceIn(0f, 1f)
            edge.rewind()
            edge.moveTo(0f, 0f)
            edge.lineTo(size.width, 0f)
            edge.lineTo(size.width, side)
            edge.quadraticTo(size.width / 2, side + 2 * dip, 0f, side)
            edge.close()
            drawPath(edge, ground)
            // Without any words there is nothing in the middle to keep clear of.
            val clear = middle.takeIf { busy || line != null }
            if (clear != Rect.Zero) clipPath(edge) { with(sky) { draw(honey, stars.value, clear, corner, below = busy) } }
        }.padding(sides.first, top, sides.second, FIELD_GAP)) {
            Column(Modifier.fillMaxWidth().animateContentSize().heightIn(min = (height - top - FIELD_GAP).coerceAtLeast(0.dp)).padding(horizontal = 24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                when (card) {
                    is Card.Closing -> {
                        // Seen, not said: the ring closes, and that is all.
                        val s = card.state
                        val lifecycle = LocalLifecycleOwner.current.lifecycle
                        val close = remember(s.person.id) { Animatable(0f) }
                        LaunchedEffect(s.person.id) {
                            lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
                            delay(500)
                            close.animateTo(1f, tween(400, easing = FastOutSlowInEasing))
                            // Seen, so also when the user leaves right away.
                            try { delay(1200) } finally { act.closed(s.person.id) }
                        }
                        Above()
                        RingAvatar(s, faceSize(), centre, onField = true, closed = { close.value })
                        Text(s.person.name, Modifier.padding(top = 20.dp, bottom = 40.dp).semantics { contentDescription = s.spoken() }, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                    }
                    is Card.Congratulate -> {
                        val holiday = card.occasion.holiday != null
                        // Of a child, Closer cannot see it either.
                        val unseen = holiday || card.occasion.person.through
                        Someone(centre, card.state, card.occasion.invitation(), null, onOpen) {
                            // For a group, whoever has the birthday.
                            Hello(card.state.members.firstOrNull { it.person.id == card.occasion.person.id } ?: card.state, act, onOpen, greeting = card.occasion.person.id.takeIf { unseen })
                        }
                        // There can be others to greet, who should not have to wait behind this one.
                        if (holiday) NotToday(ink) { declined = true; act.skip(card.occasion, card.state.person.id) }
                    }
                    is Card.Confirm -> {
                        val s = card.state
                        val day = onDay(card.plan.date, s.status.today).replaceFirstChar(Char::uppercase)
                        Someone(centre, s, s.person.askedAbout(s.person.name), day, onOpen) {
                            // If others seem to have been there too, the page asks who.
                            if (card.plan.with.map { it.id }.toSet() == s.own) {
                                val met = { act.answer(card.plan, s.person.id, s.own.toList(), Kind.MEET) }
                                if (s.person.apart) { Strong(say("We talked", "Vi talte sammen")) { act.answer(card.plan, s.person.id, s.own.toList(), Kind.CALL) }; Soft(say("We met", "Vi sås"), met) }
                                else {
                                    Strong(say("We met", "Vi sås"), met)
                                    if (!s.person.everyday) Soft(say("We talked", "Vi talte sammen")) { act.answer(card.plan, s.person.id, s.own.toList(), Kind.CALL) }
                                }
                            }
                            else Strong(say("Who was there?", "Hvem var med?")) { onOpen(s.person.id) }
                            Soft(say("No", "Nej")) { act.answer(card.plan, s.person.id, null, Kind.MEET) }
                        }
                    }
                    is Card.Chosen -> {
                        Someone(centre, card.state, card.state.person.helloInvitation(), if (card.state.waiting) card.state.wroteLast() else say("As you planned", "Som du har planlagt"), onOpen) { Hello(card.state, act, onOpen, chosen = true) }
                        NotToday(ink) { declined = true; act.notToday(card.state.person.id) }
                    }
                    is Card.Invite -> {
                        // A goal of calls or visits already says what to do, and so does a message that waits for a reply.
                        val step = card.state.step().takeIf { card.state.person.counting == Counts.ANY && !card.state.waiting }
                        Someone(centre, card.state, card.state.person.invitation(), if (card.state.waiting) card.state.wroteLast() else step?.aside(), onOpen) { Hello(card.state, act, onOpen, plan = step?.kind == Kind.MEET) }
                        NotToday(ink) { declined = true; act.notToday(card.state.person.id) }
                    }
                    Card.Quiet -> {
                        val said = Modifier.semantics {
                            heading()
                            if (declined) liveRegion = LiveRegionMode.Polite
                        }
                        // The sky says enough, except to whoever cannot see it.
                        if (line == null) Spacer(said.fillMaxWidth().height(112.dp).semantics { contentDescription = say("All quiet today", "Alt er stille og roligt i dag") })
                        else Text(
                            line,
                            Modifier.padding(top = 64.dp, bottom = 36.dp).then(centre).then(said),
                            style = MaterialTheme.typography.headlineSmall.copy(lineBreak = LineBreak.Heading),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            IconButton(onClick = onSettings, Modifier.align(Alignment.TopEnd).padding(8.dp).onGloballyPositioned { at -> field?.takeIf { it.isAttached }?.let { corner = it.localBoundingBoxOf(at) } }) { Glyph(R.drawable.ic_tune, say("Settings", "Indstillinger")) }
        }
    }
}

@Composable
private fun NotToday(ink: androidx.compose.ui.graphics.Color, onClick: () -> Unit) =
    TextButton(onClick, Modifier.padding(bottom = 12.dp), colors = ButtonDefaults.textButtonColors(contentColor = ink)) { Text(say("Not today", "Ikke i dag")) }

private val FIELD_GAP = 16.dp

/** On a phone held sideways the buttons matter more than a large face. */
@Composable
private fun low() = LocalConfiguration.current.screenHeightDp < 480
@Composable
private fun faceSize() = if (low()) 96.dp else 176.dp
@Composable
private fun Above() = Spacer(Modifier.height(if (low()) 12.dp else 40.dp))

@Composable
private fun Someone(centre: Modifier, state: PersonState, title: String, sub: String?, onOpen: (Long) -> Unit, buttons: @Composable FlowRowScope.() -> Unit) {
    Above()
    RingAvatar(state, faceSize(), centre.clip(CircleShape).clickable(onClickLabel = say("Open", "Åbn"), role = Role.Button) { onOpen(state.person.id) }.semantics { contentDescription = state.spoken() }, onField = true)
    Text(title, Modifier.padding(top = 20.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium.copy(lineBreak = LineBreak.Heading), textAlign = TextAlign.Center)
    if (sub != null) Text(sub, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge)
    FlowRow(Modifier.padding(top = 20.dp, bottom = 20.dp), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(8.dp), content = buttons)
}

/** Writing first and calling next to it, unless the goal asks for a call or a visit. A holiday greeting asks for neither; [greeting] is whom it is for. Nor does a day [chosen] to say hello ask for a visit. */
@Composable
private fun Hello(state: PersonState, act: HomeActions, onOpen: (Long) -> Unit, greeting: Long? = null, plan: Boolean = false, chosen: Boolean = false) {
    // Asking the parent is an answer: the rest is up to them. Nor is anything stored about someone seen every day.
    val opened = { if (greeting != null) act.greeting(greeting) else if (state.person.through || chosen && state.lead.person.everyday) act.notToday(state.person.id) }
    val visit = state.person.counting == Counts.VISITS && greeting == null && !chosen
    val writeFirst = state.writeFirst || greeting != null || chosen && state.person.counting != Counts.CALLS
    val chat = state.chat.takeIf { it.possible(LocalContext.current) }
    val phone = state.reach.phone
    val ask = visit && state.person.through && chat != null
    val ways = listOfNotNull(
        chat?.let { state.chatLabel() to { act.message(it, opened) } }.takeIf { writeFirst },
        (say("Plan", "Planlæg") to { act.plan(state.person.id) }).takeIf { visit },
        // What was suggested comes right after writing, instead of a third choice.
        phone?.let { state.callLabel() to { act.call(it, opened) } }.takeIf { !ask && (!plan || chat == null) },
        chat?.let { state.chatLabel() to { act.message(it, opened) } }.takeIf { !writeFirst && (!visit || ask) },
        (say("Plan", "Planlæg") to { act.plan(state.person.id) }).takeIf { plan && !visit },
    ).ifEmpty { listOf(if (state.person.apart || greeting != null || chosen) say("Been in touch", "Vi har været i kontakt") to { onOpen(state.person.id) } else say("Plan", "Planlæg") to { act.plan(state.person.id) }) }
    ways.forEachIndexed { i, (label, go) -> if (i == 0) Strong(label, go) else Soft(label, go) }
}

@Composable
private fun Strong(label: String, onClick: () -> Unit) = LocalField.current.let { c ->
    Button(onClick, Modifier.heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(containerColor = c.strong, contentColor = c.onStrong)) { Text(label, style = MaterialTheme.typography.titleMedium) }
}
@Composable
private fun Soft(label: String, onClick: () -> Unit) = LocalField.current.let { c ->
    Button(onClick, Modifier.heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(containerColor = c.ink.copy(alpha = 0.16f), contentColor = c.ink)) { Text(label, style = MaterialTheme.typography.titleMedium) }
}

/** White clock and battery while the field behind them is dark. */
@Composable
private fun LightStatusBar(on: Boolean) {
    val view = LocalView.current
    val dark = isSystemInDarkTheme()
    DisposableEffect(on, dark) {
        val bars = (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.isAppearanceLightStatusBars = !dark && !on
        onDispose { bars?.isAppearanceLightStatusBars = !dark }
    }
}

@Composable
private fun Small(state: PersonState, face: Dp, modifier: Modifier, onOpen: (Long) -> Unit) {
    val c = MaterialTheme.colorScheme
    val note = state.note()
    val type = MaterialTheme.typography
    Column(modifier.clip(RoundedCornerShape(16.dp)).clickable { onOpen(state.person.id) }.semantics(mergeDescendants = true) { contentDescription = state.spoken() }
        .padding(horizontal = 4.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        RingAvatar(state, face)
        Text(state.person.name, Modifier.padding(top = if (face > 100.dp) 12.dp else 6.dp).clearAndSetSemantics {}, style = if (face > 150.dp) type.titleLarge else if (face > 100.dp) type.titleMedium else type.labelLarge, fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (note != null) Text(note, Modifier.clearAndSetSemantics {}, style = if (face > 100.dp) type.bodyMedium else type.bodySmall, textAlign = TextAlign.Center,
            color = if (state.toConfirm != null || state.near?.date == state.status.today) c.primary else c.onSurfaceVariant)
    }
}

@Composable
private fun Empty(ready: Boolean, canAdd: Boolean, onAdd: () -> Unit, onSetup: () -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxSize().padding(40.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text(say("Who do you want to stay close to?", "Hvem vil du gerne holde kontakten med?"), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Text(say("Closer notices when it has been a while, and makes the next hello easier. Everything stays on this phone.", "Closer siger til når der er gået et stykke tid, og gør det lettere at sige hej igen. Alt bliver på telefonen."), Modifier.padding(top = 16.dp),
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(32.dp))
        // Only contacts are needed to begin; the rest makes the app see more.
        if (canAdd) Button(onClick = onAdd) { Text(say("Add person", "Tilføj person")) } else Button(onClick = onSetup) { Text(say("Get started", "Kom i gang")) }
        if (canAdd && !ready) TextButton(onClick = onSetup, Modifier.padding(top = 8.dp)) { Text(say("Finish setup", "Færdiggør opsætningen")) }
    }
}

/** For the people within a group, on its page. */
fun PersonState.since() = if (person.paused) say("Paused", "På pause") else if (person.everyday) say("See every day", "Ses hver dag") else if (unknown) "" else when (val d = status.daysSince) { null -> when (person.counting) { Counts.ANY -> if (needed > 1) say("Not together", "Ikke sammen") else if (events.isNotEmpty()) say("Nothing that counts", "Ikke noget der tæller") else say("Over a year", "Over et år"); Counts.CALLS -> say("No call", "Ingen opkald"); Counts.VISITS -> say("Not met", "Ikke set hinanden") }; 0 -> say("Today", "I dag"); else -> longAgo(d, status.today)?.replaceFirstChar(Char::uppercase) ?: dayCount(d) }
