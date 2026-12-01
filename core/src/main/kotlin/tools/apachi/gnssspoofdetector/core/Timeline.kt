package tools.apachi.gnssspoofdetector.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.min

/** A stretch of time on the phone's clock (ms since the epoch): [startMs] to [endMs]. Times only, never a position. */
@Serializable
data class Span(val startMs: Long, val endMs: Long) {
    val ms: Long get() = max(endMs - startMs, 0L)
}

/**
 * The record of when the app was watching the GPS: the stretches in which the receiver gave fixes the checks
 * could judge. "No spoofing" means something only inside them, so the timeline's statistics divide by this time.
 * Kept as a JSON array of spans, oldest first; nothing but two times per span.
 */
object WatchLog {
    /** Spans that ended longer ago than this are dropped: the statistics look back 30 days. */
    const val KEEP_DAYS = 35

    const val MAX_SPANS = 4000

    /** A pause shorter than this does not end a span: a fix every 30 s and a late tick are still one stretch. */
    const val JOIN_GAP_MS = 120_000L

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val serializer = ListSerializer(Span.serializer())

    fun encode(spans: List<Span>): String = json.encodeToString(serializer, spans)

    /** The spans of [text]; an unreadable file is an empty record. */
    fun decode(text: String): List<Span> =
        try {
            Timeline.union(json.decodeFromString(serializer, text))
        } catch (e: Exception) {
            emptyList()
        }

    /**
     * [spans] (oldest first) after the app watched a fix at [nowMs]: the last span grows to now when it ended
     * less than [joinGapMs] ago, otherwise a new one starts.
     */
    fun touch(spans: List<Span>, nowMs: Long, joinGapMs: Long = JOIN_GAP_MS): List<Span> {
        val last = spans.lastOrNull() ?: return listOf(Span(nowMs, nowMs))
        return when {
            // the phone's clock went back: keep the order, whatever it costs
            nowMs < last.startMs -> Timeline.union(spans + Span(nowMs, nowMs))
            nowMs <= last.endMs -> spans
            nowMs - last.endMs <= joinGapMs -> spans.subList(0, spans.size - 1) + Span(last.startMs, nowMs)
            else -> spans + Span(nowMs, nowMs)
        }
    }

    /** [spans] without those that ended more than [keepDays] before [nowMs]; at most [max], the newest. */
    fun prune(spans: List<Span>, nowMs: Long, keepDays: Int = KEEP_DAYS, max: Int = MAX_SPANS): List<Span> {
        val kept = spans.filter { it.endMs >= nowMs - keepDays * Timeline.DAY_MS }
        return if (kept.size > max) kept.subList(kept.size - max, kept.size).toList() else kept
    }
}

/** A stretch of one day as fractions of it: 0 = 00:00, 1 = 24:00 on the phone's local clock. */
data class DayArc(val start: Double, val end: Double)

/** The last 24 hours laid on one day of the clock. */
data class DayPicture(
    /** Where the GPS was spoofed. */
    val spoofed: List<DayArc>,
    /** Where the app was watching the GPS (the spoofed stretches included). */
    val watched: List<DayArc>,
    /** The present moment, as a fraction of the day. */
    val nowAt: Double,
    /** Spoofing events that touch the last 24 hours. */
    val events: Int,
    val spoofedMs: Long,
    val watchedMs: Long,
)

/** One quarter of an hour of the day over the statistics' days: [slot] 0 is 00:00-00:15. */
data class SlotShare(
    val slot: Int,
    val watchedMs: Long,
    val spoofedMs: Long,
    /** The share of the watched time in which the GPS was spoofed; null when the slot was watched too little. */
    val share: Double?,
)

/** The time of day spoofing is seen most: slots [fromSlot] up to, not including, [toSlot], around the clock. */
data class Peak(
    val fromSlot: Int,
    val toSlot: Int,
    /** How many slots it covers ([Timeline.SLOTS] = the whole day). */
    val slots: Int,
    /** Spoofed time by watched time over those slots. */
    val share: Double,
)

data class SlotStats(
    /** [Timeline.SLOTS] entries, by time of day. */
    val slots: List<SlotShare>,
    /** Null when no slot with enough watched time saw spoofing. */
    val peak: Peak?,
    val watchedMs: Long,
    val spoofedMs: Long,
    val days: Int,
) {
    /** Whether any slot was watched enough to say something. */
    val enough: Boolean get() = slots.any { it.share != null }

    val maxShare: Double get() = slots.maxOf { it.share ?: 0.0 }
}

/**
 * The spoofing history as a picture of the day: the last 24 hours on a clock, and, over a month, which time of
 * day is spoofed most. Plain arithmetic on times; the zone is the phone's, passed in.
 */
object Timeline {
    const val DAY_MS = 86_400_000L

    /** The statistics count the day in quarters of an hour. */
    const val SLOT_MIN = 15
    const val SLOTS = 24 * 60 / SLOT_MIN

    private const val DAY_NS = 86_400_000_000_000.0

    /** [spans] sorted, with overlapping and touching ones joined. */
    fun union(spans: List<Span>): List<Span> {
        if (spans.size < 2) return spans.filter { it.endMs >= it.startMs }
        val out = ArrayList<Span>(spans.size)
        for (s in spans.filter { it.endMs >= it.startMs }.sortedBy { it.startMs }) {
            val last = out.lastOrNull()
            if (last != null && s.startMs <= last.endMs) {
                if (s.endMs > last.endMs) out[out.size - 1] = Span(last.startMs, s.endMs)
            } else {
                out += s
            }
        }
        return out
    }

    /** The parts of [spans] inside [fromMs]..[toMs]. */
    fun clip(spans: List<Span>, fromMs: Long, toMs: Long): List<Span> =
        spans.mapNotNull { s ->
            val a = max(s.startMs, fromMs)
            val b = min(s.endMs, toMs)
            if (b > a) Span(a, b) else null
        }

    fun total(spans: List<Span>): Long = spans.sumOf { it.ms }

    /**
     * The stretches of spoofing the history holds: events the user marked as false alarms are left out, an
     * event still going on ends at [nowMs].
     */
    fun spoofSpans(events: List<SpoofEvent>, nowMs: Long): List<Span> =
        union(events.filter { !it.falseAlarm }.map { Span(it.startMs, min(it.endMs ?: nowMs, nowMs)) })

    /** The 24 hours before [nowMs], by the clock of [zone]. */
    fun last24h(events: List<SpoofEvent>, watch: List<Span>, nowMs: Long, zone: ZoneId): DayPicture {
        val from = nowMs - DAY_MS
        val spoofed = clip(spoofSpans(events, nowMs), from, nowMs)
        // spoofing is seen only while watching: whatever the record says, that time counts as watched
        val watched = clip(union(watch + spoofed), from, nowMs)
        return DayPicture(
            spoofed = spoofed.flatMap { arcs(it, zone) },
            watched = watched.flatMap { arcs(it, zone) },
            nowAt = dayFraction(at(nowMs, zone)),
            events = events.count { !it.falseAlarm && (it.endMs ?: nowMs) > from && it.startMs < nowMs },
            spoofedMs = total(spoofed),
            watchedMs = total(watched),
        )
    }

    /**
     * For every quarter of an hour of the day: how much of the time the app watched the GPS in it, over the
     * [days] before [nowMs], the GPS was spoofed. A slot watched less than [minWatchedMs] in all says nothing.
     */
    fun slotStats(
        events: List<SpoofEvent>,
        watch: List<Span>,
        nowMs: Long,
        zone: ZoneId,
        days: Int = 30,
        minWatchedMs: Long = 10 * 60_000L,
    ): SlotStats {
        val from = nowMs - days * DAY_MS
        val spoofed = clip(spoofSpans(events, nowMs), from, nowMs)
        val watched = clip(union(watch + spoofed), from, nowMs)
        val w = LongArray(SLOTS)
        val s = LongArray(SLOTS)
        for (x in watched) eachSlotPiece(x, zone) { slot, ms -> w[slot] += ms }
        for (x in spoofed) eachSlotPiece(x, zone) { slot, ms -> s[slot] += ms }
        val slots = List(SLOTS) { i ->
            SlotShare(i, w[i], s[i], if (w[i] >= minWatchedMs && w[i] > 0) min(s[i].toDouble() / w[i], 1.0) else null)
        }
        return SlotStats(slots, peakOf(slots), w.sum(), s.sum(), days)
    }

    /** The slot spoofed most and its neighbours, around the clock, that reach half of its share. */
    private fun peakOf(slots: List<SlotShare>): Peak? {
        val top = slots.filter { (it.share ?: 0.0) > 0.0 }.maxByOrNull { it.share ?: 0.0 } ?: return null
        val floor = (top.share ?: 0.0) * 0.5
        var first = top.slot
        var last = top.slot
        var n = 1
        while (n < SLOTS) {
            val before = (first - 1 + SLOTS) % SLOTS
            if ((slots[before].share ?: 0.0) >= floor) {
                first = before
                n++
            } else {
                break
            }
        }
        while (n < SLOTS) {
            val after = (last + 1) % SLOTS
            if ((slots[after].share ?: 0.0) >= floor) {
                last = after
                n++
            } else {
                break
            }
        }
        var watchedMs = 0L
        var spoofedMs = 0L
        var i = first
        repeat(n) {
            watchedMs += slots[i].watchedMs
            spoofedMs += slots[i].spoofedMs
            i = (i + 1) % SLOTS
        }
        val share = if (watchedMs > 0) min(spoofedMs.toDouble() / watchedMs, 1.0) else 0.0
        return Peak(first, (last + 1) % SLOTS, n, share)
    }

    private fun at(ms: Long, zone: ZoneId): ZonedDateTime = Instant.ofEpochMilli(ms).atZone(zone)

    private fun dayFraction(z: ZonedDateTime): Double = z.toLocalTime().toNanoOfDay() / DAY_NS

    /** [span] as arcs of the day: one, or two when it crosses local midnight. */
    private fun arcs(span: Span, zone: ZoneId): List<DayArc> {
        val out = ArrayList<DayArc>(2)
        var t = span.startMs
        while (t < span.endMs) {
            val z = at(t, zone)
            val midnight = z.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val end = if (midnight > t) min(midnight, span.endMs) else span.endMs
            val a = dayFraction(z)
            val b = if (end == midnight) 1.0 else dayFraction(at(end, zone))
            if (b > a) out += DayArc(a, b)
            t = end
        }
        return out
    }

    /** [span] cut at the quarter hours of [zone]'s clock: [f] gets each piece's slot of the day and length. */
    private inline fun eachSlotPiece(span: Span, zone: ZoneId, f: (slot: Int, ms: Long) -> Unit) {
        var t = span.startMs
        while (t < span.endMs) {
            val z = at(t, zone)
            val slot = (z.hour * 60 + z.minute) / SLOT_MIN
            val next = z.truncatedTo(ChronoUnit.HOURS).plusMinutes((z.minute / SLOT_MIN + 1L) * SLOT_MIN).toInstant().toEpochMilli()
            val end = if (next > t) min(next, span.endMs) else span.endMs
            f(slot, end - t)
            t = end
        }
    }
}
