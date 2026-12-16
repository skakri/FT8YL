package radio.yl3ask.ft8yl.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.content.res.Configuration
import android.view.View
import android.widget.ImageButton
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
import androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.UNSET
import java.util.function.BiConsumer
import radio.yl3ask.ft8yl.R

/**
 * A list that slides over a content view and leaves the content a square, placed like the lists on
 * the other screens: below the content in portrait, rising from the bottom, and to its right in
 * landscape, sliding in from the right edge. [panel] and both buttons are children of one
 * ConstraintLayout; [covered] receives the pixels hidden along the content's right and bottom edges.
 * [overlays] float over the content; while the list is open each moves just clear of it.
 */
class SlidingListPanel(
    private val content: View,
    private val panel: View,
    private val openButton: ImageButton,
    private val closeButton: ImageButton,
    private val covered: BiConsumer<Int, Int>,
    private val overlays: List<View> = emptyList(),
) {
    private val fromBottom =
        panel.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
    private val density = panel.resources.displayMetrics.density

    var isOpen = false
        private set

    init {
        placeButtons()
        // Keep the content's own overlays (the map legend) clear of the buttons on the list's edge.
        val gap = minOf(openButton.layoutParams.width, openButton.layoutParams.height) + (16 * density).toInt()
        if (fromBottom) {
            content.setPadding(content.paddingLeft, content.paddingTop, content.paddingRight, gap)
        } else {
            content.setPadding(content.paddingLeft, content.paddingTop, gap, content.paddingBottom)
        }
        panel.visibility = View.INVISIBLE
        closeButton.visibility = View.GONE
        openButton.visibility = View.VISIBLE
        openButton.setOnClickListener { open() }
        closeButton.setOnClickListener { close() }
    }

    fun open() {
        if (isOpen) return
        isOpen = true
        val size = sizePanel()
        panel.visibility = View.VISIBLE
        moveOverlays(size)
        slide(size, true) {
            openButton.visibility = View.GONE
            covered.accept(if (fromBottom) 0 else size, if (fromBottom) size else 0)
        }.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                closeButton.visibility = View.VISIBLE
            }
        })
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        val size = if (fromBottom) panel.height else panel.width
        moveOverlays(0)
        slide(size, false) {
            closeButton.visibility = View.GONE
            covered.accept(0, 0)
        }.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                openButton.visibility = View.VISIBLE
            }
        })
    }

    /** What a square content leaves over, but at least a third, so a near-square screen still shows rows. */
    private fun sizePanel(): Int {
        val long = if (fromBottom) content.height else content.width
        val short = if (fromBottom) content.width else content.height
        val size = maxOf(long - short, long / 3)
        val params = panel.layoutParams as ConstraintLayout.LayoutParams
        params.startToStart = UNSET
        params.startToEnd = UNSET
        params.endToStart = UNSET
        params.endToEnd = PARENT_ID
        params.bottomToBottom = PARENT_ID
        if (fromBottom) {
            params.topToTop = UNSET
            params.topToBottom = UNSET
            params.startToStart = PARENT_ID
            params.width = 0
            params.height = size
        } else {
            params.width = size
            params.height = 0
        }
        panel.layoutParams = params
        return size
    }

    /** Shifts each overlay off the [size] pixels the list covers, keeping a margin; 0 puts them back. */
    private fun moveOverlays(size: Int) {
        val margin = 8 * density
        for (view in overlays) {
            if (fromBottom) {
                val edge = content.bottom - size - margin
                view.animate().translationY(if (size == 0) 0f else minOf(0f, edge - view.bottom))
            } else {
                val edge = content.right - size - margin
                view.animate().translationX(if (size == 0) 0f else minOf(0f, edge - view.right))
            }
        }
    }

    private fun slide(size: Int, show: Boolean, started: () -> Unit): ObjectAnimator {
        val hidden = (size + 10 * density)
        val slide = ObjectAnimator.ofFloat(
            panel,
            if (fromBottom) "translationY" else "translationX",
            if (show) hidden else 0f,
            if (show) 0f else hidden
        )
        // Hidden before the first frame, so a resized list does not flash in place.
        if (show) slide.setCurrentFraction(0f)
        slide.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationStart(animation: Animator) = started()
        })
        slide.start()
        return slide
    }

    /** Open on the edge the list comes from and close on the list's inner edge: centred below, low at the right. */
    private fun placeButtons() {
        val open = openButton.layoutParams as ConstraintLayout.LayoutParams
        val close = closeButton.layoutParams as ConstraintLayout.LayoutParams
        val margin = (8 * density).toInt()
        for (params in listOf(open, close)) {
            params.topToTop = UNSET
            params.topToBottom = UNSET
            params.bottomToBottom = UNSET
            params.bottomToTop = UNSET
            params.startToStart = UNSET
            params.startToEnd = UNSET
            params.endToEnd = UNSET
            params.endToStart = UNSET
            params.setMargins(0, 0, 0, 0)
            params.marginStart = 0
            params.marginEnd = 0
            // Long side along the edge the list slides from.
            val along = maxOf(params.width, params.height)
            val across = minOf(params.width, params.height)
            params.width = if (fromBottom) along else across
            params.height = if (fromBottom) across else along
        }
        if (fromBottom) {
            open.startToStart = PARENT_ID
            open.endToEnd = PARENT_ID
            open.bottomToBottom = PARENT_ID
            open.bottomMargin = margin
            close.startToStart = PARENT_ID
            close.endToEnd = PARENT_ID
            close.bottomToTop = panel.id
            openButton.setImageResource(R.drawable.lucide_chevron_up)
            closeButton.setImageResource(R.drawable.lucide_chevron_down)
        } else {
            // Low on the edge: the floating buttons sit in the middle of the right side.
            open.bottomToBottom = PARENT_ID
            open.endToEnd = PARENT_ID
            open.bottomMargin = margin
            open.marginEnd = margin
            close.bottomToBottom = PARENT_ID
            close.endToStart = panel.id
            close.bottomMargin = margin
            openButton.setImageResource(R.drawable.lucide_chevron_left)
            closeButton.setImageResource(R.drawable.lucide_chevron_right)
        }
        openButton.layoutParams = open
        closeButton.layoutParams = close
    }
}
