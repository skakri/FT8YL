package radio.yl3ask.ft8yl.ui

import android.graphics.Color
import android.graphics.ColorMatrix
import androidx.core.graphics.ColorUtils

/** Greys an icon that is not in use on [surface], keeping some of its shading around the idle tint. */
internal fun idleGrey(idleTint: Int, surface: Int): ColorMatrix {
    val onDark = ColorUtils.calculateLuminance(surface) < 0.5
    val grey = ColorUtils.compositeColors(idleTint, surface)
    val matrix = ColorMatrix().apply { setSaturation(0f) }
    val shift = { channel: Int -> channel - SHADING * 255 * if (onDark) 0.8f else 0.35f }
    matrix.postConcat(
        ColorMatrix(
            floatArrayOf(
                SHADING, 0f, 0f, 0f, shift(Color.red(grey)),
                0f, SHADING, 0f, 0f, shift(Color.green(grey)),
                0f, 0f, SHADING, 0f, shift(Color.blue(grey)),
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    return matrix
}

/** This colour change, [amount] of the way there. */
internal fun ColorMatrix.faded(amount: Float): ColorMatrix {
    val plain = ColorMatrix().array
    val full = array
    return ColorMatrix(FloatArray(plain.size) { plain[it] + (full[it] - plain[it]) * amount })
}

private const val SHADING = 0.4f
