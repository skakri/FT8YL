package radio.yl3ask.ft8yl.ui

import android.view.View
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors

/** The VFO shelf's palette, from the theme so it reads on the bar's surface in light and dark. */
class ShelfColors(view: View) {
    @JvmField val text = MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnSurface)

    @JvmField val secondary = MaterialColors.compositeARGBWithAlpha(text, 166)

    @JvmField val accent = MaterialColors.getColor(view, androidx.appcompat.R.attr.colorPrimary)

    @JvmField val selected = MaterialColors.compositeARGBWithAlpha(accent, 56)

    @JvmField val divider = MaterialColors.compositeARGBWithAlpha(text, 31)

    /** Text that warns, on the shelf itself. */
    @JvmField val alert = MaterialColors.getColor(view, androidx.appcompat.R.attr.colorError)

    private val container = MaterialColors.getColor(view, com.google.android.material.R.attr.colorErrorContainer)
    private val light = ColorUtils.calculateLuminance(container) > 0.5

    /** The Stop TX button: a tint in both themes, as the light theme's solid red glares. */
    @JvmField val danger = if (light) ColorUtils.blendARGB(container, alert, 0.2f) else alert

    @JvmField val onDanger =
        MaterialColors.getColor(
            view,
            if (light) {
                com.google.android.material.R.attr.colorOnErrorContainer
            } else {
                com.google.android.material.R.attr.colorOnError
            }
        )

    /** The part of Stop TX the watchdog has used up. The label crosses it, so it must stay readable. */
    @JvmField val dangerSpent = if (light) container else ColorUtils.blendARGB(danger, onDanger, 0.25f)

    /** Chip background. */
    @JvmField val action = MaterialColors.compositeARGBWithAlpha(text, 20)
}
