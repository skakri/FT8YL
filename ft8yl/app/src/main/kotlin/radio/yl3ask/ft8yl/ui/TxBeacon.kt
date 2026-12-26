package radio.yl3ask.ft8yl.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.content.ContextCompat
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import radio.yl3ask.ft8yl.R

private fun smooth(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

/**
 * How the TX beacon's waves move. [phase] is the way to the next wave, 0 being the still icon: they set off
 * from there, gathering speed, and slow down until they rest there again.
 */
class BeaconMotion {
    var phase = 0f
        private set

    /** 1 while TX is on, 0 while it is off, and between while it fades. */
    var colour = 0f
        private set

    /** Waves per second. */
    private var speed = 0f

    /** Settling: where it began, at what speed, how far and how long it goes, and the time since. */
    private var from = 0f
    private var fromSpeed = 0f
    private var way = 0f
    private var lasts = 0f
    private var since = 0f

    fun reset(lit: Boolean) {
        phase = 0f
        speed = 0f
        lasts = 0f
        colour = if (lit) 1f else 0f
    }

    /** Moves on by [seconds]. True while there is more to come. */
    fun step(seconds: Float, sending: Boolean, lit: Boolean): Boolean {
        val goal = if (lit) 1f else 0f
        val fade = seconds / FADE_SECONDS
        colour += (goal - colour).coerceIn(-fade, fade)
        if (sending) {
            lasts = 0f
            speed = min(1 / WAVE_SECONDS, speed + seconds / (START_SECONDS * WAVE_SECONDS))
            phase = (phase + speed * seconds) % 1
        } else if (speed > 0) {
            settle(seconds)
        }
        return sending || speed > 0 || colour != goal
    }

    private fun settle(seconds: Float) {
        if (lasts == 0f) {
            from = phase
            fromSpeed = speed
            way = ceil(phase + SHORTEST_WAY * speed * WAVE_SECONDS) - phase
            lasts = min(LONGEST_SECONDS, 2 * way / speed)
            since = 0f
        }
        since += seconds
        val t = since / lasts
        if (t >= 1) {
            phase = 0f
            speed = 0f
            lasts = 0f
            return
        }
        // A cubic from the present speed to a standstill.
        val push = fromSpeed * lasts
        phase = (from + way * t * t * (3 - 2 * t) + push * t * (1 - t) * (1 - t)) % 1
        speed = max(1e-3f, (way * 6 * t * (1 - t) + push * (1 - t) * (1 - 3 * t)) / lasts)
    }

    companion object {
        const val WAVE_SECONDS = 0.85f
        private const val START_SECONDS = 0.5f
        private const val FADE_SECONDS = 0.3f
        private const val LONGEST_SECONDS = 1.4f

        /** At full speed it needs this part of a wave to slow down in. */
        private const val SHORTEST_WAY = 0.32f
    }
}

/**
 * The TX beacon with waves that can move: circles around the dot, all of one width, in the look of the rendered
 * icons. The sizes are those of icon_transmit, whose drawing is in the YL3ASK brandbook, on its field of 24.
 * [idle] greys it while TX is off.
 */
class TxBeacon(context: Context, private val idle: ColorMatrix) {
    val motion = BeaconMotion()
    private val dot = ContextCompat.getDrawable(context, R.drawable.icon_transmit_dot)!!.mutate()
    private val face = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.beacon_wave) }
    private val side = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.beacon_wave_side) }
    private val whole = Paint()
    private val wave = Path()
    private val outer = RectF()
    private val inner = RectF()

    fun draw(canvas: Canvas, left: Float, top: Float, size: Float) {
        whole.colorFilter = if (motion.colour == 1f) null else ColorMatrixColorFilter(faded(1 - motion.colour))
        canvas.save()
        canvas.translate(left, top)
        canvas.scale(size / FIELD, size / FIELD)
        canvas.saveLayer(-1f, -2f, FIELD + 1, FIELD + 2, whole)
        for (n in STILL.size downTo 0) drawWave(canvas, STILL[0] + STEP * (n - 1 + motion.phase))
        canvas.save()
        canvas.scale(1 / DOT_SCALE, 1 / DOT_SCALE)
        dot.setBounds(0, 0, (FIELD * DOT_SCALE).toInt(), (FIELD * DOT_SCALE).toInt())
        dot.draw(canvas)
        canvas.restore()
        canvas.restore()
        canvas.restore()
    }

    private fun drawWave(canvas: Canvas, radius: Float) {
        val opacity = opacity(radius)
        if (opacity <= 0) return
        val reach = radius + WIDTH / 2
        val hollow = max(0f, radius - WIDTH / 2)
        outer.set(X - reach, Y - reach * TILT, X + reach, Y + reach * TILT)
        inner.set(X - hollow, Y - hollow * TILT, X + hollow, Y + hollow * TILT)
        wave.rewind()
        wave.arcTo(outer, -SPREAD, 2 * SPREAD, true)
        wave.arcTo(inner, SPREAD, -2 * SPREAD)
        wave.close()
        canvas.saveLayerAlpha(X - 1, outer.top - 1, outer.right + 1, outer.bottom + 1, (opacity * 255).toInt())
        canvas.translate(0f, DEPTH)
        repeat(SIDES) {
            canvas.drawPath(wave, side)
            canvas.translate(0f, -2 * DEPTH / SIDES)
        }
        canvas.drawPath(wave, face)
        canvas.restore()
    }

    /** The idle grey, [amount] of the way there. */
    private fun faded(amount: Float): ColorMatrix {
        val plain = ColorMatrix().array
        val grey = idle.array
        return ColorMatrix(FloatArray(plain.size) { plain[it] + (grey[it] - plain[it]) * amount })
    }

    companion object {
        /** Radii of the still waves. */
        val STILL = floatArrayOf(7f, 13.4f)
        const val STEP = 6.4f

        /** A wave starts out hidden behind the dot. */
        const val BIRTH = 1.9f
        private const val FIELD = 24f
        private const val X = 6f
        private const val Y = 12f
        private const val WIDTH = 2.8f
        private const val SPREAD = 42f

        /** The icons are tilted 20 degrees up: heights shrink, and the lit face stands this far above the middle. */
        private const val TILT = 0.94f
        private const val DEPTH = 0.75f
        private const val SIDES = 8
        private const val DOT_SCALE = 16f

        fun opacity(radius: Float) = smooth((radius - BIRTH) / 3.2f) * (1 - smooth((radius - STILL.last()) / 3.6f))
    }
}
