package radio.yl3ask.ft8yl.log

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One log export or import at a time, on its own thread, with read-only progress. */
class LogTransfer(private val name: String) {
    data class Progress(
        @JvmField val running: Boolean = false,
        @JvmField val info: String = "",
        @JvmField val position: Int = 0,
        @JvmField val count: Int = 0,
    )

    private val state = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> = state.asStateFlow()

    /** How many views are watching; a dismissed dialog must leave none. */
    val observers: StateFlow<Int> = state.subscriptionCount

    @Volatile var cancelled = false
        private set

    private val events = object : OnShareLogEvents {
        override fun onPreparing(info: String) = set { it.copy(info = info) }
        override fun onShareStart(count: Int, info: String) = set { it.copy(info = info, position = 0, count = count) }
        override fun onShareProgress(count: Int, position: Int, info: String): Boolean {
            set { it.copy(info = info, position = position, count = count) }
            return !cancelled
        }
        override fun afterGet(count: Int, info: String) = set { it.copy(info = info) }
        override fun onShareFailed(info: String) = set { it.copy(info = info) }
    }

    /** Starts [work] unless a transfer is already running; returns whether it started. */
    @Synchronized
    fun start(work: (OnShareLogEvents) -> Unit): Boolean {
        if (state.value.running) return false
        cancelled = false
        state.value = Progress(running = true)
        Thread({
            try {
                work(events)
            } catch (error: Exception) {
                set { it.copy(info = error.message ?: error.toString()) }
            } finally {
                set { it.copy(running = false) }
            }
        }, name).start()
        return true
    }

    /** The work stops at its next progress report. */
    fun cancel() {
        cancelled = true
    }

    @Synchronized
    private fun set(change: (Progress) -> Progress) {
        state.value = change(state.value)
    }
}
