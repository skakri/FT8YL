package radio.yl3ask.ft8yl.ui

import radio.yl3ask.ft8yl.R
import radio.yl3ask.ft8yl.ft8transmit.Caller

/** The TX shelf's wording, kept apart from its views so it can be checked on its own. */
object TxShelfText {
    /** The big button offers Stop while TX is armed or transmitting, and Enable otherwise. */
    @JvmStatic
    fun toggleLabel(armed: Boolean) = if (armed) R.string.calling_stop_tx else R.string.calling_enable_tx

    /** The watchdog's time left in started seconds, so it never reads 0:00 while TX may go on. */
    @JvmStatic
    fun watchdog(leftMs: Long): String {
        val left = (maxOf(0L, leftMs) + 999) / 1000
        return String.format(java.util.Locale.ROOT, "%d:%02d", left / 60, left % 60)
    }

    /** From here the countdown is highlighted. */
    const val WATCHDOG_SOON_MS = 30_000L

    /** Who is being called: the callsign, or CQ with its modifier when calling CQ or no one. */
    @JvmStatic
    fun target(callsign: String?, modifier: String): String {
        val call = callsign?.trim().orEmpty()
        if (call.isNotEmpty() && call != "CQ") return call.uppercase()
        return if (modifier.isEmpty()) "CQ" else "CQ $modifier"
    }

    /** Enough to tell a callsign from a slip of the finger: 3 to 11 characters with a letter and a digit. */
    @JvmStatic
    fun isCallsign(text: String) = Regex("(?=.*[A-Z])(?=.*[0-9])[A-Z0-9][A-Z0-9/]{1,9}[A-Z0-9]").matches(text)

    /** The sequence chip: the selected message's number, or free text. */
    @JvmStatic
    fun sequenceLabel(order: Int, freeText: Boolean) = if (freeText) "Free text" else "TX$order"

    /** The audio chip: the transmit tone in whole hertz. */
    @JvmStatic
    fun audioLabel(hz: Float) = "Audio ${Math.round(hz)} Hz"

    /** The Hunt chip: whether the app picks stations calling CQ by itself, which it never does in Contest mode. */
    @JvmStatic
    fun huntLabel(on: Boolean, contest: Boolean) = when {
        contest -> "Contest"
        on -> "Hunt on"
        else -> "Hunt off"
    }

    /** What the operator gains from answering a caller. */
    @JvmStatic
    fun callerStatus(status: Caller.Status) = when (status) {
        Caller.Status.WORKED -> "Worked"
        Caller.Status.NEW_BAND -> "New band"
        Caller.Status.NEW_DXCC -> "New DXCC"
        Caller.Status.NEW -> "New"
    }

    enum class Toggle { STOP, ENABLE, NONE }

    /**
     * What a press of the big button does. It acts on the label the operator saw: a shown Stop
     * only ever stops, and a shown Enable waits out a moment after a stop, so a double tap on
     * Stop cannot turn TX back on.
     */
    @JvmStatic
    fun toggleAction(shownArmed: Boolean, armed: Boolean, sinceStopMs: Long) = when {
        shownArmed -> if (armed) Toggle.STOP else Toggle.NONE
        armed || sinceStopMs < STOP_GUARD_MS -> Toggle.NONE
        else -> Toggle.ENABLE
    }

    const val STOP_GUARD_MS = 500L
}
