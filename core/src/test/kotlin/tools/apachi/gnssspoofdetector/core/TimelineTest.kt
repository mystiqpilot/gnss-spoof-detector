package tools.apachi.gnssspoofdetector.core

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val MIN = 60_000L
private const val HOUR = 60 * MIN

class TimelineTest {
    private val zone: ZoneId = ZoneOffset.ofHours(2)

    /** A moment of November 2026 on the test zone's clock. */
    private fun at(day: Int, hour: Int, minute: Int = 0, zone: ZoneId = this.zone): Long =
        LocalDateTime.of(2026, 11, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun event(startMs: Long, endMs: Long?, falseAlarm: Boolean = false) =
        SpoofEvent(id = startMs, startMs = startMs, endMs = endMs, reasons = listOf("teleport"), falseAlarm = falseAlarm)

    /** [arcs] against [hours]: pairs of clock hours. */
    private fun assertArcs(hours: List<Pair<Double, Double>>, arcs: List<DayArc>) {
        assertEquals(hours.size, arcs.size, arcs.toString())
        hours.zip(arcs).forEach { (want, got) ->
            assertEquals(want.first / 24.0, got.start, 1e-9, arcs.toString())
            assertEquals(want.second / 24.0, got.end, 1e-9, arcs.toString())
        }
    }

    @Test
    fun spansJoinAndClip() {
        val joined = Timeline.union(listOf(Span(10, 20), Span(15, 30), Span(40, 50), Span(50, 60), Span(5, 7), Span(9, 3)))
        assertEquals(listOf(Span(5, 7), Span(10, 30), Span(40, 60)), joined)
        assertEquals(listOf(Span(12, 30), Span(40, 45)), Timeline.clip(joined, 12, 45))
        assertEquals(23L, Timeline.total(Timeline.clip(joined, 12, 45)))
        assertEquals(emptyList(), Timeline.union(emptyList()))
    }

    @Test
    fun theLast24HoursOnTheClock() {
        val now = at(20, 10)
        val events = listOf(
            event(at(20, 9), null),                           // going on
            event(at(20, 5), at(20, 5, 10), falseAlarm = true), // the user said the GPS was right
            event(at(19, 23, 30), at(20, 0, 30)),             // across midnight
            event(at(19, 9), at(19, 11)),                     // began before the 24 hours
            event(at(18, 12), at(18, 13)),                    // older than the 24 hours
        )
        val watch = listOf(Span(at(19, 20), at(20, 1)), Span(at(20, 8), at(20, 9, 30)))
        val day = Timeline.last24h(events, watch, now, zone)

        assertArcs(listOf(10.0 to 11.0, 23.5 to 24.0, 0.0 to 0.5, 9.0 to 10.0), day.spoofed)
        // the watched time holds the spoofed one, whatever the record says
        assertArcs(listOf(10.0 to 11.0, 20.0 to 24.0, 0.0 to 1.0, 8.0 to 10.0), day.watched)
        assertEquals(10.0 / 24.0, day.nowAt, 1e-9)
        assertEquals(3, day.events)
        assertEquals(3 * HOUR, day.spoofedMs)
        assertEquals(8 * HOUR, day.watchedMs)
    }

    @Test
    fun anEmptyDay() {
        val day = Timeline.last24h(emptyList(), emptyList(), at(20, 18, 45), zone)
        assertEquals(emptyList(), day.spoofed)
        assertEquals(emptyList(), day.watched)
        assertEquals(0, day.events)
        assertEquals(18.75 / 24.0, day.nowAt, 1e-9)
    }

    @Test
    fun whichQuarterOfAnHourIsSpoofedMost() {
        val now = at(30, 12)
        // ten evenings watched from 20:00 to 23:00, five of them spoofed from 21:00 to 22:00
        val watch = (20..29).map { Span(at(it, 20), at(it, 23)) } + Span(at(29, 3), at(29, 3, 5))
        val events = (20..24).map { event(at(it, 21), at(it, 22)) } + event(at(26, 21), at(26, 22), falseAlarm = true)
        val stats = Timeline.slotStats(events, watch, now, zone)

        assertEquals(Timeline.SLOTS, stats.slots.size)
        assertEquals(96, Timeline.SLOTS)
        for (s in stats.slots) {
            when (s.slot) {
                in 84..87 -> assertEquals(0.5, assertNotNull(s.share), 1e-9, "slot ${s.slot}")
                in 80..91 -> assertEquals(0.0, assertNotNull(s.share), 1e-9, "slot ${s.slot}")
                else -> assertNull(s.share, "slot ${s.slot}")          // not watched, or five minutes only (03:00)
            }
        }
        assertEquals(150 * MIN, stats.slots[80].watchedMs)
        assertEquals(75 * MIN, stats.slots[84].spoofedMs)
        assertEquals(5 * MIN, stats.slots[12].watchedMs)
        val peak = assertNotNull(stats.peak)
        assertEquals(84, peak.fromSlot)   // 21:00
        assertEquals(88, peak.toSlot)     // 22:00
        assertEquals(4, peak.slots)
        assertEquals(0.5, peak.share, 1e-9)
        assertTrue(stats.enough)
        assertEquals(0.5, stats.maxShare, 1e-9)
        assertEquals(30 * HOUR + 5 * MIN, stats.watchedMs)
        assertEquals(5 * HOUR, stats.spoofedMs)
        assertEquals(30, stats.days)
    }

    @Test
    fun thePeakGoesAroundMidnight() {
        val now = at(30, 12)
        val watch = listOf(Span(at(25, 0), at(30, 0)))
        val events = (25..28).map { event(at(it, 23, 30), at(it + 1, 0, 30)) }
        val stats = Timeline.slotStats(events, watch, now, zone)
        for (slot in listOf(94, 95, 0, 1)) assertEquals(0.8, assertNotNull(stats.slots[slot].share), 1e-9, "slot $slot")
        assertEquals(0.0, assertNotNull(stats.slots[2].share), 1e-9)
        val peak = assertNotNull(stats.peak)
        assertEquals(94, peak.fromSlot)   // 23:30
        assertEquals(2, peak.toSlot)      // 00:30
        assertEquals(4, peak.slots)
        assertEquals(0.8, peak.share, 1e-9)
    }

    @Test
    fun aWeakNeighbourStaysOutOfThePeak() {
        val now = at(30, 12)
        val watch = (20..29).map { Span(at(it, 8), at(it, 10)) }
        // 09:00-09:15 on eight days, 09:15-09:30 on three of them: 0.8 and 0.3, less than half of the top
        val events = (20..27).map { event(at(it, 9), at(it, 9, if (it <= 22) 30 else 15)) }
        val peak = assertNotNull(Timeline.slotStats(events, watch, now, zone).peak)
        assertEquals(36, peak.fromSlot)
        assertEquals(37, peak.toSlot)
        assertEquals(1, peak.slots)
        assertEquals(0.8, peak.share, 1e-9)
    }

    @Test
    fun noSpoofingAndNoData() {
        val now = at(30, 12)
        val watched = Timeline.slotStats(emptyList(), listOf(Span(at(29, 8), at(29, 10))), now, zone)
        assertTrue(watched.enough)
        assertNull(watched.peak)
        assertEquals(0.0, watched.maxShare, 1e-9)

        val nothing = Timeline.slotStats(emptyList(), emptyList(), now, zone)
        assertFalse(nothing.enough)
        assertNull(nothing.peak)

        // older than the statistics' 30 days
        val old = Timeline.slotStats(listOf(event(at(1, 9) - 40 * Timeline.DAY_MS, at(1, 10) - 40 * Timeline.DAY_MS)), emptyList(), now, zone)
        assertFalse(old.enough)
    }

    @Test
    fun aDayWithAChangedClockLosesNoTime() {
        // Berlin, 2026-10-25: 03:00 summer time becomes 02:00 again, the day has 25 hours
        val berlin = ZoneId.of("Europe/Berlin")
        val start = LocalDateTime.of(2026, 10, 25, 0, 0).atZone(berlin).toInstant().toEpochMilli()
        val end = LocalDateTime.of(2026, 10, 26, 0, 0).atZone(berlin).toInstant().toEpochMilli()
        assertEquals(25 * HOUR, end - start)
        val stats = Timeline.slotStats(emptyList(), listOf(Span(start, end)), end + HOUR, berlin)
        assertEquals(25 * HOUR, stats.slots.sumOf { it.watchedMs })
        assertEquals(30 * MIN, stats.slots[8].watchedMs)    // 02:00-02:15 came twice
        assertEquals(15 * MIN, stats.slots[16].watchedMs)
        val day = Timeline.last24h(emptyList(), listOf(Span(start, end)), end, berlin)
        assertEquals(24 * HOUR, day.watchedMs)
    }

    @Test
    fun theWatchRecordGrowsInStretches() {
        val t = at(20, 10)
        var log = WatchLog.touch(emptyList(), t)
        assertEquals(listOf(Span(t, t)), log)
        log = WatchLog.touch(log, t + 30_000)
        log = WatchLog.touch(log, t + 150_000)          // two minutes later: still one stretch
        assertEquals(listOf(Span(t, t + 150_000)), log)
        assertEquals(log, WatchLog.touch(log, t + 100_000), "a moment inside the last stretch changes nothing")
        log = WatchLog.touch(log, t + 150_000 + 120_001) // a longer pause starts a new one
        assertEquals(listOf(Span(t, t + 150_000), Span(t + 270_001, t + 270_001)), log)
        // the phone's clock set back: the record stays in order
        val back = WatchLog.touch(log, t - HOUR)
        assertEquals(Span(t - HOUR, t - HOUR), back.first())
        assertEquals(3, back.size)

        val old = Span(t - 36 * Timeline.DAY_MS, t - 36 * Timeline.DAY_MS + HOUR)
        val kept = Span(t - 34 * Timeline.DAY_MS, t - 34 * Timeline.DAY_MS + HOUR)
        assertEquals(listOf(kept) + log, WatchLog.prune(listOf(old, kept) + log, t + HOUR))
        assertEquals(log.takeLast(1), WatchLog.prune(listOf(old, kept) + log, t + HOUR, max = 1))
    }

    /** The watch record is times and nothing else. */
    @Test
    fun theWatchFileHoldsTwoTimesPerStretch() {
        val t = at(20, 10)
        val log = listOf(Span(t, t + HOUR), Span(t + 3 * HOUR, t + 4 * HOUR))
        val text = WatchLog.encode(log)
        assertEquals(setOf("startMs", "endMs"), Regex("\"([A-Za-z]+)\":").findAll(text).map { it.groupValues[1] }.toSet())
        assertEquals(log, WatchLog.decode(text))
        assertEquals(emptyList(), WatchLog.decode("not json"))
        assertEquals(emptyList(), WatchLog.decode(""))
        // a file out of order or with overlaps is read as the stretches it means
        assertEquals(listOf(Span(1, 9)), WatchLog.decode("""[{"startMs":5,"endMs":9},{"startMs":1,"endMs":6}]"""))
    }
}
