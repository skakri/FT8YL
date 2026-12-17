package radio.yl3ask.ft8yl.ui

import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.abs

/**
 * A shelf under the tab bar: opening it slides the whole bar up and shows [panel] beneath, in the
 * bar's surface tone so it reads as the bar growing. It covers the screen; nothing above resizes.
 * In landscape the panel is as wide as the expanded bar and the bar is [LiquidTabBar.held] open.
 * It closes on [close], a downward swipe, or a touch outside both ([dismissIfOutside]).
 */
class VfoShelf(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {
    /** The bar this shelf lifts; set before [open]. */
    var bar: LiquidTabBar? = null
        set(value) {
            field = value
            panelColor = value?.surfaceColor ?: 0
            panel.setBackgroundColor(panelColor)
        }

    /** Called once the shelf has closed, whatever closed it. */
    var onClosed: (() -> Unit)? = null

    /** Holds the shelf's content. */
    val panel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        isClickable = true
    }

    var panelColor = 0
        private set

    var isOpen = false
        private set

    private var animator: ValueAnimator? = null
    private var lift = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downY = 0f
    private var downX = 0f
    private var swiping = false

    init {
        visibility = GONE
        clipChildren = false
        addView(panel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        // The panel's height can change while open (a split dial row): keep the bar on top of it.
        panel.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (isOpen && bottom - top != oldBottom - oldTop && animator?.isRunning != true) place(1f)
        }
    }

    fun toggle() = if (isOpen) close() else open()

    fun open() {
        if (isOpen) return
        isOpen = true
        visibility = VISIBLE
        bar?.held = true
        requestLayout()
        animateTo(1f)
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        animateTo(0f)
        bar?.held = false
        onClosed?.invoke()
    }

    /** Closes the shelf when a touch starts outside it and the bar; true when it did, so the touch can be swallowed. */
    fun dismissIfOutside(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_DOWN || !isOpen) return false
        if (bar?.hits(event) == true) return false
        val origin = IntArray(2)
        panel.getLocationOnScreen(origin)
        val x = event.rawX - origin[0]
        val y = event.rawY - origin[1]
        if (x >= 0 && x < panel.width && y >= 0 && y < panel.height) return false
        close()
        return true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Landscape: as wide as the expanded bar, under it; portrait: the full width.
        val bar = bar
        val params = panel.layoutParams as LayoutParams
        if (bar != null && bar.collapsible && bar.width > 0) {
            val (left, right) = bar.expandedSpan()
            params.width = (right - left).toInt()
            params.leftMargin = left.toInt()
        } else {
            params.width = LayoutParams.MATCH_PARENT
            params.leftMargin = 0
        }
        params.gravity = Gravity.BOTTOM or Gravity.START
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (animator?.isRunning != true) place(lift)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = swipe(event) || super.onInterceptTouchEvent(event)

    override fun onTouchEvent(event: MotionEvent): Boolean = swipe(event) || super.onTouchEvent(event)

    /** A downward swipe on the panel closes the shelf; the panel's own horizontal drags pass through. */
    private fun swipe(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                swiping = false
            }

            MotionEvent.ACTION_MOVE -> {
                val dy = event.y - downY
                if (!swiping && dy > slop && dy > abs(event.x - downX)) swiping = true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (swiping) {
                    swiping = false
                    close()
                    return true
                }
            }
        }
        return swiping
    }

    private fun animateTo(target: Float) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(lift, target).apply {
            duration = 200
            interpolator = DecelerateInterpolator()
            addUpdateListener { place(it.animatedValue as Float) }
            doOnEnd { if (!isOpen) visibility = GONE }
            start()
        }
    }

    /** Positions the panel and the bar for an opening of [fraction] (0 closed, 1 open). */
    private fun place(fraction: Float) {
        lift = fraction
        val height = panel.height.toFloat()
        panel.translationY = height * (1 - fraction)
        bar?.translationY = -height * fraction
    }

    private fun ValueAnimator.doOnEnd(action: () -> Unit) {
        addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) = action()
        })
    }
}
