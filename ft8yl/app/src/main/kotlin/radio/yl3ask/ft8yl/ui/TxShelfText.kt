package radio.yl3ask.ft8yl.ui

import radio.yl3ask.ft8yl.R

/** The TX shelf's wording, kept apart from its views so it can be checked on its own. */
object TxShelfText {
    /** The big button offers Stop while TX is armed or transmitting, and Enable otherwise. */
    @JvmStatic
    fun toggleLabel(armed: Boolean) = if (armed) R.string.calling_stop_tx else R.string.calling_enable_tx

    /** The TX watchdog's time left, or null when it is off or TX is not armed. */
    @JvmStatic
    fun watchdog(limitMs: Int, usedMs: Long, armed: Boolean): String? {
        if (limitMs <= 0 || !armed) return null
        val left = maxOf(0L, limitMs - usedMs) / 1000
        return String.format(java.util.Locale.ROOT, "%d:%02d left", left / 60, left % 60)
    }

    /** Who is being called: the callsign, or CQ with its modifier when calling CQ or no one. */
    @JvmStatic
    fun target(callsign: String?, modifier: String): String {
        val call = callsign?.trim().orEmpty()
        if (call.isNotEmpty() && call != "CQ") return call.uppercase()
        return if (modifier.isEmpty()) "CQ" else "CQ $modifier"
    }

    /** The sequence chip: the selected message's number, or free text. */
    @JvmStatic
    fun sequenceLabel(order: Int, freeText: Boolean) = if (freeText) "Free text" else "TX$order"

    /** The audio chip: the transmit tone in whole hertz. */
    @JvmStatic
    fun audioLabel(hz: Float) = "Audio ${Math.round(hz)} Hz"

    /** The Auto chip: whether CQs are answered automatically. */
    @JvmStatic
    fun autoLabel(on: Boolean) = if (on) "Auto on" else "Auto off"
}
