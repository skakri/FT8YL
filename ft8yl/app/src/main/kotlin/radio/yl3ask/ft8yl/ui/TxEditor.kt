package radio.yl3ask.ft8yl.ui

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import kotlin.math.roundToInt
import radio.yl3ask.ft8yl.AppContext
import radio.yl3ask.ft8yl.GeneralVariables
import radio.yl3ask.ft8yl.MainViewModel

/**
 * The transmit controls in the tab bar's shelf, opened from the TX wing: Stop or Enable TX first,
 * then who is being called and how. It shares the shelf's panel with the VFO controls, one at a time.
 */
class TxEditor(private val model: MainViewModel, private val panel: LinearLayout, owner: LifecycleOwner) {
    private val colors = ShelfColors(panel)
    private val density = panel.resources.displayMetrics.density
    private var watchdogView: TextView? = null

    var isShown = false
        private set

    init {
        val rerender = Observer<Any?> { render() }
        val tx = model.ft8TransmitSignal
        tx.mutableIsActivated.observe(owner, rerender)
        tx.mutableIsTransmitting.observe(owner, rerender)
        model.timerSec.observe(owner) { updateWatchdog() }
    }

    private fun dp(value: Int) = (value * density).roundToInt()

    fun show() {
        isShown = true
        render()
    }

    fun hide() {
        if (!isShown) return
        isShown = false
        watchdogView = null
        panel.removeAllViews()
    }

    private fun armed() = model.ft8TransmitSignal.isActivated

    private fun render() {
        if (!isShown) return
        panel.removeAllViews()
        addToggle()
    }

    /** Stop TX in red while armed or transmitting, Enable TX otherwise; the watchdog at its end. */
    private fun addToggle() {
        val armed = armed()
        val fill = if (armed) colors.danger else colors.action
        val row =
            LinearLayout(panel.context).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setPaddingRelative(dp(16), 0, dp(16), 0)
                background =
                    android.graphics.drawable.RippleDrawable(
                        android.content.res.ColorStateList.valueOf(colors.selected),
                        GradientDrawable().apply {
                            setColor(fill)
                            cornerRadius = 8 * density
                        },
                        null
                    )
                isClickable = true
                isFocusable = true
                setOnClickListener { model.toggleTransmitFromUser() }
            }
        val text = if (armed) colors.onDanger else colors.text
        row.addView(
            TextView(panel.context).apply {
                setText(TxShelfText.toggleLabel(armed))
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(text)
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        watchdogView =
            TextView(panel.context).apply {
                textSize = 12f
                setTextColor(text)
            }
        row.addView(watchdogView)
        updateWatchdog()
        panel.addView(
            row,
            LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(10), dp(12), dp(6)) }
        )
    }

    private fun updateWatchdog() {
        val view = watchdogView ?: return
        val left =
            TxShelfText.watchdog(
                AppContext.preferences().launchSupervision,
                GeneralVariables.launchSupervisionCount().toLong(),
                armed()
            )
        if (view.text?.toString() != left.orEmpty()) view.text = left.orEmpty()
    }
}
