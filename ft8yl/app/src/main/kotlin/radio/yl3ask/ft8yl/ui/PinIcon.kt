package radio.yl3ask.ft8yl.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import kotlin.math.pow
import kotlin.math.roundToInt
import radio.yl3ask.ft8yl.R

/**
 * The pin that keeps a shelf open. Out, it leans over the board, greyed by [idle]; in, it stands upright and in
 * colour with its needle in the board, a line in [ground]. The sizes are those of icon_pin on its field of 24.
 */
class PinIcon(context: Context, private val idle: ColorMatrix, ground: Int) : Drawable() {
    private val pin = ContextCompat.getDrawable(context, R.drawable.icon_pin)!!.mutate()
    private val size = (FIELD * context.resources.displayMetrics.density).roundToInt()
    private val board = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ground
        strokeWidth = BOARD_WIDTH
        strokeCap = Paint.Cap.ROUND
    }
    private var goal = false
    private var slide: ValueAnimator? = null

    /** 0 is out and 1 is in. */
    var depth = 0f
        internal set(value) {
            field = value
            invalidateSelf()
        }

    /** Shows it in or out at once. */
    fun set(pinned: Boolean) {
        slide?.cancel()
        goal = pinned
        depth = if (pinned) 1f else 0f
    }

    /** Pushes it in or pulls it out, from wherever it is now. */
    fun move(pinned: Boolean) {
        if (pinned == goal) return
        goal = pinned
        slide?.cancel()
        slide =
            ValueAnimator.ofFloat(depth, if (pinned) 1f else 0f).apply {
                duration = MOVE_MS
                interpolator = LinearInterpolator()
                addUpdateListener { depth = it.animatedValue as Float }
                start()
            }
    }

    override fun draw(canvas: Canvas) {
        // One swing: it comes in from the side and straightens while it falls ever faster, so its way is a curve.
        val aside = (1 - depth / UPRIGHT_AT).coerceAtLeast(0f).pow(1.5f)
        val pushed = depth * depth
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / FIELD, bounds.height() / FIELD)
        // The board shows from where the needle touches it.
        val entered = (pushed - TOUCH) / (1 - TOUCH)
        if (entered > 0) {
            val half = entered * BOARD_REACH
            canvas.drawLine(FIELD / 2 - half, BOARD + BOARD_WIDTH / 2, FIELD / 2 + half, BOARD + BOARD_WIDTH / 2, board)
        }
        // Out, it hovers a little beyond its field, still well inside the button.
        canvas.clipRect(-FIELD, -FIELD, 2 * FIELD, BOARD)
        canvas.translate(ASIDE * aside, OUT + (IN - OUT) * pushed)
        canvas.rotate(LEAN * aside, FIELD / 2, TIP)
        canvas.scale(SCALE, SCALE, FIELD / 2, TIP)
        // Drawn at the size of its pixels, so that its bounds are whole numbers.
        canvas.scale(1 / DETAIL, 1 / DETAIL)
        pin.colorFilter = if (aside == 0f) null else ColorMatrixColorFilter(idle.faded(aside))
        pin.setBounds(0, 0, (FIELD * DETAIL).toInt(), (FIELD * DETAIL).toInt())
        pin.draw(canvas)
        canvas.restore()
    }

    override fun getIntrinsicWidth() = size

    override fun getIntrinsicHeight() = size

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        private const val MOVE_MS = 340L
        private const val FIELD = 24f
        private const val DETAIL = 4f
        private const val SCALE = 0.85f

        /** The needle's tip in icon_pin. */
        private const val TIP = 21.9f
        private const val LEAN = 28f
        private const val ASIDE = 2f

        /** It stands upright from here on, soon after the needle touches the board. */
        private const val UPRIGHT_AT = 0.7f

        /** The board's top, and how far the pin moves from its place in icon_pin to hover over it or rest on it. */
        const val BOARD = 19f
        private const val OUT = -5.8f
        private const val IN = 3.1f
        private const val TOUCH = 0.27f
        private const val BOARD_WIDTH = 1.6f
        private const val BOARD_REACH = 7.5f
    }
}
