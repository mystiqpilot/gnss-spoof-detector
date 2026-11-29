package tools.apachi.gnssspoofdetector.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.math.round

/**
 * One stretch of detected spoofing, as the history keeps it. Times are the phone's clock (ms since the epoch).
 *
 * No position is kept, neither the one believed before the event nor the one reported during it: which of the
 * two is the real one cannot be told for sure, and a real position must never be written to the phone's storage.
 * What is kept is how far the position jumped, the name of a known decoy area, and how far the time was off.
 * Fields are only ever added: old history files must keep reading.
 */
@Serializable
data class SpoofEvent(
    val id: Long,
    val startMs: Long,
    /** Null while the spoofing goes on. */
    val endMs: Long? = null,
    /** Moved along while the event is open: an event a killed process left open ends here. */
    val lastSeenMs: Long = startMs,
    /** [SpoofReason.code] of every rule that objected during the event, in the order they first did. */
    val reasons: List<String> = emptyList(),
    /** Teleport: how far the position jumped, km, and in how many seconds. */
    val jumpKm: Double? = null,
    val jumpS: Double? = null,
    /** [DecoyZone.id] the position was in. */
    val zone: String? = null,
    /** The receiver's time against the phone's (a jump, or the offset from the clock), s. */
    val timeShiftS: Double? = null,
    /** When the user silenced the alarm. */
    val acknowledgedMs: Long? = null,
    /** The user said the GPS was right. */
    val falseAlarm: Boolean = false,
)

/**
 * Turns the stream of verdicts into history events: one event from the first SPOOFED verdict until the state
 * has been something else for [clearS] (so a spoofer that flaps, or alternates with jamming, is one event).
 * Not thread-safe: one thread feeds it.
 */
class EventTracker(private val clearS: Double = 20.0, private val touchS: Double = 30.0) {
    sealed interface Change {
        val event: SpoofEvent

        data class Started(override val event: SpoofEvent) : Change

        data class Updated(override val event: SpoofEvent) : Change

        data class Ended(override val event: SpoofEvent) : Change
    }

    var open: SpoofEvent? = null
        private set
    private var clearSinceNs: Long? = null

    /** The verdict at [nowNs] (monotonic) / [wallMs] (the phone's clock); what changed in the history, if anything. */
    fun update(v: Verdict, nowNs: Long, wallMs: Long): Change? {
        val cur = open
        if (v.state == GpsState.SPOOFED) {
            clearSinceNs = null
            if (cur == null) {
                val e = merge(SpoofEvent(id = wallMs, startMs = wallMs), v)
                open = e
                return Change.Started(e)
            }
            var e = merge(cur, v)
            if (e == cur && wallMs - cur.lastSeenMs < touchS * 1000) return null
            e = e.copy(lastSeenMs = wallMs)
            open = e
            return Change.Updated(e)
        }
        if (cur == null) return null
        val since = clearSinceNs ?: nowNs.also { clearSinceNs = it }
        if ((nowNs - since) / 1e9 < clearS) return null
        val endMs = wallMs - (nowNs - since) / 1_000_000
        return close(cur.copy(endMs = endMs, lastSeenMs = endMs))
    }

    /** The user silenced the alarm of the open event. */
    fun acknowledge(wallMs: Long): Change? {
        val cur = open ?: return null
        if (cur.acknowledgedMs != null) return null
        val e = cur.copy(acknowledgedMs = wallMs)
        open = e
        return Change.Updated(e)
    }

    /** The user said the GPS is right: the open event ends as a false alarm. */
    fun dismissAsFalse(wallMs: Long): Change? {
        val cur = open ?: return null
        return close(cur.copy(endMs = wallMs, lastSeenMs = wallMs, falseAlarm = true, acknowledgedMs = cur.acknowledgedMs ?: wallMs))
    }

    /** Monitoring stops: the open event ends now. */
    fun stop(wallMs: Long): Change? {
        val cur = open ?: return null
        return close(cur.copy(endMs = wallMs, lastSeenMs = wallMs))
    }

    private fun close(e: SpoofEvent): Change {
        open = null
        clearSinceNs = null
        return Change.Ended(e)
    }

    /** What [v]'s reasons add to [e]: codes and numbers, never a position. */
    private fun merge(e: SpoofEvent, v: Verdict): SpoofEvent {
        var out = e
        for (r in v.reasons) {
            if (r.code !in out.reasons) out = out.copy(reasons = out.reasons + r.code)
            out = when (r) {
                is SpoofReason.Teleport ->
                    if (out.jumpKm == null) out.copy(jumpKm = coarseKm(r.jumpM / 1000.0), jumpS = round(r.dtS * 10.0) / 10.0) else out
                is SpoofReason.InDecoyZone -> if (out.zone == null) out.copy(zone = r.zone.id) else out
                is SpoofReason.TimeJump -> if (out.timeShiftS == null) out.copy(timeShiftS = r.jumpS) else out
                is SpoofReason.ClockOffset -> if (out.timeShiftS == null) out.copy(timeShiftS = r.offsetS) else out
            }
        }
        return out
    }
}

/**
 * A jump distance as the history keeps it: whole kilometres from 10 km on, tenths of a kilometre below. No more
 * exact than the screen shows it, so the file says how far the position jumped and not, to the metre, how far
 * the phone was from a known decoy.
 */
internal fun coarseKm(km: Double): Double = if (km >= 10.0) round(km) else round(km * 10.0) / 10.0

/** The history file: a JSON array of events, newest first. */
object History {
    const val MAX_EVENTS = 500

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }
    private val serializer = ListSerializer(SpoofEvent.serializer())

    fun encode(events: List<SpoofEvent>): String = json.encodeToString(serializer, events)

    /** The events of [text]; an unreadable file is an empty history. */
    fun decode(text: String): List<SpoofEvent> =
        try {
            json.decodeFromString(serializer, text)
        } catch (e: Exception) {
            emptyList()
        }

    /** [event] put into [events] (newest first): in place of the one with its id, or in front; at most [max] kept. */
    fun upsert(events: List<SpoofEvent>, event: SpoofEvent, max: Int = MAX_EVENTS): List<SpoofEvent> {
        val i = events.indexOfFirst { it.id == event.id }
        val out = if (i >= 0) events.toMutableList().also { it[i] = event } else listOf(event) + events
        return if (out.size > max) out.subList(0, max).toList() else out
    }

    /** Events a killed process left open end at the last moment they were seen. */
    fun closeOrphans(events: List<SpoofEvent>): List<SpoofEvent> =
        events.map { if (it.endMs == null) it.copy(endMs = it.lastSeenMs) else it }
}
