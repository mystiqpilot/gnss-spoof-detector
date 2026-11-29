package tools.apachi.gnssspoofdetector.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A position fix as the detector takes it. [atNs] is the moment the fix describes on one monotonic clock
 * (on Android the fix's `elapsedRealtimeNanos`), [utcMs] the receiver's own UTC time for it (null when the
 * source has none, as an NMEA position), [speedMps] the speed the receiver reports (NaN when it gives none).
 */
data class Fix(
    val lat: Double,
    val lon: Double,
    val accuracyM: Double,
    val atNs: Long,
    val utcMs: Long? = null,
    val speedMps: Double = Double.NaN,
)

/** An area spoofers are known to send receivers to: a fix inside it counts as spoofed. */
data class DecoyZone(val id: String, val lat: Double, val lon: Double, val radiusKm: Double)

object DecoyZones {
    /** Lima, Peru: where receivers in Eastern Europe are commonly teleported to. Centre = the city centre, a public point. */
    val LIMA = DecoyZone("lima", -12.05, -77.04, 150.0)

    val KNOWN: List<DecoyZone> = listOf(LIMA)
}

/** Why the GPS is taken as spoofed. [code] is stable: it is stored in the history. */
sealed interface SpoofReason {
    val code: String

    /**
     * The position ([to], the latest fix) is farther from the last believed one ([from]) than anything could have
     * travelled: [jumpM], and the jump took [dtS] (from [from] to the first fix out of reach), which needs
     * [speedMps] (on the distance less both accuracies).
     */
    data class Teleport(
        val jumpM: Double,
        val dtS: Double,
        val speedMps: Double,
        val from: Fix,
        val to: Fix,
    ) : SpoofReason {
        override val code get() = CODE

        companion object {
            const val CODE = "teleport"
        }
    }

    /** The position is inside [zone]. */
    data class InDecoyZone(val zone: DecoyZone) : SpoofReason {
        override val code get() = CODE

        companion object {
            const val CODE = "decoy_zone"
        }
    }

    /** The receiver's time moved by [jumpS] against the phone's monotonic clock since the last believed fix. */
    data class TimeJump(val jumpS: Double) : SpoofReason {
        override val code get() = CODE

        companion object {
            const val CODE = "time_jump"
        }
    }

    /** The receiver's time is [offsetS] away from the phone's clock (positive = the receiver is ahead). */
    data class ClockOffset(val offsetS: Double) : SpoofReason {
        override val code get() = CODE

        companion object {
            const val CODE = "clock_offset"
        }
    }
}

enum class GpsState {
    /** A fresh fix and no rule objects. */
    OK,

    /** One or more rules object; [Verdict.reasons] says which. */
    SPOOFED,

    /** No fresh fix. */
    NO_FIX,

    /** The only fresh fixes come from another app's mock location: the real receiver is not visible. */
    MOCKED,
}

data class Verdict(
    val state: GpsState,
    /** Non-empty only for [GpsState.SPOOFED]; the most telling first. */
    val reasons: List<SpoofReason> = emptyList(),
    /** The latest real fix, however old; null before the first. */
    val fix: Fix? = null,
    /** The last fix taken while nothing looked wrong. */
    val trusted: Fix? = null,
)

/** Rule switches and thresholds of [SpoofDetector]. */
data class DetectorConfig(
    val teleport: Boolean = true,
    val decoyZones: Boolean = true,
    val time: Boolean = true,

    /** Teleport: nothing the phone rides in is faster than this over a short gap, m/s (360 km/h). */
    val jumpSpeedMps: Double = 100.0,
    /** Teleport: after a gap longer than this an airliner may have carried the phone, s. */
    val longGapS: Double = 600.0,
    /** Teleport: the airliner's speed, counted from [longGapS] on, m/s. */
    val longGapSpeedMps: Double = 300.0,
    /** Teleport: whatever speed the receiver itself reports, no more than this is believed, m/s. */
    val maxSpeedMps: Double = 400.0,
    /** Teleport: a jump shorter than this (less both accuracies) is a glitch, not a teleport, m. */
    val jumpMinM: Double = 300.0,
    /** Teleport: the position must stay out of reach this long, on two fixes or more, s. */
    val jumpSustainS: Double = 3.0,

    /** Time: a change of the receiver's time against the monotonic clock beyond this is a jump, s. */
    val timeJumpS: Double = 30.0,
    /** Time: the receiver's time may differ from the phone's clock by this much, s. */
    val clockOffsetS: Double = 600.0,

    /** A fix older than this is no fix, s. */
    val staleS: Double = 15.0,
    /** When the fixes stop while spoofed, the verdict stays SPOOFED this long (jamming and spoofing alternate), s. */
    val holdS: Double = 60.0,
    /** A GPS accuracy claimed above this counts as this much, m. */
    val maxAccuracyM: Double = 300.0,
)

/**
 * Decides whether the phone's GPS is being spoofed, from the receiver's fixes and the phone's own clocks alone:
 * no network position, no mobile network, no internet. Plain JVM, no clock of its own: every fix carries its
 * time on one monotonic clock and [verdict] takes "now" on the same clock. Nothing here is ever written to
 * disk: positions live in memory only, for as long as the object does. Methods are synchronized (the location
 * callbacks and the ticker may run on different threads); feed the fixes in time order.
 *
 * Everything is measured against the anchor: the last fix taken while no rule had anything to say.
 *
 *  - Teleport (from Star Nav's `GpsTrust` rule 2): the fix lies farther from the anchor than the phone could
 *    have travelled since, at 100 m/s (or 1.5 × the speed the receiver itself reports, so a phone at an
 *    airliner's window is no teleport), and from 10 minutes on at an airliner's 300 m/s. The distance counts
 *    less both accuracies and must exceed 300 m, and the fix must stay out of reach for 3 s on two fixes: a
 *    one-fix outlier is no alarm. It holds until the position is back within reach of the anchor, which a
 *    spoofed position 12 000 km away is not for 11 hours.
 *  - Decoy zone: the fix is inside a known decoy area (Lima). This catches a run whose very first fix is
 *    already the decoy, when there is no anchor to jump from.
 *  - Time: the receiver's UTC moved by more than 30 s against the monotonic clock since the anchor (on two
 *    fixes), or is more than 10 min off the phone's clock. An offset of whole 1024-week GPS eras is an old
 *    receiver's week-number rollover, not spoofing, and is let through.
 *
 * While any rule objects, or is still timing its objection, the anchor stays where it is. [trustCurrent] is the
 * user's "the GPS is right now": the anchor moves to the latest fix and the standing reasons are silenced
 * until their conditions end.
 */
class SpoofDetector(
    cfg: DetectorConfig = DetectorConfig(),
    private val zones: List<DecoyZone> = DecoyZones.KNOWN,
) {
    private var cfg = cfg

    private var anchor: Fix? = null

    /** The receiver's UTC minus the monotonic clock at the anchor, ms; null when the anchor has no UTC. */
    private var timeRefMs: Double? = null
    private var latest: Fix? = null
    private var mockAtNs: Long? = null

    private var teleportSinceNs: Long? = null
    private var teleportCount = 0
    private var teleport: SpoofReason.Teleport? = null

    private var decoy: SpoofReason.InDecoyZone? = null

    private var timePending = false
    private var timeJumpCount = 0
    private var timeJump: SpoofReason.TimeJump? = null
    private var clockOffset: SpoofReason.ClockOffset? = null

    /** Codes of the reasons the user declared false; each stays silent until its condition ends. */
    private val silenced = HashSet<String>()

    /** The last fix taken while nothing looked wrong; null before the first. */
    @get:Synchronized
    val trusted: Fix? get() = anchor

    @Synchronized
    fun configure(cfg: DetectorConfig) {
        this.cfg = cfg
        if (!cfg.teleport) clearTeleport()
        if (!cfg.decoyZones) decoy = null
        if (!cfg.time) {
            timePending = false
            timeJumpCount = 0
            timeJump = null
            clockOffset = null
        }
    }

    /**
     * A real fix of the phone's receiver. [wallMs] is the phone's clock (ms since the epoch) at the moment the
     * fix describes; null skips the comparison with it.
     */
    @Synchronized
    fun onGnssFix(raw: Fix, wallMs: Long? = null) {
        if (!valid(raw.lat, raw.lon)) return
        latest?.let { if (raw.atNs <= it.atNs) return }
        val f = raw.copy(accuracyM = accuracy(raw.accuracyM, cfg.maxAccuracyM))
        latest = f

        decoy = if (cfg.decoyZones) decoyOf(f) else null
        checkTime(f, wallMs)
        val outOfReach = checkTeleport(f)

        if (decoy == null) silenced -= SpoofReason.InDecoyZone.CODE
        if (clockOffset == null) silenced -= SpoofReason.ClockOffset.CODE

        val suspicious = outOfReach || timePending ||
            (decoy != null && SpoofReason.InDecoyZone.CODE !in silenced) ||
            (clockOffset != null && SpoofReason.ClockOffset.CODE !in silenced)
        if (!suspicious) setAnchor(f)
    }

    /** A fix of the `gps` provider that another app's mock location made, at [atNs]: it says nothing about the receiver. */
    @Synchronized
    fun onMockFix(atNs: Long) {
        mockAtNs = atNs
    }

    /**
     * The user says the GPS is right now: the latest fix becomes the anchor, the teleport and the time jump are
     * dropped, and the other standing reasons stay silent until their conditions end.
     */
    @Synchronized
    fun trustCurrent() {
        val f = latest ?: return
        clearTeleport()
        timePending = false
        timeJumpCount = 0
        timeJump = null
        if (decoy != null) silenced += SpoofReason.InDecoyZone.CODE
        if (clockOffset != null) silenced += SpoofReason.ClockOffset.CODE
        setAnchor(f)
    }

    @Synchronized
    fun verdict(nowNs: Long): Verdict {
        val f = latest
        val ageS = if (f == null) Double.MAX_VALUE else (nowNs - f.atNs) / 1e9
        if (f != null && ageS <= cfg.holdS) {
            val reasons = ArrayList<SpoofReason>(4)
            teleport?.let { reasons += it }
            decoy?.let { if (it.code !in silenced) reasons += it }
            timeJump?.let { reasons += it }
            clockOffset?.let { if (it.code !in silenced) reasons += it }
            if (reasons.isNotEmpty()) return Verdict(GpsState.SPOOFED, reasons, f, anchor)
        }
        if (ageS <= cfg.staleS) return Verdict(GpsState.OK, fix = f, trusted = anchor)
        val m = mockAtNs
        if (m != null && (nowNs - m) / 1e9 <= cfg.staleS) return Verdict(GpsState.MOCKED, fix = f, trusted = anchor)
        return Verdict(GpsState.NO_FIX, fix = f, trusted = anchor)
    }

    private fun setAnchor(f: Fix) {
        anchor = f
        timeRefMs = f.utcMs?.let { it - f.atNs / 1e6 }
    }

    private fun clearTeleport() {
        teleportSinceNs = null
        teleportCount = 0
        teleport = null
    }

    /** True while the fix is out of reach of the anchor (timing or established). */
    private fun checkTeleport(f: Fix): Boolean {
        val a = anchor
        if (!cfg.teleport || a == null) {
            clearTeleport()
            return false
        }
        val distM = Geo.distanceM(a.lat, a.lon, f.lat, f.lon)
        // A re-acquisition moves the fix within its own error: only what lies beyond both accuracies is a jump.
        val netM = max(distM - a.accuracyM - f.accuracyM, 0.0)
        val dtS = max((f.atNs - a.atNs) / 1e9, MIN_DT_S)
        val reported = max(speed(a), speed(f))
        val allowed = min(max(cfg.jumpSpeedMps, 1.5 * reported), max(cfg.maxSpeedMps, cfg.jumpSpeedMps))
        val reachM = max(allowed * dtS, cfg.longGapSpeedMps * (dtS - cfg.longGapS))
        if (netM <= reachM || netM < cfg.jumpMinM) {
            clearTeleport()
            return false
        }
        val since = teleportSinceNs ?: f.atNs.also { teleportSinceNs = it }
        teleportCount++
        if (teleport != null || (teleportCount >= 2 && (f.atNs - since) / 1e9 >= cfg.jumpSustainS)) {
            // The jump took the time up to the first fix out of reach, however long the position stays there.
            val jumpS = max((since - a.atNs) / 1e9, MIN_DT_S)
            teleport = SpoofReason.Teleport(distM, jumpS, netM / jumpS, a, f)
        }
        return true
    }

    private fun decoyOf(f: Fix): SpoofReason.InDecoyZone? =
        zones.firstOrNull { Geo.distanceM(it.lat, it.lon, f.lat, f.lon) <= it.radiusKm * 1000.0 }
            ?.let { SpoofReason.InDecoyZone(it) }

    private fun checkTime(f: Fix, wallMs: Long?) {
        clockOffset = null
        val utc = f.utcMs
        if (!cfg.time || utc == null) {
            timePending = false
            timeJumpCount = 0
            timeJump = null
            return
        }
        if (wallMs != null) {
            val offS = (utc - wallMs) / 1000.0
            if (abs(offS) > cfg.clockOffsetS && !isWeekRollover(offS)) clockOffset = SpoofReason.ClockOffset(offS)
        }
        val ref = timeRefMs
        val cur = utc - f.atNs / 1e6
        if (ref != null && abs(cur - ref) > cfg.timeJumpS * 1000.0) {
            timePending = true
            timeJumpCount++
            if (timeJumpCount >= 2) timeJump = SpoofReason.TimeJump((cur - ref) / 1000.0)
        } else {
            timePending = false
            timeJumpCount = 0
            timeJump = null
        }
    }

    private fun speed(f: Fix): Double = if (f.speedMps.isFinite() && f.speedMps > 0) f.speedMps else 0.0

    private fun accuracy(m: Double, cap: Double): Double = if (m.isFinite() && m > 0) min(m, cap) else 0.0

    private fun valid(lat: Double, lon: Double): Boolean =
        lat.isFinite() && lon.isFinite() && abs(lat) <= 90 && abs(lon) <= 180 && !(lat == 0.0 && lon == 0.0)

    companion object {
        /** Fixes closer in time than this are judged as if they were this far apart, s. */
        private const val MIN_DT_S = 0.5

        /** One GPS week-number era: 1024 weeks, s. */
        const val GPS_ERA_S = 1024.0 * 7 * 86_400

        /**
         * True when the receiver's time is behind the phone's clock by one to three whole GPS eras, give or take
         * an hour: a receiver that decodes the 10-bit week number without the era (the 2019 rollover).
         */
        fun isWeekRollover(offsetS: Double): Boolean =
            (1..3).any { abs(offsetS + it * GPS_ERA_S) <= 3_600.0 }
    }
}
