package tools.apachi.gnssspoofdetector.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val SEC = 1_000_000_000L

/** Public reference points only (city centres); nothing from a recorded drive. */
private const val KYIV_LAT = 50.4501
private const val KYIV_LON = 30.5234
private const val LIMA_LAT = -12.0464
private const val LIMA_LON = -77.0428

class SpoofDetectorTest {
    private val t0 = 1_000 * SEC

    /** Only the named rules on. */
    private fun cfg(teleport: Boolean = false, decoy: Boolean = false, time: Boolean = false) =
        DetectorConfig(teleport = teleport, decoyZones = decoy, time = time)

    private fun fix(lat: Double, lon: Double, s: Double, acc: Double = 5.0, utcMs: Long? = null, speed: Double = Double.NaN) =
        Fix(lat, lon, acc, t0 + (s * 1e9).toLong(), utcMs, speed)

    /** [m] metres north of Kyiv's centre. */
    private fun north(m: Double) = KYIV_LAT + m / 111_195.0

    private fun at(s: Double) = t0 + (s * 1e9).toLong()

    @Test
    fun aSteadyDriveIsOkAndTheAnchorFollows() {
        val d = SpoofDetector(cfg(teleport = true, decoy = true, time = true))
        for (i in 0..60) d.onGnssFix(fix(north(30.0 * i), KYIV_LON, i.toDouble(), speed = 30.0))
        val v = d.verdict(at(60.5))
        assertEquals(GpsState.OK, v.state)
        assertEquals(north(30.0 * 60), assertNotNull(v.trusted).lat, 1e-9)
    }

    @Test
    fun aTeleportToLimaAlarmsAfterThreeSecondsAndClearsOnTheWayBack() {
        val d = SpoofDetector(cfg(teleport = true))
        for (i in 0..5) d.onGnssFix(fix(KYIV_LAT, KYIV_LON, i.toDouble()))
        d.onGnssFix(fix(LIMA_LAT, LIMA_LON, 6.0))
        assertEquals(GpsState.OK, d.verdict(at(6.1)).state, "one fix is not enough")
        d.onGnssFix(fix(LIMA_LAT, LIMA_LON, 7.0))
        d.onGnssFix(fix(LIMA_LAT, LIMA_LON, 8.0))
        assertEquals(GpsState.OK, d.verdict(at(8.1)).state, "2 s out of reach")
        d.onGnssFix(fix(LIMA_LAT, LIMA_LON, 9.0))
        val v = d.verdict(at(9.1))
        assertEquals(GpsState.SPOOFED, v.state)
        val r = assertIs<SpoofReason.Teleport>(v.reasons.single())
        assertTrue(r.jumpM > 11_000_000 && r.jumpM < 13_500_000, "Kyiv to Lima is about 12 000 km, got ${r.jumpM}")
        assertEquals(1.0, r.dtS, 1e-6, "from the last believed fix to the first one out of reach")
        assertEquals(KYIV_LAT, r.from.lat, 1e-9)
        assertEquals(LIMA_LAT, r.to.lat, 1e-9)
        assertEquals(KYIV_LAT, assertNotNull(v.trusted).lat, 1e-9, "the anchor stays where the GPS was last believed")
        // an hour in Lima is still out of reach
        for (i in 10..3600 step 10) d.onGnssFix(fix(LIMA_LAT, LIMA_LON, i.toDouble()))
        val later = d.verdict(at(3600.5))
        assertEquals(GpsState.SPOOFED, later.state)
        assertEquals(1.0, assertIs<SpoofReason.Teleport>(later.reasons.single()).dtS, 1e-6, "the jump's time does not grow")
        // the spoofing ends: the position is back near the anchor
        d.onGnssFix(fix(north(500.0), KYIV_LON, 3601.0))
        val back = d.verdict(at(3601.1))
        assertEquals(GpsState.OK, back.state)
        assertEquals(north(500.0), assertNotNull(back.trusted).lat, 1e-9)
    }

    @Test
    fun aOneFixOutlierIsNoAlarm() {
        val d = SpoofDetector(cfg(teleport = true))
        for (i in 0..5) d.onGnssFix(fix(KYIV_LAT, KYIV_LON, i.toDouble()))
        d.onGnssFix(fix(north(5_000.0), KYIV_LON, 6.0))
        for (i in 7..15) {
            d.onGnssFix(fix(KYIV_LAT, KYIV_LON, i.toDouble()))
            assertEquals(GpsState.OK, d.verdict(at(i + 0.1)).state)
        }
    }

    @Test
    fun aJumpWithinTheAccuraciesOrUnder300mIsNoTeleport() {
        val d = SpoofDetector(cfg(teleport = true))
        d.onGnssFix(fix(KYIV_LAT, KYIV_LON, 0.0, acc = 200.0))
        // 450 m in 1 s, but both fixes claim 200 m: 50 m beyond them
        for (i in 1..10) d.onGnssFix(fix(north(450.0), KYIV_LON, i.toDouble(), acc = 200.0))
        assertEquals(GpsState.OK, d.verdict(at(10.1)).state)
        val e = SpoofDetector(cfg(teleport = true))
        e.onGnssFix(fix(KYIV_LAT, KYIV_LON, 0.0))
        // 250 m in 1 s: faster than 100 m/s but under the 300 m floor
        e.onGnssFix(fix(north(250.0), KYIV_LON, 1.0))
        assertEquals(north(250.0), assertNotNull(e.trusted).lat, 1e-9)
    }

    @Test
    fun aPhoneAtAnAirlinersWindowIsNoTeleport() {
        val d = SpoofDetector(cfg(teleport = true))
        // 250 m/s with fixes 2 s apart: 500 m steps, which the receiver's own speed explains
        for (i in 0..60) {
            d.onGnssFix(fix(north(500.0 * i), KYIV_LON, 2.0 * i, speed = 250.0))
            assertEquals(GpsState.OK, d.verdict(at(2.0 * i + 0.1)).state)
        }
        // a reported speed is believed up to 400 m/s only: 10 km/s does not excuse a teleport
        val e = SpoofDetector(cfg(teleport = true))
        e.onGnssFix(fix(KYIV_LAT, KYIV_LON, 0.0, speed = 10_000.0))
        for (i in 1..5) e.onGnssFix(fix(LIMA_LAT, LIMA_LON, i.toDouble(), speed = 10_000.0))
        assertEquals(GpsState.SPOOFED, e.verdict(at(5.1)).state)
    }

    @Test
    fun afterALongGapAnAirlinerIsAllowedButNotMore() {
        val d = SpoofDetector(cfg(teleport = true))
        d.onGnssFix(fix(KYIV_LAT, KYIV_LON, 0.0))
        // three hours later 1 500 km north: 139 m/s on average
        val farNorth = north(1_500_000.0)
        d.onGnssFix(fix(farNorth, KYIV_LON, 3 * 3600.0))
        assertEquals(farNorth, assertNotNull(d.trusted).lat, 1e-9)
        // ten minutes later in Lima: no aircraft does that
        val t = 3 * 3600.0 + 600.0
        d.onGnssFix(fix(LIMA_LAT, LIMA_LON, t))
        d.onGnssFix(fix(LIMA_LAT, LIMA_LON, t + 5.0))
        assertEquals(GpsState.SPOOFED, d.verdict(at(t + 5.1)).state)
    }

    @Test
    fun aFirstFixInLimaIsADecoy() {
        val d = SpoofDetector(cfg(teleport = true, decoy = true))
        d.onGnssFix(fix(LIMA_LAT, LIMA_LON, 0.0))
        val v = d.verdict(at(0.1))
        assertEquals(GpsState.SPOOFED, v.state)
        assertEquals("lima", assertIs<SpoofReason.InDecoyZone>(v.reasons.single()).zone.id)
        assertNull(d.trusted, "a decoy position never becomes the anchor")
        // the spoofing ends: the real position is no teleport, there is no anchor in Lima to jump from
        d.onGnssFix(fix(KYIV_LAT, KYIV_LON, 1.0))
        assertEquals(GpsState.OK, d.verdict(at(1.1)).state)
        assertEquals(KYIV_LAT, assertNotNull(d.trusted).lat, 1e-9)
        // 140 km from the centre is inside the zone, 160 km is not
        val edge = SpoofDetector(cfg(decoy = true))
        edge.onGnssFix(fix(LIMA_LAT + 140_000.0 / 111_195.0, LIMA_LON, 0.0))
        assertEquals(GpsState.SPOOFED, edge.verdict(at(0.1)).state)
        edge.onGnssFix(fix(LIMA_LAT + 160_000.0 / 111_195.0, LIMA_LON, 1.0))
        assertEquals(GpsState.OK, edge.verdict(at(1.1)).state)
    }

    @Test
    fun theReceiversTimeJumpingOrBeingOffThePhoneClockAlarms() {
        val wall0 = 1_800_000_000_000L
        val d = SpoofDetector(cfg(time = true))
        for (i in 0..5) d.onGnssFix(fix(KYIV_LAT, KYIV_LON, i.toDouble(), utcMs = wall0 + i * 1000L), wallMs = wall0 + i * 1000L)
        assertEquals(GpsState.OK, d.verdict(at(5.1)).state)
        // the receiver's time jumps an hour ahead; the phone's clock is unknown here
        d.onGnssFix(fix(KYIV_LAT, KYIV_LON, 6.0, utcMs = wall0 + 6_000L + 3_600_000L))
        assertEquals(GpsState.OK, d.verdict(at(6.1)).state, "one fix")
        d.onGnssFix(fix(KYIV_LAT, KYIV_LON, 7.0, utcMs = wall0 + 7_000L + 3_600_000L))
        val v = d.verdict(at(7.1))
        assertEquals(GpsState.SPOOFED, v.state)
        assertEquals(3600.0, assertIs<SpoofReason.TimeJump>(v.reasons.single()).jumpS, 1e-6)
        // it comes back
        d.onGnssFix(fix(KYIV_LAT, KYIV_LON, 8.0, utcMs = wall0 + 8_000L))
        assertEquals(GpsState.OK, d.verdict(at(8.1)).state)
        // a leap of 20 s is within the tolerance
        d.onGnssFix(fix(KYIV_LAT, KYIV_LON, 9.0, utcMs = wall0 + 9_000L + 20_000L))
        d.onGnssFix(fix(KYIV_LAT, KYIV_LON, 10.0, utcMs = wall0 + 10_000L + 20_000L))
        assertEquals(GpsState.OK, d.verdict(at(10.1)).state)

        // the first fix already carries a time two hours behind the phone's clock
        val e = SpoofDetector(cfg(time = true))
        e.onGnssFix(fix(KYIV_LAT, KYIV_LON, 0.0, utcMs = wall0 - 7_200_000L), wallMs = wall0)
        val w = e.verdict(at(0.1))
        assertEquals(GpsState.SPOOFED, w.state)
        assertEquals(-7200.0, assertIs<SpoofReason.ClockOffset>(w.reasons.single()).offsetS, 1e-6)
        // 5 min off is tolerated
        val f = SpoofDetector(cfg(time = true))
        f.onGnssFix(fix(KYIV_LAT, KYIV_LON, 0.0, utcMs = wall0 + 300_000L), wallMs = wall0)
        assertEquals(GpsState.OK, f.verdict(at(0.1)).state)
    }

    @Test
    fun anOldReceiversWeekRolloverIsNotSpoofing() {
        val wall0 = 1_800_000_000_000L
        val eraMs = (SpoofDetector.GPS_ERA_S * 1000).toLong()
        // one GPS era (1024 weeks, 19.6 years) behind, with a few seconds of ordinary offset on top
        val d = SpoofDetector(cfg(time = true))
        for (i in 0..5) {
            d.onGnssFix(fix(KYIV_LAT, KYIV_LON, i.toDouble(), utcMs = wall0 - eraMs + 2_000L + i * 1000L), wallMs = wall0 + i * 1000L)
        }
        assertEquals(GpsState.OK, d.verdict(at(5.1)).state)
        assertTrue(SpoofDetector.isWeekRollover(-SpoofDetector.GPS_ERA_S))
        assertTrue(SpoofDetector.isWeekRollover(-2 * SpoofDetector.GPS_ERA_S + 1_800.0))
        assertFalse(SpoofDetector.isWeekRollover(SpoofDetector.GPS_ERA_S), "ahead by an era is no rollover")
        assertFalse(SpoofDetector.isWeekRollover(-SpoofDetector.GPS_ERA_S + 86_400.0), "a day beside the era")
        assertFalse(SpoofDetector.isWeekRollover(-7_200.0))
    }

    @Test
    fun trustCurrentMovesTheAnchorAndSilencesStandingReasons() {
        val d = SpoofDetector(cfg(teleport = true, decoy = true))
        for (i in 0..3) d.onGnssFix(fix(KYIV_LAT, KYIV_LON, i.toDouble()))
        for (i in 4..10) d.onGnssFix(fix(LIMA_LAT, LIMA_LON, i.toDouble()))
        assertEquals(listOf("teleport", "decoy_zone"), d.verdict(at(10.1)).reasons.map { it.code })
        d.trustCurrent()
        assertEquals(GpsState.OK, d.verdict(at(10.2)).state)
        assertEquals(LIMA_LAT, assertNotNull(d.trusted).lat, 1e-9)
        // it stays quiet in the zone, and the anchor follows
        for (i in 11..20) d.onGnssFix(fix(LIMA_LAT + 0.0001 * (i - 10), LIMA_LON, i.toDouble()))
        assertEquals(GpsState.OK, d.verdict(at(20.1)).state)
        assertEquals(LIMA_LAT + 0.001, assertNotNull(d.trusted).lat, 1e-9)
        // out of the zone and in again: the silence is over
        val outside = LIMA_LAT + 200_000.0 / 111_195.0
        for (i in 21..2000 step 10) d.onGnssFix(fix(outside, LIMA_LON, i.toDouble()))
        assertEquals(GpsState.OK, d.verdict(at(1991.1)).state, "200 km in half an hour is a drive")
        d.onGnssFix(fix(LIMA_LAT, LIMA_LON, 4000.0))
        assertEquals(listOf("decoy_zone"), d.verdict(at(4000.1)).reasons.map { it.code })
    }

    @Test
    fun noFixMockedAndTheHoldWhenFixesStopWhileSpoofed() {
        val d = SpoofDetector(cfg(teleport = true, decoy = true))
        assertEquals(GpsState.NO_FIX, d.verdict(at(0.0)).state)
        d.onMockFix(at(1.0))
        assertEquals(GpsState.MOCKED, d.verdict(at(2.0)).state)
        assertEquals(GpsState.NO_FIX, d.verdict(at(30.0)).state, "the mock fix is stale too")
        d.onGnssFix(fix(KYIV_LAT, KYIV_LON, 31.0))
        d.onMockFix(at(31.5))
        assertEquals(GpsState.OK, d.verdict(at(32.0)).state, "a real fix (NMEA under the mock) wins over the mock")
        assertEquals(GpsState.NO_FIX, d.verdict(at(31.0 + 16.0 + 16.0)).state)
        // spoofed, then the fixes stop: SPOOFED for a minute, then no fix
        d.onGnssFix(fix(LIMA_LAT, LIMA_LON, 100.0))
        assertEquals(GpsState.SPOOFED, d.verdict(at(101.0)).state)
        assertEquals(GpsState.SPOOFED, d.verdict(at(159.0)).state)
        assertEquals(GpsState.NO_FIX, d.verdict(at(161.0)).state)
        // invalid and out-of-order fixes are dropped
        d.onGnssFix(fix(0.0, 0.0, 200.0))
        d.onGnssFix(fix(Double.NaN, 10.0, 201.0))
        d.onGnssFix(fix(KYIV_LAT, KYIV_LON, 50.0))
        assertEquals(LIMA_LAT, assertNotNull(d.verdict(at(202.0)).fix).lat, 1e-9)
    }

    @Test
    fun switchingARuleOffDropsItsReason() {
        val d = SpoofDetector(cfg(teleport = true, decoy = true))
        for (i in 0..3) d.onGnssFix(fix(KYIV_LAT, KYIV_LON, i.toDouble()))
        for (i in 4..10) d.onGnssFix(fix(LIMA_LAT, LIMA_LON, i.toDouble()))
        assertEquals(2, d.verdict(at(10.1)).reasons.size)
        d.configure(cfg(teleport = true))
        assertEquals(listOf("teleport"), d.verdict(at(10.2)).reasons.map { it.code })
        d.configure(cfg())
        assertEquals(GpsState.OK, d.verdict(at(10.3)).state)
    }
}
