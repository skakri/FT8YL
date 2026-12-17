package radio.yl3ask.ft8yl.ui

import android.app.Dialog
import android.content.Context
import androidx.appcompat.app.AlertDialog
import radio.yl3ask.ft8yl.BandSelection
import radio.yl3ask.ft8yl.MainViewModel
import radio.yl3ask.ft8yl.RadioState

/** The operating mode, band and radio setup choices at the front of the VFO shelf's chip row. */
object OperatingChips {
    private val modes = arrayOf("MGM FT8", "MGM FT4", "Phone")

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

    @JvmStatic
    fun setupLabel(split: Boolean) = if (split) "Split" else "Simplex"

    @JvmStatic
    fun modeDialog(context: Context, model: MainViewModel): Dialog {
        val state = RadioState.current()
        val current = if (state.phoneMode) {
            2
        } else if (state.isFT4) {
            1
        } else {
            0
        }
        return AlertDialog.Builder(context).setTitle("Operating mode")
            .setSingleChoiceItems(modes, current) { dialog, selected ->
                model.setOperatingMode(selected == 2, selected == 1)
                dialog.dismiss()
            }.create()
    }

    /** The session's band rows; picking one asks the radio for that dial. */
    @JvmStatic
    fun bandDialog(context: Context, model: MainViewModel): Dialog {
        val rows = model.bands.current.rows
        return AlertDialog.Builder(context).setTitle("Band")
            .setItems(rows.map { it.bandInfo }.toTypedArray()) { _, index ->
                model.requestReceiveDial(rows[index].band)
            }
            .create()
    }
}
