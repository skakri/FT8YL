package radio.yl3ask.ft8yl.ui

import android.animation.ValueAnimator
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.roundToInt
import radio.yl3ask.ft8yl.GeneralVariables
import radio.yl3ask.ft8yl.MainViewModel
import radio.yl3ask.ft8yl.R
import radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState
import radio.yl3ask.ft8yl.hamlib.HamlibRig
import radio.yl3ask.ft8yl.radio.RadioController

/**
 * The split and transmit-dial settings that unfold inside the VFO shelf, above its chip row.
 * [changed] runs after each choice so the shelf can keep its timeout alive.
 */
class RadioSections(
    private val context: Context,
    private val colors: ShelfColors,
    private val model: MainViewModel,
    private val changed: Runnable,
    private val rerender: Runnable,
) {
    /** The band whose dials are shown, or null for the list of bands. */
    var bandFocus: String? = null
    private var slide = 0
    private val density = context.resources.displayMetrics.density

    private fun dp(value: Int) = (value * density).roundToInt()

    private fun section() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPaddingRelative(dp(12), 0, dp(12), dp(6))
    }

    private fun note(text: CharSequence, accent: Boolean = false) = TextView(context).apply {
        this.text = text
        textSize = 12f
        setTextColor(if (accent) colors.accent else colors.secondary)
        setPaddingRelative(0, dp(2), 0, dp(4))
    }

    private fun chip(label: CharSequence, enabled: Boolean, selected: Boolean = false, action: () -> Unit) =
        ShelfChip.make(context, colors, label, enabled, selected) {
            action()
            changed.run()
        }

    /** A labelled row of chips that scrolls sideways when it does not fit. */
    private fun row(label: String?, vararg chips: View): View = row(label, 0, *chips)

    /** A labelled row of chips; the chips scroll sideways under a fixed label, whose long press shows [help]. */
    private fun row(label: String?, help: Int, vararg chips: View): View {
        val strip = strip(*chips)
        if (label == null) return strip
        return LinearLayout(context).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(label(label, help))
            addView(strip, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun strip(vararg chips: View): HorizontalScrollView {
        val line = LinearLayout(context).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        chips.forEach(line::addView)
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            setPaddingRelative(0, dp(2), 0, dp(2))
            addView(line)
        }
    }

    private fun label(text: String, help: Int) = TextView(context).apply {
        this.text = text
        textSize = 12f
        setTextColor(colors.secondary)
        minWidth = dp(54)
        setPaddingRelative(0, 0, dp(6), 0)
        if (help != 0) {
            setOnLongClickListener {
                showHelp(help)
                true
            }
        }
    }

    private fun showHelp(help: Int) {
        var activity: android.content.Context? = context
        while (activity is android.content.ContextWrapper &&
            activity !is android.app.Activity
        ) {
            activity = activity.baseContext
        }
        if (activity is android.app.Activity) HelpDialog(context, activity, context.getString(help), true).show()
    }

    /** Rows stacked into one section. */
    fun stack(vararg rows: View): LinearLayout = section().apply { rows.forEach { addView(it) } }

    /** A labelled row of choices, the current one highlighted; settings rows stay open after a pick. */
    fun choiceRow(
        label: String,
        help: Int,
        labels: List<String>,
        selected: Int,
        enabled: Boolean,
        pick: java.util.function.IntConsumer,
    ): View {
        val strip: HorizontalScrollView
        if (ShelfSegments.fits(labels)) {
            strip = strip(
                segments(labels, selected, labels.map { enabled }) {
                    pick.accept(it)
                    rerender.run()
                }
            )
        } else {
            val chips =
                labels.mapIndexed { index, text ->
                    chip(text, enabled, index == selected) {
                        pick.accept(index)
                        rerender.run()
                    }
                }
            strip = strip(*chips.toTypedArray())
            reveal(strip, chips.getOrNull(selected))
        }
        return LinearLayout(context).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(label(label, help))
            addView(strip, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    /** A labelled value edited from its keyboard icon. */
    fun valueRow(label: String, help: Int, value: String, enabled: Boolean, edit: Runnable): View {
        val line = LinearLayout(context).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        line.addView(label(label, help))
        line.addView(
            TextView(context).apply {
                text = value
                textSize = 14f
                setTextColor(if (enabled) colors.text else colors.secondary)
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        line.addView(
            iconButton(R.drawable.icon_keyboard, "Edit ${label.lowercase()}", edit).apply {
                imageAlpha = if (enabled) 255 else 100
                isEnabled = enabled
            },
            LinearLayout.LayoutParams(dp(48), dp(48))
        )
        return line
    }

    private fun iconButton(icon: Int, label: String, action: Runnable) = android.widget.ImageButton(context).apply {
        setImageResource(icon)
        background = null
        contentDescription = label
        setOnClickListener { action.run() }
    }

    /** A [valueRow] while it is typed in: its [field], a tick, as number keyboards may lack Enter, and a cross. */
    fun typingRow(label: String, help: Int, field: View, accept: Runnable, cancel: Runnable): View {
        val line = LinearLayout(context).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        line.addView(label(label, help))
        line.addView(field, LinearLayout.LayoutParams(0, -2, 1f))
        val tick = iconButton(R.drawable.icon_accept, context.getString(R.string.typing_accept), accept)
        val cross = iconButton(R.drawable.icon_close, context.getString(R.string.cancel), cancel)
        for (button in listOf(tick, cross)) line.addView(button, LinearLayout.LayoutParams(dp(48), dp(48)))
        return line
    }

    /** A labelled row holding [views], such as a text field and its button. */
    fun viewRow(label: String, help: Int, vararg views: View): View {
        val line = LinearLayout(context).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        line.addView(label(label, help))
        views.forEachIndexed { index, view ->
            line.addView(
                view,
                if (index == 0) LinearLayout.LayoutParams(0, -2, 1f) else LinearLayout.LayoutParams(-2, -2)
            )
        }
        return line
    }

    /** A chip for an action in a section row. */
    fun actionChip(label: String, enabled: Boolean, action: Runnable): View = chip(label, enabled) {
        action.run()
        rerender.run()
    }

    /**
     * A slider over an ordered list of [labels] (counts, delays, time windows), showing the
     * current one; [pick] gets the new index on release. [hold] marks a drag.
     */
    fun stepRow(
        label: String,
        help: Int,
        labels: List<String>,
        selected: Int,
        enabled: Boolean,
        hold: java.util.function.Consumer<Boolean>,
        pick: java.util.function.IntConsumer,
    ): View {
        val row =
            ShelfSlider.steps(
                context, colors, label, selected.coerceIn(0, labels.size - 1), labels.size - 1, enabled,
                { labels[it] }, hold, pick, rerender
            ) as LinearLayout
        if (help != 0) {
            row.getChildAt(0).setOnLongClickListener {
                showHelp(help)
                true
            }
        }
        return row
    }

    /** A row of action chips under [label]. */
    fun chipRow(label: String?, help: Int, vararg chips: View): View = row(label, help, *chips)

    /** One chip per choice, the current one highlighted; picking one runs [pick] with its index. */
    fun choices(labels: List<String>, selected: Int, enabled: Boolean, pick: java.util.function.IntConsumer): View {
        val out = section()
        if (ShelfSegments.fits(labels)) {
            out.addView(row(null, segments(labels, selected, labels.map { enabled }, pick::accept)))
            return out
        }
        val chips = labels.mapIndexed { index, label -> chip(label, enabled, index == selected) { pick.accept(index) } }
        out.addView(row(null, *chips.toTypedArray()).also { reveal(it, chips.getOrNull(selected)) })
        return out
    }

    /** One full-width row per choice, for choices too long to sit side by side as chips. */
    fun list(
        labels: List<String>,
        selected: Int,
        enabled: Boolean,
        pick: java.util.function.IntConsumer,
    ): LinearLayout {
        val out = section()
        labels.forEachIndexed { index, label ->
            out.addView(
                TextView(context).apply {
                    text = label
                    textSize = 13f
                    typeface = android.graphics.Typeface.MONOSPACE
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    minHeight = dp(ShelfChip.HEIGHT_DP)
                    setPaddingRelative(dp(10), 0, dp(10), 0)
                    setTextColor(
                        if (!enabled) {
                            colors.secondary
                        } else if (index == selected) {
                            colors.accent
                        } else {
                            colors.text
                        }
                    )
                    isSelected = index == selected
                    background =
                        ShelfChip.ripple(
                            context,
                            colors,
                            if (index == selected) colors.selected else android.graphics.Color.TRANSPARENT
                        )
                    if (enabled) {
                        setOnClickListener {
                            pick.accept(index)
                            changed.run()
                        }
                    }
                },
                LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(2) }
            )
        }
        return out
    }

    /** The bands, then the dials of the band picked; picking a dial runs [pick] with it in Hz. */
    fun band(
        state: radio.yl3ask.ft8yl.BandSelection.State,
        enabled: Boolean,
        pick: java.util.function.LongConsumer,
    ): View {
        val out = section()
        val shown = state.rows.getOrNull(state.shownRow())
        val focus = bandFocus
        val line =
            if (focus == null) {
                val names = state.rows.map { it.waveLength }.distinct()
                val chips =
                    names.map { name ->
                        chip(name, enabled, name == shown?.waveLength) {
                            bandFocus = name
                            slide = 1
                            rerender.run()
                        }
                    }
                row(null, *chips.toTypedArray()).also { reveal(it, chips.getOrNull(names.indexOf(shown?.waveLength))) }
            } else {
                val dials = state.rows.filter { it.waveLength == focus }
                val back =
                    chip("‹ $focus", true) {
                        bandFocus = null
                        slide = -1
                        rerender.run()
                    }
                val chips =
                    dials.map { row ->
                        chip(
                            String.format(java.util.Locale.ROOT, "%.3f", row.band / 1e6),
                            enabled,
                            row.band == shown?.band
                        ) {
                            pick.accept(row.band)
                        }.also { if (row.marked) recommend(it) }
                    }
                row(null, back, *chips.toTypedArray())
            }
        out.addView(line)
        if (slide != 0) {
            val from = slide
            slide = 0
            line.post {
                line.translationX = from * line.width / 3f
                line.alpha = 0f
                line.animate().translationX(0f).alpha(1f).setDuration(160).start()
            }
        }
        return out
    }

    /** A percent slider row (see [ShelfSlider]); a release keeps the shelf open. */
    fun slider(
        label: String,
        percent: Int,
        enabled: Boolean,
        live: Boolean,
        hold: java.util.function.Consumer<Boolean>,
        apply: java.util.function.IntConsumer,
    ): View = section().apply {
        addView(ShelfSlider.make(context, colors, label, percent, enabled, live, hold, apply, changed))
    }

    /** Marks a dial chip as the band's recommended dial with a small star before it. */
    private fun recommend(chip: TextView) {
        val star = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.mark_star)!!.mutate()
        star.setBounds(0, 0, dp(10), dp(10))
        star.setTint(chip.currentTextColor)
        chip.setCompoundDrawablesRelative(star, null, null, null)
        chip.compoundDrawablePadding = dp(4)
        chip.contentDescription = chip.text.toString() + ", recommended"
    }

    /** A connected group for a few choices (see [ShelfSegments]), spaced like a chip. */
    private fun segments(labels: List<String>, selected: Int, enabled: List<Boolean>, pick: (Int) -> Unit): View =
        ShelfSegments.make(context, labels, selected, enabled) {
            pick(it)
            changed.run()
        }.apply { layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) } }

    /** Scrolls a chip row so [chip] is in view. */
    private fun reveal(row: View, chip: View?) {
        if (chip != null) row.post { row.scrollTo(maxOf(0, chip.left - dp(48)), 0) }
    }

    fun split(panel: RadioPanelState?): View {
        val out = section()
        val state = panel?.radio
        val idle = !model.isTransmitAudioActive()
        if (state == null) {
            if (panel != null && panel.nativeNetwork) {
                out.addView(
                    row(
                        "Split",
                        chip(context.getString(R.string.radio_confirm), idle) {
                            MaterialAlertDialogBuilder(context)
                                .setMessage("Confirm that split is off on the radio for this connection.")
                                .setNegativeButton(android.R.string.cancel, null)
                                .setPositiveButton(R.string.radio_confirm) { _, _ -> model.confirmNetworkSimplex() }
                                .show()
                        }
                    )
                )
            } else {
                out.addView(note(context.getString(R.string.spectrum_vfo_connect)))
            }
            return out
        }
        val rig = state.split == RadioController.Split.ON
        val known = state.split != RadioController.Split.UNKNOWN
        val fake = !rig && known && panel.policy == RadioController.Policy.FAKE_IT
        val canRoute = panel.canSetSplit && panel.vfos.size >= 2
        val needsPair = rig && state.txVfo == 0L
        val canDisable = idle && known && (!rig || panel.canSetSplit)
        out.addView(
            row(
                "Split",
                segments(
                    listOf(
                        context.getString(R.string.radio_off),
                        context.getString(R.string.radio_rig),
                        context.getString(R.string.radio_fake)
                    ),
                    if (!known) {
                        -1
                    } else if (rig) {
                        1
                    } else if (fake) {
                        2
                    } else {
                        0
                    },
                    listOf(canDisable, idle && known && canRoute, canDisable)
                ) {
                    when (it) {
                        0 -> model.requestSimplex(panel, false)
                        1 -> if (!rig || needsPair) chooseRoute(panel, true)
                        else -> if (!fake) model.requestSimplex(panel, true)
                    }
                }
            )
        )
        val route =
            when {
                rig && (state.rxVfo == 0L || needsPair) -> context.getString(R.string.radio_choose_route)
                rig -> pair(state.rxVfo, state.txVfo)
                state.rxVfo == 0L -> "Choose RX VFO"
                else -> "RX " + name(state.rxVfo)
            }
        val showRoute = if (rig) canRoute else panel.vfos.isNotEmpty()
        out.addView(
            if (showRoute) {
                row(
                    "VFO",
                    chip("$route  ▾", idle && known) { chooseRoute(panel, rig) },
                    chip(context.getString(R.string.radio_reapply), idle) { model.requestReapplySettings() }
                )
            } else {
                row(null, chip(context.getString(R.string.radio_reapply), idle) { model.requestReapplySettings() })
            }
        )
        if (!known || needsPair || fake) {
            out.addView(
                note(
                    context.getString(
                        if (!known) {
                            R.string.radio_unknown
                        } else if (fake) {
                            R.string.radio_fake_hint
                        } else {
                            R.string.radio_route_hint
                        }
                    )
                )
            )
        }
        return out
    }

    fun transmit(panel: RadioPanelState?): View {
        val out = section()
        val state = panel?.radio
        if (state == null) {
            out.addView(note(context.getString(R.string.spectrum_vfo_connect)))
            return out
        }
        val idle = !model.isTransmitAudioActive()
        val rig = state.split == RadioController.Split.ON
        val auto = panel.automaticDial()
        val needsPair = rig && state.txVfo == 0L
        val fixed = rig && !auto && !needsPair
        val cached = panel.usesCachedTxDial()
        if (rig) {
            val chips =
                mutableListOf<View>(
                    segments(
                        listOf(context.getString(R.string.radio_fixed), context.getString(R.string.radio_center)),
                        if (auto) 1 else 0,
                        listOf(idle, idle)
                    ) {
                        if (it == 0 && auto) model.setTxPolicy(panel, RadioController.Policy.FIXED_DIAL)
                        if (it == 1 && !auto) model.setTxPolicy(panel, RadioController.Policy.CENTER_TONE)
                    }
                )
            if (fixed &&
                cached
            ) {
                chips.add(chip(context.getString(R.string.radio_refresh), idle) { model.refreshSplitDial() })
            }
            out.addView(row("TX dial", *chips.toTypedArray()))
        }
        val tone = model.ft8TransmitSignal?.mutableTxFrequency?.value
        val offset = (if (tone != null && tone > 0) tone else GeneralVariables.getBaseFrequency()).roundToInt()
        val rx = state.rxHz
        val reference = if (auto) rx else state.txHz
        if (auto) {
            val planned = RadioController.centeredDial(rx, offset.toFloat())
            out.addView(
                note(
                    context.getString(R.string.radio_planned) + " " + formatDial(planned) + ", " +
                        context.getString(R.string.radio_tone).lowercase() + " " +
                        context.getString(R.string.radio_hz, rx + offset - planned)
                )
            )
        } else if (fixed && state.txHz > 0) {
            out.addView(
                note(
                    (if (cached) context.getString(R.string.radio_cached) + ", " else "") +
                        context.getString(R.string.radio_fixed_hint)
                )
            )
        }
        if ((auto || fixed) && reference > 0) {
            out.addView(
                note(context.getString(R.string.radio_rf) + " " + formatDial(reference + offset), accent = true)
            )
        }
        return out
    }

    private fun formatDial(hz: Long) = String.format(java.util.Locale.ROOT, "%d.%06d MHz", hz / 1000000, hz % 1000000)

    private fun name(vfo: Long): String {
        if (vfo == 0L) return "—"
        return when (val name = HamlibRig.vfoName(vfo)) {
            "VFOA" -> "A"
            "VFOB" -> "B"
            else -> name
        }
    }

    private fun pair(rx: Long, tx: Long) = "RX " + name(rx) + " → TX " + name(tx)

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
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.radio_route)
            .setItems(labels.toTypedArray()) { _, index -> actions[index]() }
            .show()
    }

    companion object {
        /** Unfolds [view] from nothing to its natural height; the shelf follows the panel's height. */
        @JvmStatic
        fun unfold(view: View) {
            if (view.parent == null) return
            view.measure(
                View.MeasureSpec.makeMeasureSpec((view.parent as View).width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            animateHeight(view, 0, view.measuredHeight) {
                view.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
            }
        }

        /** Folds [view] away, then runs [done]. */
        @JvmStatic
        fun fold(view: View, done: Runnable) = animateHeight(view, view.height, 0) { done.run() }

        private fun animateHeight(view: View, from: Int, to: Int, end: () -> Unit) {
            view.layoutParams.height = from
            view.requestLayout()
            ValueAnimator.ofInt(from, to).apply {
                duration = 180
                addUpdateListener {
                    view.layoutParams.height = it.animatedValue as Int
                    view.requestLayout()
                }
                addListener(
                    object : android.animation.AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: android.animation.Animator) = end()
                    }
                )
                start()
            }
        }
    }
}
