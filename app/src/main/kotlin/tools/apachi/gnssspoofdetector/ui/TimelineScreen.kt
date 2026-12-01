package tools.apachi.gnssspoofdetector.ui

import android.content.res.Resources
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import tools.apachi.gnssspoofdetector.HistoryStore
import tools.apachi.gnssspoofdetector.R
import tools.apachi.gnssspoofdetector.Settings
import tools.apachi.gnssspoofdetector.WatchStore
import tools.apachi.gnssspoofdetector.core.DayPicture
import tools.apachi.gnssspoofdetector.core.SlotStats
import tools.apachi.gnssspoofdetector.core.Timeline
import java.time.ZoneId
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** How strong the "watched" band is drawn: the spoofed stretches lie on it and must stand out. */
private const val WATCHED_ALPHA = 0.32f

/** The statistics' bars are scaled to the most spoofed slot, but a share under this still does not fill the chart. */
private const val STATS_FLOOR = 0.05

/**
 * The Timeline page: the last 24 hours on the clock (a 24-hour dial, or a line from 00 to 24), where the GPS
 * was spoofed and where the app was watching it, and, when switched on, which quarter of an hour of the day is
 * spoofed most over the last 30 days. Everything is drawn from the history and the watch record: times only.
 */
@Composable
fun TimelineScreen() {
    val ctx = LocalContext.current
    val res = LocalResources.current
    val colors = LocalStateColors.current
    val settings = Settings.get(ctx)
    val prefs by settings.values.collectAsStateWithLifecycle()
    val events by HistoryStore.get(ctx).events.collectAsStateWithLifecycle()
    val watch by WatchStore.get(ctx).spans.collectAsStateWithLifecycle()

    // The hand moves: a new "now" three times a minute while the page is on screen.
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(20_000)
            }
        }
    }
    val zone = remember(nowMs / 600_000) { ZoneId.systemDefault() }
    val day = remember(events, watch, nowMs, zone) { Timeline.last24h(events, watch, nowMs, zone) }
    val stats = remember(events, watch, nowMs / 300_000, zone, prefs.timelineStats) {
        if (prefs.timelineStats) Timeline.slotStats(events, watch, nowMs, zone) else null
    }

    val spoofLine =
        if (day.events == 0) stringResource(R.string.tl_none)
        else pluralStringResource(R.plurals.tl_events, day.events, day.events, Texts.duration(res, day.spoofedMs / 1000.0))
    val watchLine =
        if (day.watchedMs == 0L) stringResource(R.string.tl_not_watched)
        else stringResource(R.string.tl_watched, Texts.duration(res, day.watchedMs / 1000.0))
    val description = "$spoofLine $watchLine"

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Section(stringResource(R.string.tl_title)) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = prefs.timelineCircular,
                    onClick = { settings.update { it.copy(timelineCircular = true) } },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                ) { Text(stringResource(R.string.tl_circular)) }
                SegmentedButton(
                    selected = !prefs.timelineCircular,
                    onClick = { settings.update { it.copy(timelineCircular = false) } },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                ) { Text(stringResource(R.string.tl_linear)) }
            }
            if (prefs.timelineCircular) DayDial(day, stats, description) else DayLine(day, stats, description)
            Legend(withStats = stats != null)
            Text(spoofLine, style = MaterialTheme.typography.bodyLarge, color = if (day.events > 0) colors.bad else Color.Unspecified)
            Hint(watchLine)
        }

        Section(stringResource(R.string.tl_stats)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.tl_stats_switch), style = MaterialTheme.typography.bodyLarge)
                    Hint(stringResource(R.string.tl_stats_hint))
                }
                Switch(checked = prefs.timelineStats, onCheckedChange = { on -> settings.update { it.copy(timelineStats = on) } })
            }
            if (stats != null) {
                Text(statsLine(res, stats), style = MaterialTheme.typography.bodyLarge)
                if (stats.enough) Hint(stringResource(R.string.tl_stats_basis, Texts.duration(res, stats.watchedMs / 1000.0)))
            }
        }
    }
}

/** What the statistics say, in a sentence. */
private fun statsLine(res: Resources, stats: SlotStats): String {
    val peak = stats.peak
    return when {
        !stats.enough -> res.getString(R.string.tl_stats_few)
        peak == null -> res.getString(R.string.tl_stats_clean)
        peak.slots >= Timeline.SLOTS -> res.getString(R.string.tl_peak_all_day, Texts.percent(peak.share))
        else -> res.getString(
            R.string.tl_peak,
            Texts.slotTime(peak.fromSlot, Timeline.SLOT_MIN),
            Texts.slotTime(peak.toSlot, Timeline.SLOT_MIN),
            Texts.percent(peak.share),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend(withStats: Boolean) {
    val colors = LocalStateColors.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LegendItem(colors.bad, stringResource(R.string.tl_legend_spoofed))
        LegendItem(MaterialTheme.colorScheme.primary.copy(alpha = WATCHED_ALPHA), stringResource(R.string.tl_legend_watched))
        if (withStats) LegendItem(colors.warn, stringResource(R.string.tl_legend_usual))
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(12.dp).background(color, RoundedCornerShape(3.dp)))
        Text(label, style = MaterialTheme.typography.labelMedium, color = LocalStateColors.current.muted)
    }
}

private fun polar(c: Offset, radius: Float, radians: Double): Offset =
    Offset(c.x + radius * cos(radians).toFloat(), c.y + radius * sin(radians).toFloat())

/** A two-digit hour label centred on [at]. */
private fun DrawScope.hourLabel(measurer: TextMeasurer, style: TextStyle, hour: Int, at: Offset, keepInside: Boolean = false) {
    val layout = measurer.measure(String.format(Locale.ROOT, "%02d", hour), style)
    var x = at.x - layout.size.width / 2f
    if (keepInside) x = x.coerceIn(0f, max(size.width - layout.size.width, 0f))
    drawText(layout, topLeft = Offset(x, at.y - layout.size.height / 2f))
}

/**
 * The day as a 24-hour dial: 00 at the top, 12 at the bottom, a hand at the present moment. The ring carries
 * the last 24 hours (watched, and spoofed on top); inside it, with [stats], one bar for each quarter of an hour.
 */
@Composable
private fun DayDial(day: DayPicture, stats: SlotStats?, description: String) {
    val colors = LocalStateColors.current
    val scheme = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelMedium.copy(color = colors.muted, fontFamily = FontFamily.Monospace)
    val track = scheme.surfaceVariant
    val watched = scheme.primary.copy(alpha = WATCHED_ALPHA)
    val hand = scheme.onSurface

    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.widthIn(max = 340.dp).fillMaxWidth().aspectRatio(1f).semantics { contentDescription = description }) {
            val ring = 18.dp.toPx()
            val c = center
            val r = size.minDimension / 2 - 30.dp.toPx() - ring / 2

            /** An arc of the ring's kind: [startDeg] from the top, clockwise, [width] thick around [radius]. */
            fun arc(color: Color, startDeg: Float, sweepDeg: Float, radius: Float, width: Float) {
                drawArc(
                    color = color,
                    startAngle = startDeg - 90f,
                    sweepAngle = sweepDeg,
                    useCenter = false,
                    topLeft = Offset(c.x - radius, c.y - radius),
                    size = Size(radius * 2, radius * 2),
                    style = Stroke(width),
                )
            }

            drawCircle(track, r, c, style = Stroke(ring))
            for (a in day.watched) arc(watched, (360.0 * a.start).toFloat(), (360.0 * (a.end - a.start)).toFloat(), r, ring)
            for (a in day.spoofed) {
                // a short event must still be seen: no thinner than six minutes of the dial
                var start = (360.0 * a.start).toFloat()
                var sweep = (360.0 * (a.end - a.start)).toFloat()
                if (sweep < 1.5f) {
                    start -= (1.5f - sweep) / 2
                    sweep = 1.5f
                }
                arc(colors.bad, start, sweep, r, ring)
            }

            for (h in 0 until 24) {
                val a = Math.toRadians(-90.0 + 15.0 * h)
                val major = h % 6 == 0
                val from = r + ring / 2 + 4.dp.toPx()
                drawLine(
                    colors.muted,
                    polar(c, from, a),
                    polar(c, from + (if (major) 7.dp else 3.dp).toPx(), a),
                    strokeWidth = (if (major) 2.dp else 1.dp).toPx(),
                )
            }
            for (h in listOf(0, 6, 12, 18)) {
                hourLabel(measurer, labelStyle, h, polar(c, r + ring / 2 + 21.dp.toPx(), Math.toRadians(-90.0 + 15.0 * h)))
            }

            if (stats != null) {
                val outer = r - ring / 2 - 6.dp.toPx()
                val longest = outer * 0.55f
                val top = max(stats.maxShare, STATS_FLOOR)
                val step = 360f / Timeline.SLOTS
                for (s in stats.slots) {
                    val share = s.share ?: continue
                    val start = step * s.slot + 0.4f
                    if (share <= 0.0) {
                        // watched enough, never spoofed: a mark that the slot has data
                        arc(colors.muted.copy(alpha = 0.45f), start, step - 0.8f, outer - 1.dp.toPx(), 2.dp.toPx())
                    } else {
                        val length = max((share / top).toFloat() * longest, 3.dp.toPx())
                        arc(colors.warn.copy(alpha = 0.9f), start, step - 0.8f, outer - length / 2, length)
                    }
                }
            }

            val now = Math.toRadians(-90.0 + 360.0 * day.nowAt)
            drawLine(hand, c, polar(c, r + ring / 2 + 3.dp.toPx(), now), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(hand, 4.dp.toPx(), c)
        }
    }
}

/**
 * The day as a line from 00 to 24 with a marker at the present moment: the same last 24 hours as the dial, and,
 * with [stats], the quarter-hour bars above it.
 */
@Composable
private fun DayLine(day: DayPicture, stats: SlotStats?, description: String) {
    val colors = LocalStateColors.current
    val scheme = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelMedium.copy(color = colors.muted, fontFamily = FontFamily.Monospace)
    val track = scheme.surfaceVariant
    val watched = scheme.primary.copy(alpha = WATCHED_ALPHA)
    val hand = scheme.onSurface

    Canvas(Modifier.fillMaxWidth().height(if (stats != null) 172.dp else 88.dp).semantics { contentDescription = description }) {
        val side = 10.dp.toPx()
        val w = size.width - 2 * side
        val labels = 22.dp.toPx()
        val ticks = 8.dp.toPx()
        val bar = 24.dp.toPx()
        val barTop = size.height - labels - ticks - bar

        fun x(dayFraction: Double): Float = side + (w * dayFraction).toFloat()

        val rounded = Path().apply { addRoundRect(RoundRect(side, barTop, side + w, barTop + bar, CornerRadius(5.dp.toPx()))) }
        clipPath(rounded) {
            drawRect(track, Offset(side, barTop), Size(w, bar))
            for (a in day.watched) drawRect(watched, Offset(x(a.start), barTop), Size(max(x(a.end) - x(a.start), 1f), bar))
            for (a in day.spoofed) {
                // a short event must still be seen
                val least = 2.5.dp.toPx()
                var x0 = x(a.start)
                var width = x(a.end) - x0
                if (width < least) {
                    x0 -= (least - width) / 2
                    width = least
                }
                drawRect(colors.bad, Offset(x0, barTop), Size(width, bar))
            }
        }

        val below = barTop + bar + 2.dp.toPx()
        for (h in 0..24) {
            val major = h % 6 == 0
            val at = x(h / 24.0)
            drawLine(
                colors.muted,
                Offset(at, below),
                Offset(at, below + (if (major) 6.dp else 3.dp).toPx()),
                strokeWidth = (if (major) 2.dp else 1.dp).toPx(),
            )
        }
        for (h in listOf(0, 6, 12, 18, 24)) {
            hourLabel(measurer, labelStyle, h, Offset(x(h / 24.0), size.height - labels / 2 + 2.dp.toPx()), keepInside = true)
        }

        val markerTop: Float
        if (stats != null) {
            val base = barTop - 8.dp.toPx()
            val tallest = base - 14.dp.toPx()
            val top = max(stats.maxShare, STATS_FLOOR)
            val slot = w / Timeline.SLOTS
            drawLine(colors.muted.copy(alpha = 0.4f), Offset(side, base), Offset(side + w, base), strokeWidth = 1.dp.toPx())
            for (s in stats.slots) {
                val share = s.share ?: continue
                val x0 = side + slot * s.slot + 0.5f
                val width = max(slot - 1f, 1f)
                if (share <= 0.0) {
                    drawRect(colors.muted.copy(alpha = 0.45f), Offset(x0, base - 2.dp.toPx()), Size(width, 2.dp.toPx()))
                } else {
                    val height = max((share / top).toFloat() * tallest, 3.dp.toPx())
                    drawRect(colors.warn.copy(alpha = 0.9f), Offset(x0, base - height), Size(width, height))
                }
            }
            markerTop = 5.dp.toPx()
        } else {
            markerTop = barTop - 9.dp.toPx()
        }

        val now = x(day.nowAt)
        drawLine(hand, Offset(now, markerTop), Offset(now, barTop + bar), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(hand, 3.5.dp.toPx(), Offset(now, markerTop))
    }
}
