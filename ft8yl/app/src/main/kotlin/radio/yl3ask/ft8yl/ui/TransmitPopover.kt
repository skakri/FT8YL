package radio.yl3ask.ft8yl.ui

import android.view.LayoutInflater
import android.view.View
import androidx.lifecycle.LifecycleOwner
import kotlin.math.roundToInt
import radio.yl3ask.ft8yl.GeneralVariables
import radio.yl3ask.ft8yl.MainViewModel
import radio.yl3ask.ft8yl.R
import radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState
import radio.yl3ask.ft8yl.databinding.RadioTransmitBinding
import radio.yl3ask.ft8yl.radio.RadioController

/** How the transmit dial is set in split (fixed, or centred on the tone) and where the signal lands. */
class TransmitPopover private constructor(
    anchor: View,
    model: MainViewModel,
    owner: LifecycleOwner,
    surface: Int,
    private val ui: RadioTransmitBinding,
) : RadioPopover(anchor, model, owner, ui.root, surface) {
    constructor(anchor: View, model: MainViewModel, owner: LifecycleOwner, surface: Int) :
        this(anchor, model, owner, surface, RadioTransmitBinding.inflate(LayoutInflater.from(anchor.context)))

    init {
        ui.refreshTx.setOnClickListener { model.refreshSplitDial() }
    }

    override fun render(panel: RadioPanelState?) {
        val state = panel?.radio
        visible(ui.status, state == null)
        ui.status.setText(R.string.spectrum_vfo_connect)
        for (view in listOf(
            ui.policyHeading,
            ui.policy,
            ui.refreshTx,
            ui.txSummary,
            ui.plannedRow,
            ui.toneRow,
            ui.rfRow
        )) {
            visible(view, false)
        }
        if (state == null) return
        val idle = !model.isTransmitAudioActive()
        val rig = state.split == RadioController.Split.ON
        val known = state.split != RadioController.Split.UNKNOWN
        val fake = !rig && known && panel.policy == RadioController.Policy.FAKE_IT
        val auto = panel.automaticDial()
        val needsPair = rig && state.txVfo == 0L

        visible(ui.policyHeading, rig || fake)
        ui.policyHeading.setText(if (fake) R.string.radio_center else R.string.radio_tx_dial)
        visible(ui.policy, rig)
        ui.policy.check(if (auto) R.id.center else R.id.fixed)
        enabled(ui.fixed, idle)
        enabled(ui.center, idle)
        ui.fixed.setOnClickListener {
            render(panel)
            if (auto) model.setTxPolicy(panel, RadioController.Policy.FIXED_DIAL)
        }
        ui.center.setOnClickListener {
            render(panel)
            if (!auto) model.setTxPolicy(panel, RadioController.Policy.CENTER_TONE)
        }

        val fixed = rig && !auto && !needsPair
        val cached = panel.usesCachedTxDial()
        visible(ui.refreshTx, fixed && cached)
        enabled(ui.refreshTx, idle)
        val tone = model.ft8TransmitSignal?.mutableTxFrequency?.value
        val offset = (if (tone != null && tone > 0) tone else GeneralVariables.getBaseFrequency()).roundToInt()
        val rx = state.rxHz
        val reference = if (auto) rx else state.txHz
        visible(ui.txSummary, fixed && state.txHz > 0)
        visible(ui.plannedRow, auto)
        visible(ui.toneRow, auto)
        if (auto) {
            val planned = RadioController.centeredDial(rx, offset.toFloat())
            ui.planned.text = formatDial(planned)
            ui.tone.text = contentView.context.getString(R.string.radio_hz, rx + offset - planned)
        } else {
            ui.txSummary.text =
                (if (cached) text(R.string.radio_cached) + ", " else "") + text(R.string.radio_fixed_hint)
        }
        visible(ui.rfRow, (auto || fixed) && reference > 0)
        ui.rf.text = formatDial(reference + offset)
    }

    private fun formatDial(hz: Long) = String.format(java.util.Locale.ROOT, "%d.%06d MHz", hz / 1000000, hz % 1000000)
}
