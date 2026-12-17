package radio.yl3ask.ft8yl.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/** The VFO shelf's compact chip: 12sp text on a rounded tint, 36dp tall. */
object ShelfChip {
    const val HEIGHT_DP = 36

    @JvmStatic
    fun make(
        context: Context,
        colors: ShelfColors,
        label: CharSequence,
        enabled: Boolean,
        selected: Boolean,
        action: Runnable?,
    ): TextView {
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = Math.round(value * density)
        return TextView(context).apply {
            text = label
            textSize = 12f
            gravity = Gravity.CENTER
            minHeight = dp(HEIGHT_DP)
            minimumHeight = dp(HEIGHT_DP)
            setPaddingRelative(dp(10), 0, dp(10), 0)
            setTextColor(
                if (!enabled) {
                    colors.secondary
                } else if (selected) {
                    colors.accent
                } else {
                    colors.text
                }
            )
            isSelected = selected
            if (enabled) {
                background = ripple(context, colors, if (selected) colors.selected else colors.action)
                isFocusable = true
                if (action != null) setOnClickListener { action.run() }
            }
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) }
        }
    }

    @JvmStatic
    fun ripple(context: Context, colors: ShelfColors, color: Int): RippleDrawable {
        val radius = 6 * context.resources.displayMetrics.density
        val content = GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
        }
        val mask = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = radius
        }
        return RippleDrawable(ColorStateList.valueOf(colors.selected), content, mask)
    }
}
