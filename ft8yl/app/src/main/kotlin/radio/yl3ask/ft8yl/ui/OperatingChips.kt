package radio.yl3ask.ft8yl.ui

import radio.yl3ask.ft8yl.BandSelection
import radio.yl3ask.ft8yl.R

/** The operating mode, band and radio setup choices at the front of the VFO shelf's chip row. */
object OperatingChips {
    /** The operating modes, in the order setOperatingMode's flags select them: FT8, FT4, phone. */
    @JvmStatic
    val modes = listOf("MGM FT8", "MGM FT4", "Phone")

    @JvmStatic
    fun modeLabel(phone: Boolean, ft4: Boolean) = modes[
        if (phone) {
            2
        } else if (ft4) {
            1
        } else {
            0
        }
    ]

    /** The shown row's wavelength, or a plain name when the dial is off the list. */
    @JvmStatic
    fun bandLabel(state: BandSelection.State): String = state.rows.getOrNull(state.shownRow())?.waveLength ?: "Band"

    /** The panel's resting hint: waterfall gestures are only worth naming while the waterfall is on screen. */
    @JvmStatic
    fun idleHint(waterfall: Boolean, phone: Boolean, audio: Boolean) = when {
        !waterfall -> R.string.spectrum_vfo_plain
        audio -> R.string.spectrum_vfo_audio
        phone -> R.string.spectrum_vfo_phone
        else -> R.string.spectrum_vfo_idle
    }

    /** The hint while a digit is selected; formatted with the dial (RX or TX) and the step. */
    @JvmStatic
    fun stepHint(waterfall: Boolean) = if (waterfall) R.string.spectrum_vfo_step else R.string.spectrum_vfo_step_plain

    @JvmStatic
    fun setupLabel(split: Boolean) = if (split) "Split" else "Simplex"
}
