package radio.yl3ask.ft8yl.settings

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A split pane as the user left it: open or collapsed, and its share of the screen (0: the default). */
data class PaneLayout(@JvmField val open: Boolean, @JvmField val fraction: Float = 0f)

/**
 * One writer for the screen layout the user arranges, such as split-pane proportions, kept between
 * sessions. Separate from [SettingsRepository]: layout belongs to this device and orientation, not to
 * the radio or the station. Keys are a pane name and orientation, e.g. `decode.waterfall.portrait`.
 */
class LayoutState(private val prefs: SharedPreferences) {
    private val state = MutableStateFlow(load())
    val panes: StateFlow<Map<String, PaneLayout>> = state.asStateFlow()

    fun pane(key: String): PaneLayout? = state.value[key]

    private val drop = MutableStateFlow(prefs.getFloat(TAB_DROP, 0.5f))

    /** Where the collapsed tab bar sits along the bottom edge, as a fraction of the width. */
    val tabDrop: StateFlow<Float> = drop.asStateFlow()

    fun setTabDrop(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        prefs.edit().putFloat(TAB_DROP, clamped).apply()
        drop.value = clamped
    }

    /** The transmit controls stay open in the shelf until the operator closes them. */
    var shelfPinned: Boolean
        get() = prefs.getBoolean(SHELF_PINNED, false)
        set(pinned) = prefs.edit().putBoolean(SHELF_PINNED, pinned).apply()

    /** The Decode list shows only stations we could call, not every message. */
    var callableOnly: Boolean
        get() = prefs.getBoolean(CALLABLE_ONLY, false)
        set(on) = prefs.edit().putBoolean(CALLABLE_ONLY, on).apply()

    @Synchronized
    fun setOpen(key: String, open: Boolean) = save(key, (pane(key) ?: PaneLayout(open)).copy(open = open))

    @Synchronized
    fun setFraction(key: String, fraction: Float) = save(key, (pane(key) ?: PaneLayout(true)).copy(fraction = fraction))

    private fun save(key: String, layout: PaneLayout) {
        prefs.edit().putBoolean("$key$OPEN", layout.open).putFloat("$key$SIZE", layout.fraction).apply()
        state.update { it + (key to layout) }
    }

    private fun load(): Map<String, PaneLayout> = prefs.all.keys
        .filter { it.endsWith(OPEN) }
        .map { it.removeSuffix(OPEN) }
        .associateWith { PaneLayout(prefs.getBoolean("$it$OPEN", true), prefs.getFloat("$it$SIZE", 0f)) }

    private companion object {
        const val OPEN = ".open"
        const val SIZE = ".size"
        const val TAB_DROP = "tabbar.drop"
        const val SHELF_PINNED = "shelf.pinned"
        const val CALLABLE_ONLY = "decode.callable_only"
    }
}
