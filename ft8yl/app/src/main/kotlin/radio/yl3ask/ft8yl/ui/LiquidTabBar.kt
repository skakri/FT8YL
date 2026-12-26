package radio.yl3ask.ft8yl.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import com.google.android.material.color.MaterialColors
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import radio.yl3ask.ft8yl.AppContext
import radio.yl3ask.ft8yl.R
import radio.yl3ask.ft8yl.TxStatus

/**
 * The screens' tab bar: a centred pill on the bottom edge whose ends curve into the edge like liquid
 * held by surface tension. When [collapsible] (landscape) it rests as a drop showing the active tab,
 * which can be dragged along the edge; a tap stretches it into the full bar, and it shrinks back when
 * a tab is picked, the active tab or anything outside is tapped, or after [idleTimeoutMs] untouched.
 * Otherwise (portrait) it stays expanded and centred. Picks go to [onPick].
 *
 * Two wings flank it: the RX VFO frequency and mode on the left (a tap opens the VFO,
 * [onRxTap]), and the transmit state on the right, where a tap opens the transmit controls ([onTxTap])
 * while TX is enabled or transmitting. In landscape the wings hang off the drop by liquid necks
 * and move with it.
 *
 * The UTC time stands on a line of its own under the icons ([setClock]), above an open shelf.
 */
class LiquidTabBar(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private class Tab(val id: Int, val icon: Drawable, val title: CharSequence)

    private enum class Zone { NONE, PILL, RX, TX }

    private val density = resources.displayMetrics.density
    private val barHeight = 56 * density
    private val maxSlot = 40 * density
    private val minSlot = 32 * density
    private val sidePadding = 12 * density
    private val fillet = 14 * density
    private val iconSize = (22 * density).toInt()
    private val wingHeight = 44 * density
    private val wingRadius = 16 * density
    private val rxWidth = 52 * density
    private val txWidth = 40 * density
    private val wingGap = 6 * density
    private val neckHeight = 14 * density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    private val shadowSpace = 8 * density

    // The pill reads against the screen in both themes: the elevated surface tone plus a soft shadow.

    /** The bar's elevated surface tone, shared with the shelf it rises from. */
    val surfaceColor = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainer)

    private val shape = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = surfaceColor
        setShadowLayer(6 * density, 0f, -1 * density, 0x40000000)
    }
    private val transmitting = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD32F2F.toInt() }
    private val textTint = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface)
    private val idleTint = MaterialColors.compositeARGBWithAlpha(textTint, 153)

    /** Greys an icon that is not in use, keeping some of its shading around the idle tint. */
    private val idleMatrix = run {
        val onDark = ColorUtils.calculateLuminance(surfaceColor) < 0.5
        val grey = ColorUtils.compositeColors(idleTint, surfaceColor)
        val matrix = ColorMatrix().apply { setSaturation(0f) }
        val shift = { channel: Int -> channel - IDLE_SHADING * 255 * if (onDark) 0.8f else 0.35f }
        matrix.postConcat(
            ColorMatrix(
                floatArrayOf(
                    IDLE_SHADING, 0f, 0f, 0f, shift(Color.red(grey)),
                    0f, IDLE_SHADING, 0f, 0f, shift(Color.green(grey)),
                    0f, 0f, IDLE_SHADING, 0f, shift(Color.blue(grey)),
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        matrix
    }
    private val idleFilter = ColorMatrixColorFilter(idleMatrix)
    private val beacon = TxBeacon(context, idleMatrix)

    /** When the beacon last moved, 0 while it rests. */
    private var beaconMovedAt = 0L

    /** Without animations a transmission turns the tab red instead. */
    internal var animated: () -> Boolean = ValueAnimator::areAnimatorsEnabled

    /** The TX icon in one colour, for the states that must stand out. */
    private val txMark = ContextCompat.getDrawable(context, R.drawable.mark_transmit)!!.mutate()
    private val frequencyText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12 * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
        color = textTint
    }
    private val modeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10 * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
        color = idleTint
    }

    private val callersText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12 * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        color = textTint
    }

    /** What the clock adds to the bar's height; the rest of it stands in the free space under the icons. */
    private val clockHeight = 8 * density
    private val clockText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11 * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
        fontFeatureSettings = "tnum"
        color = idleTint
    }
    private val outline = Path()
    private val txOutline = Path()
    private val corner = RectF()

    private var tabs = emptyList<Tab>()
    private var active = 0
    private var progress = 0f
    private var animator: ValueAnimator? = null
    private var dropFraction = AppContext.layout().tabDrop.value
    private var rxHz = 0L
    private var rxMode = ""
    private var txStatus = TxStatus.OFF

    /** Picked tab ids; the active tab is never reported. */
    var onPick: ((Int) -> Unit)? = null

    /** The TX wing was tapped: open the transmit controls, whose first control is Stop. */
    var onTxTap: (() -> Unit)? = null

    /** The RX wing was tapped: open the VFO controls. */
    var onRxTap: (() -> Unit)? = null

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

    /** Something under the bar is open (the shelf): stay expanded and ignore the idle timeout. */
    var held = false
        set(value) {
            field = value
            if (value) {
                if (collapsible) expand()
                timer.removeCallbacks(idleCollapse)
            } else if (isExpanded) {
                restartIdle()
            }
        }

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
        changed()
    }

    /** Shows [id] as the active tab without reporting it. */
    fun setSelected(@IdRes id: Int) {
        val index = tabs.indexOfFirst { it.id == id }
        if (index < 0 || index == active) return
        active = index
        changed()
    }

    /** The confirmed receive dial; 0 hides the RX wing. */
    fun setRxHz(hz: Long) {
        if (hz == rxHz) return
        rxHz = hz
        changed()
    }

    /** The active mode shown under the frequency: FT8, FT4, or the phone modulation. */
    fun setRxMode(mode: String) {
        if (mode == rxMode) return
        rxMode = mode
        changed()
    }

    fun setTxStatus(status: TxStatus) {
        if (status == txStatus) return
        txStatus = status
        changed()
    }

    /** How many callers wait for the operator to pick one, shown under the TX icon. */
    private var callers = 0

    fun setCallers(count: Int) {
        if (count == callers) return
        callers = count
        changed()
    }

    /** The UTC time as drawn on the clock line. */
    internal var clockLabel = ""
        private set

    /** The UTC time as HH:MM:SS; called many times a second, drawn once. */
    fun setClock(time: String) {
        if (time == clockLabel) return
        clockLabel = time
        invalidate()
    }

    internal val clockCenter get() = shapeCentre
    private val clockMiddle get() = base - density

    /** The bar's size, tabs or wings changed, and [expandedSpan] with them. */
    internal var onReshaped: (() -> Unit)? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        onReshaped?.invoke()
    }

    private fun changed() {
        onReshaped?.invoke()
        access.invalidateRoot()
        invalidate()
    }

    internal val shownId: Int get() = tabs[active].id

    fun collapse() {
        if (!collapsible || !isExpanded || held) return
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
        if (event.actionMasked != MotionEvent.ACTION_DOWN || !isExpanded || !collapsible || held) return false
        if (hits(event)) return false
        collapse()
        return true
    }

    /** True when the touch lands on the drawn bar or its wings, not the empty space around them. */
    fun hits(event: MotionEvent): Boolean {
        val origin = IntArray(2)
        getLocationOnScreen(origin)
        return inside(event.rawX - origin[0], event.rawY - origin[1])
    }

    /** Left and right edges of the expanded bar with its wings, in this view's coordinates. */
    fun expandedSpan() = span(expandedCentre, expandedWidth / 2)

    /** Left and right edges of the collapsed bar with its wings, whether or not it is expanded now. */
    fun restingSpan() = span(anchorX, collapsedWidth / 2)

    private fun span(centre: Float, half: Float) =
        centre - leftReach(half) + fillet to centre + rightReach(half) - fillet

    /** Left and right edges of the strip the bar stands on. */
    internal fun stripSpan(): Pair<Float, Float> {
        if (!collapsible) return 0f to width.toFloat()
        val left = if (rxWingShown) rxLeft else shapeLeft
        val right = if (txWingShown) txRight else shapeRight
        return left to right
    }

    private fun restartIdle() {
        timer.removeCallbacks(idleCollapse)
        if (collapsible && !held) timer.postDelayed(idleCollapse, idleTimeoutMs)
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

    // Geometry. The drop is anchored at its saved place; the expanded bar grows around it, kept on screen
    // together with its wings.

    private val collapsedWidth get() = barHeight

    internal val txWingShown get() = txStatus != TxStatus.UNAVAILABLE

    /** The RX wing gives way first: it shows only while the tabs keep at least 32dp each beside it. */
    internal val rxWingShown get() = rxHz > 0 && (tabs.isEmpty() || width == 0 || slotFor(withRx = true) >= minSlot)

    internal val rxWingLabel get() = "${frequency()}\n$rxMode"

    private fun frequency() = String.format(Locale.US, "%.3f", rxHz / 1e6)

    private val usable get() = width - paddingLeft - paddingRight

    private fun slotFor(withRx: Boolean): Float {
        var room = usable - 2 * fillet - 2 * sidePadding
        if (txWingShown) room -= wingGap + txWidth
        if (withRx) room -= wingGap + rxWidth
        return room / tabs.size
    }

    /** Each tab's width: at most 40dp, narrower so the bar and its wings fit the screen. */
    private val slot get() =
        if (tabs.isEmpty() || width == 0) {
            maxSlot
        } else {
            minOf(maxSlot, slotFor(rxWingShown), (width * 0.9f - 2 * sidePadding - 2 * fillet) / tabs.size)
        }
    private val expandedWidth get() = tabs.size * slot + 2 * sidePadding
    internal val collapsedHalfExtent get() = collapsedWidth / 2 + fillet

    /** How far a body of half-width [half] plus the wing on each side reaches left and right. */
    private fun leftReach(half: Float) = half + (if (rxWingShown) wingGap + rxWidth else 0f) + fillet

    private fun rightReach(half: Float) = half + (if (txWingShown) wingGap + txWidth else 0f) + fillet

    internal val anchorX: Float get() =
        if (!collapsible) {
            middle
        } else {
            clampCentre(dropFraction * width, leftReach(collapsedWidth / 2), rightReach(collapsedWidth / 2))
        }

    private val expandedCentre get() =
        clampCentre(anchorX, leftReach(expandedWidth / 2), rightReach(expandedWidth / 2))

    /** The middle of the area clear of side insets (a landscape navigation bar or cutout, as padding). */
    private val middle get() = (paddingLeft + width - paddingRight) / 2f

    private fun clampCentre(x: Float, left: Float, right: Float): Float {
        val low = paddingLeft + left
        val high = width - paddingRight - right
        return if (low >= high) middle else x.coerceIn(low, high)
    }

    internal fun slotCenter(index: Int) = expandedCentre - expandedWidth / 2 + sidePadding + slot * (index + 0.5f)

    /**
     * How far an open shelf has lifted the bar, 0 to 1. The shelf leaves its own room for the navigation
     * bar, so the lifted bar gives up its bottom padding and stands right on the shelf.
     */
    internal var lift = 0f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** Where the drop and wings stand: on the clock line. */
    private val base get() = height - paddingBottom * (1 - lift) - clockHeight
    private val top get() = base - barHeight
    private val wingTop get() = base - wingHeight

    /** The highest drawn edge of the bar, in its parent's coordinates. */
    val visibleTop get() = y + minOf(top, wingTop)
    private val shapeWidth get() = collapsedWidth + (expandedWidth - collapsedWidth) * progress
    private val shapeCentre get() = anchorX + (expandedCentre - anchorX) * progress.coerceIn(0f, 1f)
    private val shapeLeft get() = shapeCentre - shapeWidth / 2
    private val shapeRight get() = shapeCentre + shapeWidth / 2
    private val rxRight get() = shapeLeft - wingGap
    private val rxLeft get() = rxRight - rxWidth
    private val txLeft get() = shapeRight + wingGap
    private val txRight get() = txLeft + txWidth

    internal fun rxWingCenter() = (rxLeft + rxRight) / 2

    internal fun txWingCenter() = (txLeft + txRight) / 2

    internal val dropRightEdge get() = shapeRight

    private fun zoneAt(x: Float, y: Float): Zone {
        val bottom = base
        if (txWingShown) {
            // The whole drawn wing, feet included: an emergency tap on what the user sees must count.
            if (y >= wingTop && x in (txLeft - fillet)..(txRight + if (collapsible) 0f else fillet)) return Zone.TX
            if (collapsible && y >= bottom - neckHeight && x in shapeRight..txLeft) return Zone.TX
        }
        if (rxWingShown) {
            if (y >= wingTop && x in rxLeft..rxRight) return Zone.RX
            if (collapsible && y >= bottom - neckHeight && x in rxRight..shapeLeft) return Zone.RX
        }
        if (y >= top && abs(x - shapeCentre) <= shapeWidth / 2 + fillet) return Zone.PILL
        return Zone.NONE
    }

    private fun inside(x: Float, y: Float) = zoneAt(x, y) != Zone.NONE

    private fun slotAt(x: Float): Int =
        tabs.indices.minByOrNull { abs(slotCenter(it) - x) }?.takeIf { abs(slotCenter(it) - x) <= slot / 2 } ?: -1

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = (shadowSpace + maxOf(barHeight, wingHeight) + clockHeight + paddingBottom).toInt()
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), resolveSize(height, heightMeasureSpec))
    }

    /**
     * A rounded body standing on [base], its feet flaring into the strip. A side without a foot goes
     * straight down: in landscape the strip ends at the bar's outer sides. All go clockwise.
     */
    private fun addBody(
        path: Path,
        left: Float,
        right: Float,
        top: Float,
        radius: Float,
        leftFoot: Boolean = true,
        rightFoot: Boolean = true,
    ) {
        val bottom = base
        val r = minOf(radius, (right - left) / 2)
        if (leftFoot) {
            path.moveTo(left - fillet, bottom)
            path.quadTo(left, bottom, left, bottom - fillet)
        } else {
            path.moveTo(left, bottom)
        }
        corner.set(left, top, left + 2 * r, top + 2 * r)
        path.arcTo(corner, 180f, 90f)
        corner.set(right - 2 * r, top, right, top + 2 * r)
        path.arcTo(corner, 270f, 90f)
        if (rightFoot) {
            path.lineTo(right, bottom - fillet)
            path.quadTo(right, bottom, right + fillet, bottom)
        } else {
            path.lineTo(right, bottom)
        }
        path.close()
    }

    /** A pinched band joining a wing to the drop: its top dips like a stretched liquid neck. */
    private fun addNeck(path: Path, from: Float, to: Float) {
        val bottom = base
        val rise = bottom - neckHeight
        path.moveTo(from, bottom)
        path.lineTo(from, rise)
        path.quadTo((from + to) / 2, bottom - neckHeight * 0.4f, to, rise)
        path.lineTo(to, bottom)
        path.close()
    }

    override fun onDraw(canvas: Canvas) {
        if (tabs.isEmpty()) return
        outline.reset()
        addBody(
            outline,
            shapeLeft,
            shapeRight,
            top,
            barHeight / 2,
            leftFoot = !collapsible || rxWingShown,
            rightFoot = !collapsible || txWingShown
        )
        if (rxWingShown) {
            addBody(outline, rxLeft, rxRight, wingTop, wingRadius, leftFoot = !collapsible)
            if (collapsible) addNeck(outline, rxRight - fillet, shapeLeft + fillet)
        }
        if (txWingShown) {
            addBody(outline, txLeft, txRight, wingTop, wingRadius, rightFoot = !collapsible)
            if (collapsible) addNeck(outline, shapeRight - fillet, txLeft + fillet)
        }
        // The tabs stand on a solid strip: the clock line, and the navigation bar's area under it.
        val (stripLeft, stripRight) = stripSpan()
        outline.addRect(stripLeft, base, stripRight, height.toFloat(), Path.Direction.CW)
        canvas.drawPath(outline, shape)
        if (rxWingShown) drawRx(canvas)
        if (txWingShown) drawTx(canvas)
        val clockBaseline = clockMiddle - (clockText.descent() + clockText.ascent()) / 2
        if (clockLabel.isNotEmpty()) canvas.drawText(clockLabel, clockCenter, clockBaseline, clockText)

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
            tab.icon.colorFilter = if (index == active) null else idleFilter
            tab.icon.alpha = (alpha * 255).toInt()
            tab.icon.draw(canvas)
        }
    }

    private fun drawRx(canvas: Canvas) {
        val x = rxWingCenter()
        canvas.drawText(frequency(), x, wingTop + wingHeight * 0.48f, frequencyText)
        canvas.drawText(rxMode, x, wingTop + wingHeight * 0.80f, modeText)
    }

    private fun drawTx(canvas: Canvas) {
        val left = txWingCenter() - iconSize / 2f
        // With callers below it, the icon moves up to where the RX side has its frequency.
        val top = wingTop + if (callers > 0) wingHeight * 0.38f - iconSize / 2f else (wingHeight - iconSize) / 2f
        val sending = txStatus == TxStatus.TRANSMITTING
        if (txStatus == TxStatus.EXPIRED || (sending && !animated())) {
            if (sending) {
                txOutline.reset()
                addBody(txOutline, txLeft, txRight, wingTop, wingRadius, rightFoot = !collapsible)
                canvas.drawPath(txOutline, transmitting)
            }
            txMark.setTint(if (sending) Color.WHITE else transmitting.color)
            txMark.setBounds(left.toInt(), top.toInt(), left.toInt() + iconSize, top.toInt() + iconSize)
            txMark.draw(canvas)
            beacon.motion.reset(lit = sending)
            beaconMovedAt = 0
            drawCallers(canvas, if (sending) Color.WHITE else callersText.color)
            return
        }
        drawCallers(canvas, callersText.color)
        val now = SystemClock.uptimeMillis()
        // The first frame after a rest only marks the time; a late one does not make the waves leap.
        val seconds = if (beaconMovedAt == 0L) 0f else min(now - beaconMovedAt, LONGEST_FRAME_MS) / 1000f
        val moving = beacon.motion.step(seconds, sending, lit = sending || txStatus == TxStatus.ENABLED)
        beaconMovedAt = if (moving) now else 0
        beacon.draw(canvas, left, top, iconSize.toFloat())
        if (moving) postInvalidateOnAnimation()
    }

    private fun drawCallers(canvas: Canvas, tint: Int) {
        if (callers == 0) return
        val normal = callersText.color
        callersText.color = tint
        val count = if (callers > 99) "99+" else "$callers"
        canvas.drawText(count, txWingCenter(), wingTop + wingHeight * 0.86f, callersText)
        callersText.color = normal
    }

    // Input: a drag moves the collapsed drop (from the drop or a wing); a tap expands it, picks a tab or,
    // on a wing, opens its shelf.

    private var downX = 0f
    private var downAnchor = 0f
    private var downZone = Zone.NONE
    private var dragging = false

    /** Moved past the touch slop without dragging the drop: not a tap, so it picks nothing. */
    private var slid = false

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downZone = zoneAt(event.x, event.y)
                if (downZone == Zone.NONE) return false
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
                    val half = collapsedWidth / 2
                    dropFraction = clampCentre(downAnchor + event.x - downX, leftReach(half), rightReach(half)) / width
                    invalidate()
                }
            }

            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    AppContext.layout().setTabDrop(dropFraction)
                } else if (downZone == Zone.TX && zoneAt(event.x, event.y) == Zone.TX) {
                    // A shaky press still counts; only a drag of the drop is not a TX tap.
                    txTap()
                } else if (!slid) {
                    when (downZone) {
                        Zone.TX -> txTap()

                        Zone.RX -> {
                            performClick()
                            onRxTap?.invoke()
                        }

                        Zone.PILL -> {
                            performClick()
                            tap(event.x)
                        }

                        else -> Unit
                    }
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    /** Opens the transmit controls, whatever the TX state: Stop is the first control there. */
    private fun txTap() {
        performClick()
        onTxTap?.invoke()
    }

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

    // Accessibility: each visible tab is a virtual view named after its menu title; so are the wings.

    override fun dispatchHoverEvent(event: MotionEvent) =
        access.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    override fun dispatchKeyEvent(event: KeyEvent) = access.dispatchKeyEvent(event) || super.dispatchKeyEvent(event)

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        access.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    private inner class Access : ExploreByTouchHelper(this) {
        private fun visible(): List<Int> {
            val ids = if (isExpanded) tabs.indices.toMutableList() else mutableListOf(active)
            if (rxWingShown) ids.add(0, RX_ID)
            if (txWingShown) ids.add(TX_ID)
            if (clockLabel.isNotEmpty()) ids.add(CLOCK_ID)
            return ids
        }

        private fun clockBounds(): Rect {
            val half = clockText.measureText(clockLabel) / 2
            return Rect(
                (clockCenter - half).toInt(),
                (clockMiddle - clockHeight).toInt(),
                (clockCenter + half).toInt(),
                (clockMiddle + clockHeight).toInt()
            )
        }

        override fun getVirtualViewAt(x: Float, y: Float): Int {
            if (tabs.isEmpty()) return INVALID_ID
            if (clockLabel.isNotEmpty() && clockBounds().contains(x.toInt(), y.toInt())) return CLOCK_ID
            return when (zoneAt(x, y)) {
                Zone.TX -> TX_ID
                Zone.RX -> RX_ID
                Zone.PILL -> if (isExpanded) slotAt(x).takeIf { it >= 0 } ?: INVALID_ID else active
                Zone.NONE -> INVALID_ID
            }
        }

        override fun getVisibleVirtualViews(ids: MutableList<Int>) {
            ids.addAll(visible())
        }

        override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat) {
            when (id) {
                RX_ID -> {
                    node.contentDescription = context.getString(R.string.tabbar_rx, frequency(), rxMode)
                    node.setBoundsInParent(Rect(rxLeft.toInt(), wingTop.toInt(), rxRight.toInt(), height))
                    node.addAction(
                        AccessibilityNodeInfoCompat.AccessibilityActionCompat(
                            AccessibilityNodeInfoCompat.ACTION_CLICK,
                            context.getString(R.string.tabbar_rx_open)
                        )
                    )
                }

                TX_ID -> {
                    val calling = resources.getQuantityString(R.plurals.tabbar_callers, callers, callers)
                    val state = context.getString(
                        when (txStatus) {
                            TxStatus.TRANSMITTING -> R.string.tabbar_tx_transmitting
                            TxStatus.ENABLED -> R.string.tabbar_tx_enabled
                            TxStatus.EXPIRED -> R.string.tabbar_tx_expired
                            else -> R.string.tabbar_tx_off
                        }
                    )
                    node.contentDescription = if (callers > 0) "$state, $calling" else state
                    node.setBoundsInParent(Rect(txLeft.toInt(), wingTop.toInt(), txRight.toInt(), height))
                    node.addAction(
                        AccessibilityNodeInfoCompat.AccessibilityActionCompat(
                            AccessibilityNodeInfoCompat.ACTION_CLICK,
                            context.getString(R.string.tabbar_tx_open)
                        )
                    )
                }

                CLOCK_ID -> {
                    node.contentDescription = "$clockLabel UTC"
                    node.setBoundsInParent(clockBounds())
                }

                else -> {
                    val x = if (isExpanded) slotCenter(id) else anchorX
                    val half = (slot / 2).toInt()
                    node.contentDescription = tabs.getOrNull(id)?.title ?: ""
                    node.setBoundsInParent(Rect((x - half).toInt(), top.toInt(), (x + half).toInt(), height))
                    node.isSelected = id == active
                    node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
                }
            }
        }

        override fun onPerformActionForVirtualView(id: Int, action: Int, arguments: Bundle?): Boolean {
            if (action != AccessibilityNodeInfoCompat.ACTION_CLICK || id == CLOCK_ID) return false
            when (id) {
                RX_ID -> onRxTap?.invoke()
                TX_ID -> txTap()
                else -> if (!isExpanded) expand() else pick(id)
            }
            return true
        }
    }

    internal companion object {
        private const val IDLE_SHADING = 0.4f
        private const val LONGEST_FRAME_MS = 50L
        const val RX_ID = 1000
        const val TX_ID = 1001
        const val CLOCK_ID = 1002
    }
}
