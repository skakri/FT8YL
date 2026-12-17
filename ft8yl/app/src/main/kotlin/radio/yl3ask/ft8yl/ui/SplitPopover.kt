package radio.yl3ask.ft8yl.ui

import android.view.LayoutInflater
import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.LifecycleOwner
import radio.yl3ask.ft8yl.MainViewModel
import radio.yl3ask.ft8yl.R
import radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState
import radio.yl3ask.ft8yl.databinding.RadioSplitBinding
import radio.yl3ask.ft8yl.hamlib.HamlibRig
import radio.yl3ask.ft8yl.radio.RadioController

/** Split operation: off, on the rig or faked, the VFO route, and reapplying the radio's settings. */
class SplitPopover private constructor(
    anchor: View,
    model: MainViewModel,
    owner: LifecycleOwner,
    surface: Int,
    private val ui: RadioSplitBinding,
) : RadioPopover(anchor, model, owner, ui.root, surface) {
    constructor(anchor: View, model: MainViewModel, owner: LifecycleOwner, surface: Int) :
        this(anchor, model, owner, surface, RadioSplitBinding.inflate(LayoutInflater.from(anchor.context)))

    init {
        ui.confirmSimplex.setOnClickListener {
            AlertDialog
                .Builder(anchor.context)
                .setMessage("Confirm that split is off on the radio for this connection.")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.radio_confirm) { _, _ -> model.confirmNetworkSimplex() }
                .show()
        }
        ui.reapply.setOnClickListener { model.requestReapplySettings() }
    }

    override fun render(panel: RadioPanelState?) {
        val state = panel?.radio
        val idle = !model.isTransmitAudioActive()
        val network = state == null && panel != null && panel.nativeNetwork
        visible(ui.status, state == null && !network)
        ui.status.setText(R.string.spectrum_vfo_connect)
        visible(ui.confirmSimplex, network)
        enabled(ui.confirmSimplex, idle)
        visible(ui.splitControls, state != null)
        if (state == null) return
        enabled(ui.reapply, idle)

        val rig = state.split == RadioController.Split.ON
        val known = state.split != RadioController.Split.UNKNOWN
        val fake = !rig && known && panel.policy == RadioController.Policy.FAKE_IT
        val canRoute = panel.canSetSplit && panel.vfos.size >= 2
        val needsPair = rig && state.txVfo == 0L
        val canDisable = idle && known && (!rig || panel.canSetSplit)
        if (known) {
            ui.split.check(
                if (rig) {
                    R.id.hardware
                } else if (fake) {
                    R.id.fakeIt
                } else {
                    R.id.simplex
                }
            )
        } else {
            ui.split.clearCheck()
        }
        enabled(ui.simplex, canDisable)
        enabled(ui.fakeIt, canDisable)
        enabled(ui.hardware, idle && known && canRoute)
        ui.simplex.setOnClickListener {
            render(panel)
            model.requestSimplex(panel, false)
        }
        ui.fakeIt.setOnClickListener {
            render(panel)
            if (!fake) model.requestSimplex(panel, true)
        }
        ui.hardware.setOnClickListener {
            render(panel)
            if (!rig || needsPair) chooseRoute(panel, true)
        }

        visible(ui.route, if (rig) canRoute else panel.vfos.isNotEmpty())
        enabled(ui.route, idle && known)
        ui.route.text =
            when {
                rig && (state.rxVfo == 0L || needsPair) -> text(R.string.radio_choose_route)
                rig -> pair(state.rxVfo, state.txVfo)
                state.rxVfo == 0L -> "Choose RX VFO"
                else -> "RX VFO  " + name(state.rxVfo)
            }
        ui.route.setOnClickListener { chooseRoute(panel, rig) }
        visible(ui.routeHint, !known || needsPair || fake)
        ui.routeHint.setText(
            if (!known) {
                R.string.radio_unknown
            } else if (fake) {
                R.string.radio_fake_hint
            } else {
                R.string.radio_route_hint
            }
        )
    }

    private fun name(vfo: Long): String {
        if (vfo == 0L) return "—"
        return when (val name = HamlibRig.vfoName(vfo)) {
            "VFOA" -> "A"
            "VFOB" -> "B"
            else -> name
        }
    }

    private fun pair(rx: Long, tx: Long) = "RX " + name(rx) + "   →   TX " + name(tx)

    private fun chooseRoute(panel: RadioPanelState, split: Boolean) {
        val labels = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()
        for (rx in panel.vfos) {
            if (!split) {
                labels.add("RX " + name(rx))
                actions.add { model.requestVfoRoute(panel, rx, 0) }
            } else {
                for (tx in panel.vfos) {
                    if (rx == tx) continue
                    labels.add(pair(rx, tx))
                    actions.add { model.requestVfoRoute(panel, rx, tx) }
                }
            }
        }
        AlertDialog
            .Builder(contentView.context)
            .setTitle(R.string.radio_route)
            .setItems(labels.toTypedArray()) { _, index -> actions[index]() }
            .show()
    }
}
