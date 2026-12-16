package radio.yl3ask.ft8yl

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import radio.yl3ask.ft8yl.database.OperationBand
import radio.yl3ask.ft8yl.rigs.BaseRigOperation

/**
 * The session's band rows and which one is selected. Selection follows the dial the radio
 * confirmed; a band the user picked is pending until the radio confirms it or the request ends.
 * Showing this state changes nothing: only [request] asks for a new dial.
 */
class BandSelection(private val catalog: (ft4: Boolean) -> List<OperationBand.Band>) {
    data class State(
        /** The listed dials for the mode, plus the confirmed dial once if it is not listed. */
        @JvmField val rows: List<OperationBand.Band>,
        @JvmField val confirmedHz: Long,
        /** A dial the user asked for and the radio has not confirmed; 0 when none. */
        @JvmField val pendingHz: Long,
        /** Changes with each request, so ending one re-renders even when nothing else changed. */
        @JvmField val generation: Long,
        @JvmField val ft4: Boolean,
    ) {
        /** The row to show: a pending request's while it runs, otherwise the confirmed dial's. */
        fun shownRow(): Int {
            val pending = if (pendingHz > 0) rows.indexOfFirst { it.band == pendingHz } else -1
            return if (pending >= 0) pending else rows.indexOfFirst { it.band == confirmedHz }
        }
    }

    private var listed: List<OperationBand.Band> = emptyList()
    private val state = MutableStateFlow(State(emptyList(), 0, 0, 0, false))
    val states: StateFlow<State> = state.asStateFlow()
    val current: State get() = state.value

    /** Load the catalog for a mode, around the dial in use. Ends any pending request. */
    @Synchronized
    fun reload(ft4: Boolean, hz: Long) {
        listed = catalog(ft4)
        val now = state.value
        state.value = State(rows(hz), hz, 0, now.generation + 1, ft4)
    }

    /** The radio confirmed this dial (or it was set offline). */
    @Synchronized
    fun confirmed(hz: Long) {
        val now = state.value
        if (hz == now.confirmedHz && now.pendingHz != hz) return
        state.value = now.copy(
            rows = rows(hz),
            confirmedHz = hz,
            pendingHz = if (now.pendingHz == hz) 0 else now.pendingHz
        )
    }

    /** The user asked for this dial; returns the request's generation for [finished]. */
    @Synchronized
    fun request(hz: Long): Long {
        val now = state.value
        val next = now.generation + 1
        state.value = now.copy(pendingHz = if (hz == now.confirmedHz) 0 else hz, generation = next)
        return next
    }

    /** A request ended, tuned or not; a later request keeps its own pending dial. */
    @Synchronized
    fun finished(generation: Long) {
        val now = state.value
        if (generation == now.generation && now.pendingHz != 0L) state.value = now.copy(pendingHz = 0)
    }

    /** Refused before anything was sent: show the confirmed row again. */
    fun refused() = finished(request(0))

    private fun rows(hz: Long): List<OperationBand.Band> = if (hz <= 0 || listed.any { it.band == hz }) {
        listed
    } else {
        listed + OperationBand.Band(hz, BaseRigOperation.getMeterFromFreq(hz))
    }
}
