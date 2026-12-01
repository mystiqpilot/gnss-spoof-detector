package tools.apachi.gnssspoofdetector

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import tools.apachi.gnssspoofdetector.core.Span
import tools.apachi.gnssspoofdetector.core.WatchLog
import java.io.File
import java.util.concurrent.Executors

/**
 * The record of when the app was watching the GPS: `files/watch.json` in the app's private storage, oldest
 * first. Two times per stretch and nothing else; the Timeline page's statistics divide by this time.
 */
class WatchStore private constructor(ctx: Context) {
    private val file = File(ctx.filesDir, "watch.json")
    private val io = Executors.newSingleThreadExecutor()
    private val state = MutableStateFlow<List<Span>>(emptyList())
    val spans: StateFlow<List<Span>> get() = state

    init {
        val read = try {
            if (file.isFile) WatchLog.decode(file.readText()) else emptyList()
        } catch (e: Exception) {
            emptyList()
        }
        state.value = WatchLog.prune(read, System.currentTimeMillis())
    }

    /**
     * The receiver gives fixes the checks can judge at [nowMs] (the phone's clock). Called every second while
     * that holds; the record moves, and is written, once a minute.
     */
    @Synchronized
    fun touch(nowMs: Long) {
        val cur = state.value
        val last = cur.lastOrNull()
        if (last != null && nowMs >= last.endMs && nowMs - last.endMs < STEP_MS && last.endMs > last.startMs) return
        val next = WatchLog.prune(WatchLog.touch(cur, nowMs), nowMs)
        if (next == cur) return
        state.value = next
        save(next)
    }

    @Synchronized
    fun clear() {
        if (state.value.isEmpty()) return
        state.value = emptyList()
        save(emptyList())
    }

    private fun save(spans: List<Span>) {
        io.execute {
            try {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(WatchLog.encode(spans))
                if (!tmp.renameTo(file)) {
                    file.delete()
                    tmp.renameTo(file)
                }
            } catch (e: Exception) {
                // The record stays in memory; the next step tries again.
            }
        }
    }

    companion object {
        /** A stretch grows in steps of this: fine enough for quarters of an hour, one small write a minute. */
        private const val STEP_MS = 60_000L

        @Volatile
        private var instance: WatchStore? = null

        fun get(ctx: Context): WatchStore =
            instance ?: synchronized(this) { instance ?: WatchStore(ctx.applicationContext).also { instance = it } }
    }
}
