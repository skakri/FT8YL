package radio.yl3ask.ft8yl.count

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import com.google.android.material.R.attr
import com.google.android.material.color.MaterialColors
import kotlin.math.max
import radio.yl3ask.ft8yl.R

private fun View.dp(value: Float) = value * resources.displayMetrics.density

/** One horizontal bar: the confirmed part, then the rest of the worked part, on a track of [total]. */
class ShareBar @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = RectF()
    private val outline = Path()
    private var confirmed = 0
    private var worked = 0
    private var total = 1

    fun show(confirmed: Int, worked: Int, total: Int) {
        this.confirmed = confirmed
        this.worked = worked
        this.total = max(1, total)
        invalidate()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), dp(8f).toInt())

    override fun onDraw(canvas: Canvas) {
        val radius = height / 2f
        shape.set(0f, 0f, width.toFloat(), height.toFloat())
        outline.rewind()
        outline.addRoundRect(shape, radius, radius, Path.Direction.CW)
        canvas.clipPath(outline)
        canvas.drawColor(MaterialColors.getColor(this, attr.colorSurfaceContainerHighest))
        if (worked == 0) return
        val gap = dp(2f)
        val end = max(width.toFloat() * worked / total, gap)
        val split = width.toFloat() * confirmed / total
        paint.color = context.getColor(R.color.stats_worked)
        canvas.drawRect(0f, 0f, end, height.toFloat(), paint)
        if (confirmed == 0) return
        if (confirmed < worked) {
            paint.color = MaterialColors.getColor(this, attr.colorSurfaceContainer)
            canvas.drawRect(split, 0f, split + gap, height.toFloat(), paint)
        }
        paint.color = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary)
        canvas.drawRect(0f, 0f, max(split, gap), height.toFloat(), paint)
    }
}

/** Columns over time. Tapping one selects it; tapping it again clears the selection. */
class ColumnChart(
    context: Context,
    private val values: IntArray,
    private val labels: Map<Int, String>,
    private val selected: (Int?) -> Unit,
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics)
        color = MaterialColors.getColor(this@ColumnChart, attr.colorOnSurfaceVariant)
    }
    private val column = Path()
    private val shape = RectF()
    private val peak = max(1, values.max())
    private var chosen: Int? = null
    private var touchX = 0f

    init {
        isClickable = true
        setOnClickListener {
            val index = (touchX / (width.toFloat() / values.size)).toInt().coerceIn(values.indices)
            chosen = if (chosen == index) null else index
            selected(chosen)
            invalidate()
        }
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), (dp(88f) + 2 * text.fontSpacing).toInt())

    override fun onTouchEvent(event: MotionEvent): Boolean {
        touchX = event.x
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val slot = width.toFloat() / values.size
        val top = text.fontSpacing
        val base = height - text.fontSpacing - dp(2f)
        val thick = (slot - dp(2f)).coerceIn(dp(1f), dp(24f))
        val radius = minOf(dp(4f), thick / 2)
        val highest = values.indices.maxBy { values[it] }
        for ((i, value) in values.withIndex()) {
            val middle = slot * (i + 0.5f)
            labels[i]?.let { drawLabel(canvas, it, middle, height - text.descent()) }
            if (value == 0) continue
            val y = base - max(dp(2f), (base - top) * value / peak)
            shape.set(middle - thick / 2, y, middle + thick / 2, base)
            column.rewind()
            column.addRoundRect(shape, floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f), Path.Direction.CW)
            paint.color = if (chosen == null || chosen == i) {
                MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary)
            } else {
                context.getColor(R.color.stats_worked)
            }
            canvas.drawPath(column, paint)
            if (i == (chosen ?: highest)) drawLabel(canvas, value.toString(), middle, y - text.descent())
        }
        paint.color = MaterialColors.getColor(this, attr.colorOutlineVariant)
        canvas.drawRect(0f, base, width.toFloat(), base + 1, paint)
    }

    /** Centred on [middle], kept inside the view. */
    private fun drawLabel(canvas: Canvas, label: String, middle: Float, y: Float) {
        val size = text.measureText(label)
        canvas.drawText(label, (middle - size / 2).coerceIn(0f, max(0f, width - size)), y, text)
    }
}
