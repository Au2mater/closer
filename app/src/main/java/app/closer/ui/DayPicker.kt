package app.closer.ui

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.closer.domain.say
import app.closer.domain.wordLocale
import kotlinx.coroutines.launch
import java.time.Month
import java.time.MonthDay
import java.time.format.TextStyle
import kotlin.math.roundToInt

/** A day and a month on two wheels, as in the phone's own Contacts. The year is nobody's business here. */
@Composable
fun DayDialog(title: String, start: MonthDay, onDismiss: () -> Unit, onSave: (MonthDay) -> Unit) {
    var day by rememberSaveable { mutableIntStateOf(start.dayOfMonth) }
    var month by rememberSaveable { mutableIntStateOf(start.monthValue) }
    val locale = LocalConfiguration.current.locales[0]
    val names = remember(locale) { Month.entries.map { it.getDisplayName(TextStyle.SHORT_STANDALONE, wordLocale).removeSuffix(".") } }
    val dayFirst = remember(locale) { DateFormat.getBestDateTimePattern(locale, "dMMM").let { it.indexOf('d') < it.indexOfFirst { c -> c == 'M' || c == 'L' } } }
    // The 31st is on the wheel in every month, and turns back to the last day there is.
    val last = Month.of(month).maxLength()
    LaunchedEffect(day, last) { if (day > last) day = last }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                val wheels = listOf<@Composable () -> Unit>(
                    { Wheel(say("Day", "Dag"), (1..31).map { "$it" }, day - 1, Modifier.weight(1f)) { day = it + 1 } },
                    { Wheel(say("Month", "Måned"), names, month - 1, Modifier.weight(1f)) { month = it + 1 } })
                for (w in if (dayFirst) wheels else wheels.reversed()) w()
            }
        },
        confirmButton = { TextButton({ onSave(MonthDay.of(month, day)) }, enabled = day <= last) { Text(say("Save", "Gem")) } },
        dismissButton = { TextButton(onDismiss) { Text(say("Cancel", "Annuller")) } },
    )
}

private val ROW = 56.dp
/** So many turns that nobody comes to the end. */
private const val TURNS = 200

/** Three of [items] at a time, going round, with the one in the middle chosen. For a screen reader it is a slider. */
@Composable
private fun Wheel(label: String, items: List<String>, chosen: Int, modifier: Modifier = Modifier, onChoose: (Int) -> Unit) {
    val n = items.size
    val list = rememberLazyListState(n * TURNS / 2 + chosen)
    val half = with(LocalDensity.current) { ROW.toPx() / 2 }
    val middle by remember { derivedStateOf { list.firstVisibleItemIndex + if (list.firstVisibleItemScrollOffset > half) 1 else 0 } }
    val choose by rememberUpdatedState(onChoose)
    val scope = rememberCoroutineScope()
    /** The shortest way round. */
    fun near(i: Int) = middle + Math.floorMod(i - middle + n / 2, n) - n / 2
    LaunchedEffect(middle) { choose(middle % n) }
    // Set from outside, once the finger is off.
    LaunchedEffect(chosen, list.isScrollInProgress) { if (!list.isScrollInProgress && chosen != middle % n) list.animateScrollToItem(near(chosen)) }
    Box(modifier.clearAndSetSemantics {
        contentDescription = label
        stateDescription = items[middle % n]
        progressBarRangeInfo = ProgressBarRangeInfo((middle % n).toFloat(), 0f..(n - 1).toFloat(), n - 2)
        setProgress { to -> scope.launch { list.scrollToItem(near(to.roundToInt().coerceIn(0, n - 1))) }; true }
    }) {
        LazyColumn(Modifier.fillMaxWidth().height(ROW * 3), list, contentPadding = PaddingValues(vertical = ROW), flingBehavior = rememberSnapFlingBehavior(list)) {
            items(n * TURNS) { i ->
                Box(Modifier.fillMaxWidth().height(ROW).clickable(null, null) { scope.launch { list.animateScrollToItem(i) } }, Alignment.Center) {
                    val on = i == middle
                    Text(items[i % n], color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, style = MaterialTheme.typography.headlineMedium)
                }
            }
        }
    }
}
