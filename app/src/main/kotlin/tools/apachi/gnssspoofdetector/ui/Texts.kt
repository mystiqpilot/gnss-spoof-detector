package tools.apachi.gnssspoofdetector.ui

import android.content.res.Resources
import tools.apachi.gnssspoofdetector.R
import tools.apachi.gnssspoofdetector.core.SpoofEvent
import tools.apachi.gnssspoofdetector.core.SpoofReason
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** Numbers and reasons in words. Numbers are formatted with [Locale.ROOT] and passed to the resources as text. */
object Texts {
    /** Thousands are set apart with a no-break space: a comma would read as a decimal comma in Ukrainian. */
    private fun grouped(n: Long): String = String.format(Locale.ROOT, "%,d", n).replace(',', ' ')

    /** A distance in metres as "850 m", "3.4 km" or "12 400 km". */
    fun distance(res: Resources, m: Double): String = when {
        !m.isFinite() -> "?"
        m < 1_000 -> res.getString(R.string.dist_m, grouped(m.roundToLong()))
        m < 10_000 -> res.getString(R.string.dist_km, String.format(Locale.ROOT, "%.1f", m / 1000.0))
        else -> res.getString(R.string.dist_km, grouped((m / 1000.0).roundToLong()))
    }

    /** A duration as "4 s", "3 min 20 s" or "2 h 05 min". */
    fun duration(res: Resources, seconds: Double): String {
        val s = abs(seconds).roundToLong()
        return when {
            s < 60 -> res.getString(R.string.unit_s, s.toString())
            s < 3600 -> res.getString(R.string.unit_min_s, (s / 60).toString(), (s % 60).toString())
            else -> res.getString(R.string.unit_h_min, grouped(s / 3600), String.format(Locale.ROOT, "%02d", (s % 3600) / 60))
        }
    }

    /** A share as "38 %", the number and the sign kept together by a no-break space; under one percent, but not nothing, "<1 %". */
    fun percent(share: Double): String = when {
        share <= 0.0 -> "0\u00A0%"
        share < 0.01 -> "<1\u00A0%"
        else -> (share * 100).roundToLong().toString() + "\u00A0%"
    }

    /** A quarter-hour slot of the day as the time it starts: slot 86 is "21:30". */
    fun slotTime(slot: Int, minutesPerSlot: Int): String {
        val minutes = slot * minutesPerSlot
        return String.format(Locale.ROOT, "%02d:%02d", minutes / 60 % 24, minutes % 60)
    }

    fun latLon(lat: Double, lon: Double): String = String.format(Locale.ROOT, "%.5f, %.5f", lat, lon)

    fun zoneName(res: Resources, id: String): String = when (id) {
        "lima" -> res.getString(R.string.zone_lima)
        else -> id
    }

    private fun decoy(res: Resources, zoneId: String): String = res.getString(R.string.reason_decoy, zoneName(res, zoneId))

    private fun clock(res: Resources, offsetS: Double): String =
        res.getString(if (offsetS >= 0) R.string.reason_clock_ahead else R.string.reason_clock_behind, duration(res, offsetS))

    /** A live reason, with its numbers. */
    fun reason(res: Resources, r: SpoofReason): String = when (r) {
        is SpoofReason.Teleport -> res.getString(R.string.reason_teleport, distance(res, r.jumpM), duration(res, r.dtS))
        is SpoofReason.InDecoyZone -> decoy(res, r.zone.id)
        is SpoofReason.TimeJump -> res.getString(R.string.reason_time_jump, duration(res, r.jumpS))
        is SpoofReason.ClockOffset -> clock(res, r.offsetS)
    }

    /** The reasons of a stored event, from what the history kept of them. */
    fun eventReasons(res: Resources, e: SpoofEvent): List<String> = e.reasons.map { code ->
        when (code) {
            SpoofReason.Teleport.CODE -> {
                val km = e.jumpKm
                if (km == null) res.getString(R.string.reason_teleport_plain)
                else res.getString(R.string.reason_teleport, distance(res, km * 1000.0), duration(res, e.jumpS ?: 0.0))
            }
            SpoofReason.InDecoyZone.CODE -> decoy(res, e.zone ?: "?")
            SpoofReason.TimeJump.CODE ->
                res.getString(R.string.reason_time_jump, duration(res, e.timeShiftS ?: 0.0))
            SpoofReason.ClockOffset.CODE -> clock(res, e.timeShiftS ?: 0.0)
            else -> code
        }
    }
}
