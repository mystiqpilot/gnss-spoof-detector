package tools.apachi.gnssspoofdetector

import kotlinx.coroutines.flow.MutableStateFlow
import tools.apachi.gnssspoofdetector.core.GpsState
import tools.apachi.gnssspoofdetector.core.SpoofEvent
import tools.apachi.gnssspoofdetector.core.Verdict

/** What the monitor service knows right now, for the screens: in memory only. Times in ns are `elapsedRealtimeNanos`. */
data class LiveState(
    val running: Boolean = false,
    val verdict: Verdict = Verdict(GpsState.NO_FIX),
    /** The real position comes from the receiver's NMEA sentences because another app mocks the `gps` provider. */
    val viaNmea: Boolean = false,
    /** Location is switched off on the phone, or the `gps` provider is. */
    val locationOff: Boolean = false,
    /** The event going on, if any. */
    val open: SpoofEvent? = null,
    /** The alarm is sounding (or vibrating). */
    val ringing: Boolean = false,
    /** The "Test alarm" run is on. */
    val test: Boolean = false,
    val nowNs: Long = 0,
)

object Live {
    val state = MutableStateFlow(LiveState())
}
