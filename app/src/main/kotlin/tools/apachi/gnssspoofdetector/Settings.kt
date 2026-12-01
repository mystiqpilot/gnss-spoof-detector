package tools.apachi.gnssspoofdetector

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import tools.apachi.gnssspoofdetector.core.DetectorConfig
import kotlin.math.max

/** What the user chose. Stored in the app's private preferences: switches and numbers only, never a position. */
data class Prefs(
    /** The user wants the GPS watched. */
    val monitoring: Boolean = false,
    val ruleTeleport: Boolean = true,
    val ruleDecoy: Boolean = true,
    val ruleTime: Boolean = true,
    val sound: Boolean = true,
    val vibrate: Boolean = true,
    /** The alarm stops ringing by itself after this many minutes; 0 = it rings until silenced. */
    val silenceAfterMin: Int = 2,
    /** Seconds between GPS fixes asked of Android. */
    val intervalS: Int = 1,
    /** The Timeline page draws the day as a dial (else as a line). */
    val timelineCircular: Boolean = true,
    /** The Timeline page shows which time of day is spoofed most. */
    val timelineStats: Boolean = false,
) {
    fun detectorConfig(): DetectorConfig = DetectorConfig(
        teleport = ruleTeleport,
        decoyZones = ruleDecoy,
        time = ruleTime,
        // With a long interval one missed fix must not read as "no fix".
        staleS = max(15.0, 3.0 * intervalS),
        holdS = max(60.0, 4.0 * intervalS),
    )

    companion object {
        val INTERVALS = listOf(1, 5, 30)
        val SILENCE_AFTER = listOf(1, 2, 5, 0)
    }
}

class Settings private constructor(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    val values: StateFlow<Prefs> get() = state

    private fun read() = Prefs().let { d ->
        Prefs(
            monitoring = prefs.getBoolean("monitoring", d.monitoring),
            ruleTeleport = prefs.getBoolean("rule_teleport", d.ruleTeleport),
            ruleDecoy = prefs.getBoolean("rule_decoy", d.ruleDecoy),
            ruleTime = prefs.getBoolean("rule_time", d.ruleTime),
            sound = prefs.getBoolean("sound", d.sound),
            vibrate = prefs.getBoolean("vibrate", d.vibrate),
            silenceAfterMin = prefs.getInt("silence_after_min", d.silenceAfterMin).takeIf { it in Prefs.SILENCE_AFTER } ?: d.silenceAfterMin,
            intervalS = prefs.getInt("interval_s", d.intervalS).takeIf { it in Prefs.INTERVALS } ?: d.intervalS,
            timelineCircular = prefs.getBoolean("timeline_circular", d.timelineCircular),
            timelineStats = prefs.getBoolean("timeline_stats", d.timelineStats),
        )
    }

    @Synchronized
    fun update(change: (Prefs) -> Prefs) {
        val v = change(state.value)
        if (v == state.value) return
        prefs.edit()
            .putBoolean("monitoring", v.monitoring)
            .putBoolean("rule_teleport", v.ruleTeleport)
            .putBoolean("rule_decoy", v.ruleDecoy)
            .putBoolean("rule_time", v.ruleTime)
            .putBoolean("sound", v.sound)
            .putBoolean("vibrate", v.vibrate)
            .putInt("silence_after_min", v.silenceAfterMin)
            .putInt("interval_s", v.intervalS)
            .putBoolean("timeline_circular", v.timelineCircular)
            .putBoolean("timeline_stats", v.timelineStats)
            .apply()
        state.value = v
    }

    companion object {
        @Volatile
        private var instance: Settings? = null

        fun get(ctx: Context): Settings =
            instance ?: synchronized(this) { instance ?: Settings(ctx.applicationContext).also { instance = it } }
    }
}
