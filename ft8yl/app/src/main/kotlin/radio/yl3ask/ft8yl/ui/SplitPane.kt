package radio.yl3ask.ft8yl.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import androidx.annotation.StringRes
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
import androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.UNSET
import androidx.core.animation.doOnEnd
import androidx.core.view.ViewCompat
import kotlin.math.abs
import radio.yl3ask.ft8yl.AppContext
import radio.yl3ask.ft8yl.R
import radio.yl3ask.ft8yl.settings.LayoutState

/**
 * A split window: [panel] is the pane docked to the bottom in portrait and in landscape to the right,
 * or with [dockStart] to the left. The rest of the screen is the other pane, and a divider strip
 * separates them. Dragging the divider
 * resizes the panel; dragging it below the smallest size collapses the panel against the screen edge,
 * where the divider stays, and dragging it back out reopens it. A tap on the divider collapses or
 * restores. The open state and size are kept per [name] and orientation in [LayoutState].
 *
 * [panel] is a child of a ConstraintLayout that fills the screen area being split. [room] receives
 * the pixels the panel and divider take from the start, end and bottom edges, so the other pane can
 * give way. [overlays] float over the other pane; each moves just clear of the divider.
 *
 * The default size is [defaultFraction] of the screen along the docking axis, or with 0 whatever
 * leaves the other pane a square (the tracker's map).
 */
class SplitPane(
    private val name: String,
    private val panel: View,
    @StringRes private val openLabel: Int,
    @StringRes private val closeLabel: Int,
    private val dockStart: Boolean,
    private val room: Room,
    private val overlays: List<View>,
    private val defaultFraction: Float,
    startOpen: Boolean,
) {
    private val parent = panel.parent as ConstraintLayout
    private val context: Context = panel.context
    private val fromBottom =
        context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
    private val density = context.resources.displayMetrics.density
    private val layouts = AppContext.layout()
    private val key = name + if (fromBottom) ".portrait" else ".landscape"
    private val thickness = (DIVIDER_DP * density).toInt()
    private val divider = ImageButton(context).apply {
        id = View.generateViewId()
        setBackgroundColor(DIVIDER_COLOR)
        scaleType = ImageView.ScaleType.CENTER
    }
    private var size = 0

    /** Takes the room the panel and divider need from the other pane. */
    fun interface Room {
        fun give(start: Int, end: Int, bottom: Int)
    }
    private var animation: ValueAnimator? = null

    var isOpen = false
        private set

    init {
        parent.addView(divider)
        placeDivider()
        divider.setOnTouchListener(Drag())
        // Against a screen edge the divider sits in the back-gesture zone: keep its middle for dragging.
        divider.addOnLayoutChangeListener { view, left, top, right, bottom, _, _, _, _ ->
            val reach = (GESTURE_DP * density).toInt() / 2
            val rect = if (fromBottom) {
                val middle = (right - left) / 2
                Rect(middle - reach, 0, middle + reach, bottom - top)
            } else {
                val middle = (bottom - top) / 2
                Rect(0, middle - reach, right - left, middle + reach)
            }
            ViewCompat.setSystemGestureExclusionRects(view, listOf(rect))
        }
        panel.visibility = View.GONE
        showState()
        val open = layouts.pane(key)?.open ?: startOpen
        // Sizes need the measured screen area.
        parent.post {
            if (open) {
                show(animate = false, savedSize())
            } else {
                // Dock the gone panel too, so the divider rests against the screen edge.
                resize(savedSize())
                report(0)
            }
        }
    }

    fun open() = show(animate = true, savedSize())

    fun close() {
        if (!isOpen) return
        isOpen = false
        remember()
        showState()
        report(0)
        slide(from = 0f, to = size.toFloat()) { panel.visibility = View.GONE }
    }

    private fun show(animate: Boolean, at: Int) {
        if (isOpen) return
        isOpen = true
        remember()
        panel.visibility = View.VISIBLE
        resize(at)
        showState()
        if (animate) {
            slide(from = size.toFloat(), to = 0f) {}
        } else {
            setOffset(0f)
        }
    }

    private fun remember() = layouts.setOpen(key, isOpen)

    private fun savedSize(): Int {
        val saved = layouts.pane(key)?.fraction ?: 0f
        return if (saved > 0) (saved * length()).toInt() else defaultSize()
    }

    /** The screen area's extent along the docking axis. */
    private fun length() = if (fromBottom) parent.height else parent.width

    private fun smallest() = length() / 8

    private fun defaultSize(): Int {
        if (defaultFraction > 0) return (defaultFraction * length()).toInt()
        val across = if (fromBottom) parent.width else parent.height
        return length() - across - thickness
    }

    /** Applies a size, kept between an eighth and three quarters of the screen. */
    private fun resize(requested: Int) {
        size = requested.coerceIn(smallest(), length() * 3 / 4)
        val params = panel.layoutParams as ConstraintLayout.LayoutParams
        params.topToTop = UNSET
        params.topToBottom = UNSET
        params.startToStart = UNSET
        params.startToEnd = UNSET
        params.endToStart = UNSET
        params.bottomToTop = UNSET
        params.endToEnd = UNSET
        params.bottomToBottom = PARENT_ID
        if (fromBottom) {
            params.startToStart = PARENT_ID
            params.endToEnd = PARENT_ID
            params.width = 0
            params.height = size
        } else {
            params.topToTop = PARENT_ID
            if (dockStart) params.startToStart = PARENT_ID else params.endToEnd = PARENT_ID
            params.width = size
            params.height = 0
        }
        panel.layoutParams = params
        if (isOpen) report(size)
    }

    /** Gives the other pane the room the panel ([taken] pixels) and divider need, and moves overlays clear. */
    private fun report(taken: Int) {
        val used = taken + thickness
        when {
            fromBottom -> room.give(0, 0, used)
            dockStart -> room.give(used, 0, 0)
            else -> room.give(0, used, 0)
        }
        val margin = (8 * density).toInt()
        for (view in overlays) {
            when {
                fromBottom -> view.translationY = minOf(0, parent.height - used - margin - view.bottom).toFloat()
                dockStart -> view.translationX = maxOf(0, used + margin - view.left).toFloat()
                else -> view.translationX = minOf(0, parent.width - used - margin - view.right).toFloat()
            }
        }
    }

    /** Moves panel and divider together off the docking edge by [offset] pixels. */
    private fun setOffset(offset: Float) {
        if (fromBottom) {
            panel.translationY = offset
            divider.translationY = offset
        } else {
            val toward = if (dockStart) -offset else offset
            panel.translationX = toward
            divider.translationX = toward
        }
    }

    private fun slide(from: Float, to: Float, ended: () -> Unit) {
        animation?.cancel()
        animation = ValueAnimator.ofFloat(from, to).apply {
            addUpdateListener { setOffset(it.animatedValue as Float) }
            doOnEnd {
                setOffset(0f)
                ended()
            }
            start()
        }
    }

    private fun showState() {
        divider.setImageResource(
            // Open: a grip along the divider. Collapsed: an arrow pointing where the panel comes from.
            when {
                isOpen && fromBottom -> R.drawable.lucide_ellipsis
                isOpen -> R.drawable.lucide_ellipsis_vertical
                fromBottom -> R.drawable.lucide_chevron_up
                dockStart -> R.drawable.lucide_chevron_right
                else -> R.drawable.lucide_chevron_left
            }
        )
        divider.contentDescription = context.getString(if (isOpen) closeLabel else openLabel)
    }

    /** Beside the panel's inner edge; with the panel gone, against the screen edge. */
    private fun placeDivider() {
        val params = ConstraintLayout.LayoutParams(0, 0)
        if (fromBottom) {
            params.height = thickness
            params.startToStart = PARENT_ID
            params.endToEnd = PARENT_ID
            params.bottomToTop = panel.id
        } else {
            params.width = thickness
            params.topToTop = PARENT_ID
            params.bottomToBottom = PARENT_ID
            if (dockStart) params.startToEnd = panel.id else params.endToStart = panel.id
        }
        divider.layoutParams = params
    }

    /** Dragging moves the divider; a tap collapses or restores the panel. */
    private inner class Drag : View.OnTouchListener {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var start = 0f
        private var startSize = 0
        private var requested = 0
        private var dragging = false

        private fun position(event: MotionEvent) = if (fromBottom) event.rawY else event.rawX

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    start = position(event)
                    startSize = if (isOpen) size else 0
                    dragging = false
                    view.parent.requestDisallowInterceptTouchEvent(true)
                }

                MotionEvent.ACTION_MOVE -> {
                    // Towards the other pane the panel grows.
                    val moved = if (dockStart && !fromBottom) position(event) - start else start - position(event)
                    if (!dragging && abs(moved) > slop) dragging = true
                    if (dragging) {
                        requested = startSize + moved.toInt()
                        if (!isOpen) {
                            if (requested > 0) show(animate = false, requested)
                        } else {
                            resize(requested)
                        }
                    }
                }

                MotionEvent.ACTION_UP -> {
                    view.performClick()
                    when {
                        !dragging -> if (isOpen) close() else open()

                        // Let go short of the smallest size: the panel collapses.
                        requested < smallest() -> close()

                        else -> layouts.setFraction(key, size.toFloat() / length())
                    }
                }
            }
            return true
        }
    }

    companion object {
        /** Decode and Calling share one waterfall layout, so switching tabs keeps the split. */
        const val WATERFALL = "waterfall"

        private const val DIVIDER_DP = 20f

        /** Android honours at most 200dp of gesture exclusion per edge. */
        private const val GESTURE_DP = 200f
        private const val DIVIDER_COLOR = 0xff1e262c.toInt()

        /** A [Room] that makes room by setting [view]'s start, end and bottom margins. */
        @JvmStatic
        fun margins(view: View) = Room { start, end, bottom ->
            val params = view.layoutParams as ViewGroup.MarginLayoutParams
            params.marginStart = start
            params.marginEnd = end
            params.bottomMargin = bottom
            view.layoutParams = params
        }
    }
}
