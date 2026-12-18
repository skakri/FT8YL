package radio.yl3ask.ft8yl.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.slider.LabelFormatter
import com.google.android.material.slider.Slider
import kotlin.math.roundToInt

/** The shelf's percent slider row: label, slider and the value, 36dp tall like the chips. */
object ShelfSlider {
    /**
     * [hold] marks a drag; [apply] runs on release, and also while dragging when [live].
     * Showing [percent] never calls [apply]. [released] runs after a release.
     */
    @JvmStatic
    fun make(
        context: Context,
        colors: ShelfColors,
        label: String,
        percent: Int,
        enabled: Boolean,
        live: Boolean,
        hold: java.util.function.Consumer<Boolean>,
        apply: java.util.function.IntConsumer,
        released: Runnable,
    ): View = build(context, colors, label, percent, 100, enabled, live, { "$it%" }, hold, apply, released)

    /**
     * A slider over the steps 0..[max] of an ordered list, showing [format] of the step (such as
     * "15 min"). The step is saved on release, or at once for a keyboard or accessibility change.
     */
    @JvmStatic
    fun steps(
        context: Context,
        colors: ShelfColors,
        label: String,
        value: Int,
        max: Int,
        enabled: Boolean,
        format: java.util.function.IntFunction<String>,
        hold: java.util.function.Consumer<Boolean>,
        apply: java.util.function.IntConsumer,
        released: Runnable,
    ): View = build(context, colors, label, value, max, enabled, false, format, hold, apply, released)

    private fun build(
        context: Context,
        colors: ShelfColors,
        label: String,
        value: Int,
        max: Int,
        enabled: Boolean,
        live: Boolean,
        format: java.util.function.IntFunction<String>,
        hold: java.util.function.Consumer<Boolean>,
        apply: java.util.function.IntConsumer,
        released: Runnable,
    ): View {
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).roundToInt()
        val readout =
            TextView(context).apply {
                text = format.apply(value)
                textSize = 12f
                setTextColor(colors.secondary)
                minWidth = dp(40)
            }
        val touching = booleanArrayOf(false)
        val slider =
            Slider(context).apply {
                valueFrom = 0f
                valueTo = max.toFloat()
                stepSize = 1f
                this.value = value.coerceIn(0, max).toFloat()
                isEnabled = enabled
                labelBehavior = LabelFormatter.LABEL_GONE
                isTickVisible = false
                trackHeight = dp(10)
                thumbHeight = dp(24)
                addOnChangeListener { _, now, fromUser ->
                    readout.text = format.apply(now.roundToInt())
                    // A key or accessibility change has no release to wait for: save it now.
                    if (fromUser && (live || !touching[0])) apply.accept(now.roundToInt())
                    if (fromUser && !touching[0]) released.run()
                }
                addOnSliderTouchListener(
                    object : Slider.OnSliderTouchListener {
                        override fun onStartTrackingTouch(slider: Slider) {
                            touching[0] = true
                            hold.accept(true)
                        }

                        override fun onStopTrackingTouch(slider: Slider) {
                            touching[0] = false
                            hold.accept(false)
                            apply.accept(slider.value.roundToInt())
                            released.run()
                        }
                    }
                )
            }
        val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        line.addView(
            TextView(context).apply {
                text = label
                textSize = 12f
                setTextColor(colors.secondary)
                minWidth = dp(54)
            }
        )
        line.addView(slider, LinearLayout.LayoutParams(0, dp(ShelfChip.HEIGHT_DP), 1f))
        line.addView(readout)
        return line
    }
}
