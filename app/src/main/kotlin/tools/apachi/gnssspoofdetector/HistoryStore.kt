package tools.apachi.gnssspoofdetector

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import tools.apachi.gnssspoofdetector.core.History
import tools.apachi.gnssspoofdetector.core.SpoofEvent
import java.io.File
import java.util.concurrent.Executors

/** The history of spoofing events: `files/history.json` in the app's private storage, newest first. */
class HistoryStore private constructor(ctx: Context) {
    private val file = File(ctx.filesDir, "history.json")
    private val io = Executors.newSingleThreadExecutor()
    private val state = MutableStateFlow<List<SpoofEvent>>(emptyList())
    val events: StateFlow<List<SpoofEvent>> get() = state

    init {
        val read = try {
            if (file.isFile) History.decode(file.readText()) else emptyList()
        } catch (e: Exception) {
            emptyList()
        }
        // Nothing is open when the process starts: whatever a killed process left open ends where it was last seen.
        val closed = History.closeOrphans(read)
        state.value = closed
        if (closed != read) save(closed)
    }

    @Synchronized
    fun put(event: SpoofEvent) = set(History.upsert(state.value, event))

    @Synchronized
    fun delete(id: Long) = set(state.value.filterNot { it.id == id })

    @Synchronized
    fun clear() = set(emptyList())

    private fun set(events: List<SpoofEvent>) {
        if (events == state.value) return
        state.value = events
        save(events)
    }

    private fun save(events: List<SpoofEvent>) {
        io.execute {
            try {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(History.encode(events))
                if (!tmp.renameTo(file)) {
                    file.delete()
                    tmp.renameTo(file)
                }
            } catch (e: Exception) {
                // The history stays in memory; the next change tries again.
            }
        }
    }

    companion object {
        @Volatile
        private var instance: HistoryStore? = null

        fun get(ctx: Context): HistoryStore =
            instance ?: synchronized(this) { instance ?: HistoryStore(ctx.applicationContext).also { instance = it } }
    }
}
