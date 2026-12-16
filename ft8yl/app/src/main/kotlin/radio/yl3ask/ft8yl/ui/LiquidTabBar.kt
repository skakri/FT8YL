package radio.yl3ask.ft8yl.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MenuInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.PopupMenu
import androidx.annotation.IdRes
import androidx.annotation.MenuRes
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import com.google.android.material.color.MaterialColors
import com.google.android.material.elevation.ElevationOverlayProvider
import kotlin.math.abs
import radio.yl3ask.ft8yl.AppContext

/**
 * The screens' tab bar: a centred pill on the bottom edge whose ends curve into the edge like liquid
 * held by surface tension. When [collapsible] (landscape) it rests as a drop showing the active tab,
 * which can be dragged along the edge; a tap stretches it into the full bar, and it shrinks back when
 * a tab is picked, the active tab or anything outside is tapped, or after [idleTimeoutMs] untouched.
 * Otherwise (portrait) it stays expanded and centred. Picks go to [onPick].
 */
class LiquidTabBar(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private class Tab(val id: Int, val icon: Drawable, val title: CharSequence)

    private val density = resources.displayMetrics.density
    private val barHeight = 56 * density
    private val maxSlot = 52 * density
    private val sidePadding = 12 * density
    private val fillet = 14 * density
    private val iconSize = (20 * density).toInt()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    private val shadowSpace = 8 * density

    // The pill reads against the screen in both themes: the elevated surface tone plus a soft shadow.
    private val shape = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ElevationOverlayProvider(context).compositeOverlayWithThemeSurfaceColorIfNeeded(8 * density)
        setShadowLayer(6 * density, 0f, -1 * density, 0x40000000)
    }
    private val activeTint = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary)
    private val idleTint = MaterialColors.compositeARGBWithAlpha(
        MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface),
        153
    )
    private val outline = Path()
    private val corner = RectF()

    private var tabs = emptyList<Tab>()
    private var active = 0
    private var progress = 0f
    private var animator: ValueAnimator? = null
    private var dropFraction = AppContext.layout().tabDrop.value

    /** Picked tab ids; the active tab is never reported. */
    var onPick: ((Int) -> Unit)? = null

    /** Rests as a draggable drop (landscape); false keeps the bar expanded and centred. */
    var collapsible = true
        set(value) {
            field = value
            animator?.cancel()
            timer.removeCallbacks(idleCollapse)
            isExpanded = !value
            progress = if (value) 0f else 1f
            invalidate()
        }

    var isExpanded = false
        private set

    /** How long the expanded bar waits for a touch before shrinking back. */
    internal var idleTimeoutMs = 30_000L

    private val timer = Handler(Looper.getMainLooper())
    private val idleCollapse = Runnable { collapse() }
    private val access = Access()

    init {
        ViewCompat.setAccessibilityDelegate(this, access)
    }

    fun setMenu(@MenuRes menu: Int) {
        val items = PopupMenu(context, this).menu
        MenuInflater(context).inflate(menu, items)
        tabs = (0 until items.size()).map { index ->
            val item = items.getItem(index)
            Tab(item.itemId, item.icon!!.mutate(), item.title ?: "")
        }
        access.invalidateRoot()
        invalidate()
    }

    /** Shows [id] as the active tab without reporting it. */
    fun setSelected(@IdRes id: Int) {
        val index = tabs.indexOfFirst { it.id == id }
        if (index < 0 || index == active) return
        active = index
        access.invalidateRoot()
        invalidate()
    }

    internal val shownId: Int get() = tabs[active].id

    fun collapse() {
        if (!collapsible || !isExpanded) return
        isExpanded = false
        timer.removeCallbacks(idleCollapse)
        animateTo(0f)
        access.invalidateRoot()
    }

    private fun expand() {
        if (isExpanded) return
        isExpanded = true
        restartIdle()
        animateTo(1f)
        access.invalidateRoot()
    }

    /** Collapses the bar when a touch starts outside it; true when it did, so the touch can be swallowed. */
    fun dismissIfOutside(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_DOWN || !isExpanded || !collapsible) return false
        val origin = IntArray(2)
        getLocationOnScreen(origin)
        if (inside(event.rawX - origin[0], event.rawY - origin[1])) return false
        collapse()
        return true
    }

    private fun restartIdle() {
        timer.removeCallbacks(idleCollapse)
        if (collapsible) timer.postDelayed(idleCollapse, idleTimeoutMs)
    }

    private fun animateTo(target: Float) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(progress, target).apply {
            duration = 280
            interpolator = if (target > 0) OvershootInterpolator(1.2f) else DecelerateInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    // Geometry. The drop is anchored at its saved place; the expanded bar grows around it, kept on screen.

    private val collapsedWidth get() = barHeight

    /** Each tab's width: 52dp, narrower when needed so the bar never takes more than 90% of the screen. */
    private val slot get() =
        if (tabs.isEmpty() || width == 0) {
            maxSlot
        } else {
            minOf(maxSlot, (width * 0.9f - 2 * sidePadding - 2 * fillet) / tabs.size)
        }
    private val expandedWidth get() = tabs.size * slot + 2 * sidePadding
    internal val collapsedHalfExtent get() = collapsedWidth / 2 + fillet

    internal val anchorX: Float get() =
        if (!collapsible) middle else clampCentre(dropFraction * width, collapsedHalfExtent)

    private val expandedCentre get() = clampCentre(anchorX, expandedWidth / 2 + fillet)

    /** The middle of the area clear of side insets (a landscape navigation bar or cutout, as padding). */
    private val middle get() = (paddingLeft + width - paddingRight) / 2f

    private fun clampCentre(x: Float, halfExtent: Float): Float {
        val low = paddingLeft + halfExtent
        val high = width - paddingRight - halfExtent
        return if (low >= high) middle else x.coerceIn(low, high)
    }

    internal fun slotCenter(index: Int) = expandedCentre - expandedWidth / 2 + sidePadding + slot * (index + 0.5f)

    private val top get() = height - paddingBottom - barHeight
    private val shapeWidth get() = collapsedWidth + (expandedWidth - collapsedWidth) * progress
    private val shapeCentre get() = anchorX + (expandedCentre - anchorX) * progress.coerceIn(0f, 1f)

    private fun inside(x: Float, y: Float): Boolean = y >= top && abs(x - shapeCentre) <= shapeWidth / 2 + fillet

    private fun slotAt(x: Float): Int =
        tabs.indices.minByOrNull { abs(slotCenter(it) - x) }?.takeIf { abs(slotCenter(it) - x) <= slot / 2 } ?: -1

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = (shadowSpace + barHeight + paddingBottom).toInt()
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), resolveSize(height, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        if (tabs.isEmpty()) return
        val w = shapeWidth
        val left = shapeCentre - w / 2
        val right = left + w
        val bottom = height.toFloat()
        val radius = minOf(barHeight / 2, w / 2)
        outline.reset()
        // Concave fillets meet the bottom edge tangentially: the surface-tension flare.
        outline.moveTo(left - fillet, bottom)
        outline.quadTo(left, bottom, left, bottom - fillet)
        corner.set(left, top, left + 2 * radius, top + 2 * radius)
        outline.arcTo(corner, 180f, 90f)
        corner.set(right - 2 * radius, top, right, top + 2 * radius)
        outline.arcTo(corner, 270f, 90f)
        outline.lineTo(right, bottom - fillet)
        outline.quadTo(right, bottom, right + fillet, bottom)
        outline.close()
        canvas.drawPath(outline, shape)

        val opened = progress.coerceIn(0f, 1f)
        val centreY = top + barHeight / 2
        tabs.forEachIndexed { index, tab ->
            val alpha = if (index == active) 1f else ((opened - 0.4f) / 0.6f).coerceIn(0f, 1f)
            if (alpha <= 0f) return@forEachIndexed
            val x = anchorX + (slotCenter(index) - anchorX) * opened
            val half = iconSize / 2
            tab.icon.setBounds(
                (x - half).toInt(),
                (centreY - half).toInt(),
                (x + half).toInt(),
                (centreY + half).toInt()
            )
            tab.icon.setTint(if (index == active) activeTint else idleTint)
            tab.icon.alpha = (alpha * 255).toInt()
            tab.icon.draw(canvas)
        }
    }

    // Input: a drag moves the collapsed drop; a tap expands it or picks a tab.

    private var downX = 0f
    private var downAnchor = 0f
    private var dragging = false

    /** Moved past the touch slop without dragging the drop: not a tap, so it picks nothing. */
    private var slid = false

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!inside(event.x, event.y)) return false
                downX = event.x
                downAnchor = anchorX
                dragging = false
                slid = false
                if (isExpanded) restartIdle()
            }

            MotionEvent.ACTION_MOVE -> {
                if (!dragging && !slid && abs(event.x - downX) > slop) {
                    if (collapsible && !isExpanded) dragging = true else slid = true
                }
                if (dragging) {
                    dropFraction = clampCentre(downAnchor + event.x - downX, collapsedHalfExtent) / width
                    invalidate()
                }
            }

            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    AppContext.layout().setTabDrop(dropFraction)
                } else if (!slid) {
                    performClick()
                    tap(event.x)
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private fun tap(x: Float) {
        // Until the bar has opened, a second tap would land on a tab the user has not seen yet.
        if (animator?.isRunning == true) return
        if (!isExpanded) {
            expand()
            return
        }
        val index = slotAt(x)
        if (index < 0) return
        pick(index)
    }

    private fun pick(index: Int) {
        if (index != active) {
            active = index
            onPick?.invoke(tabs[index].id)
        }
        collapse()
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        dropFraction = AppContext.layout().tabDrop.value
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        timer.removeCallbacks(idleCollapse)
        if (collapsible) {
            isExpanded = false
            progress = 0f
        }
        super.onDetachedFromWindow()
    }

    // Accessibility: each visible tab is a virtual view named after its menu title.

    override fun dispatchHoverEvent(event: MotionEvent) =
        access.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    override fun dispatchKeyEvent(event: KeyEvent) = access.dispatchKeyEvent(event) || super.dispatchKeyEvent(event)

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        access.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    private inner class Access : ExploreByTouchHelper(this) {
        private fun visible() = if (isExpanded) tabs.indices.toList() else listOf(active)

        override fun getVirtualViewAt(x: Float, y: Float): Int {
            if (tabs.isEmpty() || !inside(x, y)) return INVALID_ID
            return if (isExpanded) slotAt(x).takeIf { it >= 0 } ?: INVALID_ID else active
        }

        override fun getVisibleVirtualViews(ids: MutableList<Int>) {
            ids.addAll(visible())
        }

        override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat) {
            val x = if (isExpanded) slotCenter(id) else anchorX
            val half = (slot / 2).toInt()
            node.contentDescription = tabs.getOrNull(id)?.title ?: ""
            node.setBoundsInParent(Rect((x - half).toInt(), top.toInt(), (x + half).toInt(), height))
            node.isSelected = id == active
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
        }

        override fun onPerformActionForVirtualView(id: Int, action: Int, arguments: Bundle?): Boolean {
            if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false
            if (!isExpanded) expand() else pick(id)
            return true
        }
    }
}
