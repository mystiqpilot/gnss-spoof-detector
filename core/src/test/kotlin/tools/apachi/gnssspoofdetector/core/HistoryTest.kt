package tools.apachi.gnssspoofdetector.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val SEC = 1_000_000_000L

class HistoryTest {
    private val wall0 = 1_800_000_000_000L
    private val kyiv = Fix(50.4501, 30.5234, 5.0, 0)
    private val lima = Fix(-12.0464, -77.0428, 5.0, 4 * SEC)
    private val teleport = SpoofReason.Teleport(12_400_000.0, 1.0, 12_400_000.0, kyiv, lima)
    private val decoy = SpoofReason.InDecoyZone(DecoyZones.LIMA)
    private val ok = Verdict(GpsState.OK, fix = kyiv, trusted = kyiv)

    private fun spoofed(vararg r: SpoofReason) = Verdict(GpsState.SPOOFED, r.toList(), lima, kyiv)

    @Test
    fun oneEventFromTheFirstSpoofedVerdictUntil20sAfterTheLast() {
        val t = EventTracker()
        assertNull(t.update(ok, 0, wall0))
        val started = assertIs<EventTracker.Change.Started>(t.update(spoofed(teleport), 4 * SEC, wall0 + 4_000))
        val e = started.event
        assertEquals(wall0 + 4_000, e.startMs)
        assertEquals(listOf("teleport"), e.reasons)
        assertEquals(12_400.0, assertNotNull(e.jumpKm), 1e-6)
        assertEquals(1.0, assertNotNull(e.jumpS), 1e-6)
        assertNull(e.endMs)
        // the same verdict again changes nothing
        assertNull(t.update(spoofed(teleport), 5 * SEC, wall0 + 5_000))
        // a second rule joins
        val updated = assertIs<EventTracker.Change.Updated>(t.update(spoofed(teleport, decoy), 6 * SEC, wall0 + 6_000))
        assertEquals(listOf("teleport", "decoy_zone"), updated.event.reasons)
        assertEquals("lima", updated.event.zone)
        // every 30 s the open event is touched, so a killed process leaves a usable end time
        assertNull(t.update(spoofed(teleport, decoy), 30 * SEC, wall0 + 30_000))
        val touched = assertIs<EventTracker.Change.Updated>(t.update(spoofed(teleport, decoy), 37 * SEC, wall0 + 37_000))
        assertEquals(wall0 + 37_000, touched.event.lastSeenMs)
        // a short pause (no fix while jammed) does not end it
        assertNull(t.update(Verdict(GpsState.NO_FIX), 40 * SEC, wall0 + 40_000))
        assertNull(t.update(Verdict(GpsState.NO_FIX), 55 * SEC, wall0 + 55_000))
        assertNull(t.update(spoofed(decoy), 56 * SEC, wall0 + 56_000))
        // 20 s of something else ends it, at the moment the spoofing stopped
        assertNull(t.update(ok, 60 * SEC, wall0 + 60_000))
        assertNull(t.update(ok, 79 * SEC, wall0 + 79_000))
        val ended = assertIs<EventTracker.Change.Ended>(t.update(ok, 81 * SEC, wall0 + 81_000))
        assertEquals(wall0 + 60_000, ended.event.endMs)
        assertEquals(e.id, ended.event.id)
        assertNull(t.open)
        assertNull(t.update(ok, 82 * SEC, wall0 + 82_000))
    }

    @Test
    fun acknowledgeDismissAndStop() {
        val t = EventTracker()
        assertNull(t.acknowledge(wall0))
        assertNull(t.dismissAsFalse(wall0))
        t.update(spoofed(decoy), 0, wall0)
        val ack = assertIs<EventTracker.Change.Updated>(t.acknowledge(wall0 + 3_000))
        assertEquals(wall0 + 3_000, ack.event.acknowledgedMs)
        assertNull(t.acknowledge(wall0 + 4_000), "once")
        val dismissed = assertIs<EventTracker.Change.Ended>(t.dismissAsFalse(wall0 + 5_000))
        assertTrue(dismissed.event.falseAlarm)
        assertEquals(wall0 + 5_000, dismissed.event.endMs)
        assertEquals(wall0 + 3_000, dismissed.event.acknowledgedMs)
        assertNull(t.open)

        t.update(spoofed(decoy), 10 * SEC, wall0 + 10_000)
        val stopped = assertIs<EventTracker.Change.Ended>(t.stop(wall0 + 12_000))
        assertEquals(wall0 + 12_000, stopped.event.endMs)
        assertNull(t.stop(wall0 + 13_000))
    }

    @Test
    fun theTimeShiftIsKeptOnce() {
        val t = EventTracker()
        val first = assertIs<EventTracker.Change.Started>(t.update(spoofed(SpoofReason.TimeJump(3600.0)), 0, wall0))
        assertEquals(3600.0, assertNotNull(first.event.timeShiftS), 1e-9)
        val more = assertIs<EventTracker.Change.Updated>(t.update(spoofed(SpoofReason.TimeJump(3600.0), SpoofReason.ClockOffset(3605.0)), SEC, wall0 + 1_000))
        assertEquals(3600.0, assertNotNull(more.event.timeShiftS), 1e-9)
        assertEquals(listOf("time_jump", "clock_offset"), more.event.reasons)
    }

    @Test
    fun theJumpIsKeptNoMoreExactThanTheScreenShowsIt() {
        val far = EventTracker().update(spoofed(SpoofReason.Teleport(12_277_957.2, 1.0117, 12_000_000.0, kyiv, lima)), 0, wall0)
        assertEquals(12_278.0, assertIs<EventTracker.Change.Started>(far).event.jumpKm)
        assertEquals(1.0, far.event.jumpS)
        val near = EventTracker().update(spoofed(SpoofReason.Teleport(3_449.0, 4.26, 800.0, kyiv, lima)), 0, wall0)
        assertEquals(3.4, assertIs<EventTracker.Change.Started>(near).event.jumpKm)
        assertEquals(4.3, near.event.jumpS)
        assertEquals(0.3, coarseKm(0.349))
        assertEquals(10.0, coarseKm(9.96))
    }

    /** The rule of the app: a position, real or reported, never reaches the phone's storage. */
    @Test
    fun noPositionEverReachesTheHistoryFile() {
        val t = EventTracker()
        val events = ArrayList<SpoofEvent>()
        fun keep(c: EventTracker.Change?) {
            if (c != null) events.apply { removeAll { it.id == c.event.id } }.add(c.event)
        }
        keep(t.update(spoofed(teleport, decoy, SpoofReason.TimeJump(12.5), SpoofReason.ClockOffset(-40.0)), 4 * SEC, wall0))
        keep(t.acknowledge(wall0 + 1_000))
        keep(t.update(spoofed(teleport), 40 * SEC, wall0 + 36_000))
        keep(t.update(ok, 50 * SEC, wall0 + 46_000))
        keep(t.update(ok, 80 * SEC, wall0 + 76_000))
        assertNotNull(events.single().endMs)
        val text = History.encode(events)
        // every key the file may hold; a new one must be thought about here
        val keys = Regex("\"([A-Za-z]+)\":").findAll(text).map { it.groupValues[1] }.toSet()
        assertEquals(
            setOf("id", "startMs", "endMs", "lastSeenMs", "reasons", "jumpKm", "jumpS", "zone", "timeShiftS", "acknowledgedMs"),
            keys,
        )
        for (key in keys) assertFalse(key.contains("lat", ignoreCase = true) || key.contains("lon", ignoreCase = true), key)
        // and none of the coordinates of the fixes that made the event, in any spelling of their digits
        for (digits in listOf("50.45", "30.52", "12.04", "77.04", "5045", "3052", "1204", "7704")) {
            assertFalse(text.contains(digits), "the history holds $digits: $text")
        }
    }

    @Test
    fun theHistoryFileRoundTripsAndSurvivesDamage() {
        val a = SpoofEvent(id = 1, startMs = wall0, endMs = wall0 + 60_000, reasons = listOf("teleport"), jumpKm = 12_400.0, jumpS = 1.0)
        val b = SpoofEvent(id = 2, startMs = wall0 + 100_000, lastSeenMs = wall0 + 130_000, reasons = listOf("decoy_zone"), zone = "lima")
        val text = History.encode(listOf(b, a))
        assertEquals(listOf(b, a), History.decode(text))
        assertEquals(emptyList(), History.decode("not json"))
        assertEquals(emptyList(), History.decode(""))
        // a field this version does not know is skipped
        assertEquals(listOf(a), History.decode(History.encode(listOf(a)).replace("\"id\":1", "\"id\":1,\"later\":true")))
        // an event a killed process left open ends where it was last seen
        val closed = History.closeOrphans(listOf(b, a))
        assertEquals(wall0 + 130_000, closed[0].endMs)
        assertEquals(a, closed[1])
        // upsert: replace by id, or put in front; the oldest fall off
        assertEquals(listOf(b.copy(zone = "x"), a), History.upsert(listOf(b, a), b.copy(zone = "x")))
        val c = SpoofEvent(id = 3, startMs = wall0 + 200_000)
        assertEquals(listOf(c, b, a), History.upsert(listOf(b, a), c))
        assertEquals(listOf(c, b), History.upsert(listOf(b, a), c, max = 2))
    }
}
