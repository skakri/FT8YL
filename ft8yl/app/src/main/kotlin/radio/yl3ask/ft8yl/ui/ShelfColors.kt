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

    /** The Stop TX button. */
    @JvmField val danger = MaterialColors.getColor(view, androidx.appcompat.R.attr.colorError)

    @JvmField val onDanger = MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnError)

    /** The part of Stop TX the watchdog has used up. The label crosses it, so it must stay readable. */
    @JvmField val dangerSpent =
        if (ColorUtils.calculateLuminance(onDanger) > 0.5) {
            ColorUtils.blendARGB(danger, android.graphics.Color.BLACK, 0.45f)
        } else {
            ColorUtils.blendARGB(danger, onDanger, 0.25f)
        }

    /** Chip background. */
    @JvmField val action = MaterialColors.compositeARGBWithAlpha(text, 20)
}
