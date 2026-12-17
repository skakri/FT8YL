package radio.yl3ask.ft8yl.ui

import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.PopupWindow
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import kotlinx.coroutines.Job
import radio.yl3ask.ft8yl.GeneralVariables
import radio.yl3ask.ft8yl.MainViewModel
import radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState

/**
 * A small panel that opens above a control in the VFO shelf, in the shelf's colour, and follows the
 * radio while it is open. A tap outside or Back closes it; the shelf stays open underneath.
 */
abstract class RadioPopover(
    private val anchor: View,
    protected val model: MainViewModel,
    private val owner: LifecycleOwner,
    private val content: View,
    surface: Int,
) : PopupWindow(content, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true) {
    private val density = anchor.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val poll =
        object : Runnable {
            override fun run() {
                model.refreshRadioPanel()
                handler.postDelayed(this, 2000)
            }
        }
    private val rerender = Observer<Any?> { render(model.radioPanel.value) }
    private var panelJob: Job? = null

    init {
        val colors = ShelfColors(anchor)
        setBackgroundDrawable(
            GradientDrawable().apply {
                setColor(surface)
                cornerRadius = 16 * density
                setStroke((1 * density).toInt(), colors.divider)
            }
        )
        elevation = 8 * density
        isOutsideTouchable = true
        content.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (isShowing && bottom - top != oldBottom - oldTop) reposition()
        }
    }

    protected abstract fun render(panel: RadioPanelState?)

    protected fun visible(view: View, show: Boolean) {
        view.visibility = if (show) View.VISIBLE else View.GONE
    }

    protected fun enabled(view: View, enable: Boolean) {
        view.isEnabled = enable
        view.alpha = if (enable) 1f else 0.5f
    }

    protected fun text(id: Int): String = anchor.context.getString(id)

    fun show() {
        render(model.radioPanel.value)
        panelJob = observe(owner, model.radioPanel) { render(it) }
        GeneralVariables.mutableBaseFrequency.observe(owner, rerender)
        model.ft8TransmitSignal?.mutableTxFrequency?.observe(owner, rerender)
        model.ft8TransmitSignal?.mutableIsTransmitting?.observe(owner, rerender)
        model.refreshRadioPanel()
        handler.postDelayed(poll, 2000)
        val spot = measure()
        showAtLocation(anchor, Gravity.NO_GRAVITY, spot[0], spot[1])
    }

    override fun dismiss() {
        handler.removeCallbacks(poll)
        panelJob?.cancel()
        GeneralVariables.mutableBaseFrequency.removeObserver(rerender)
        model.ft8TransmitSignal?.mutableTxFrequency?.removeObserver(rerender)
        model.ft8TransmitSignal?.mutableIsTransmitting?.removeObserver(rerender)
        super.dismiss()
    }

    private fun reposition() {
        val spot = measure()
        update(spot[0], spot[1], -1, -1)
    }

    private fun measure(): IntArray {
        val screen = anchor.rootView.width
        val margin = (8 * density).toInt()
        val widest = minOf(screen - 2 * margin, (320 * density).toInt())
        width = widest
        content.measure(
            View.MeasureSpec.makeMeasureSpec(widest, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val at = IntArray(2).also(anchor::getLocationOnScreen)
        return place(at[0], at[1], content.measuredWidth, content.measuredHeight, screen, margin, (4 * density).toInt())
    }

    companion object {
        /** Where the popover's top-left goes: above the anchor from its start, kept on screen. */
        @JvmStatic
        fun place(anchorLeft: Int, anchorTop: Int, width: Int, height: Int, screenWidth: Int, margin: Int, gap: Int) =
            intArrayOf(
                anchorLeft.coerceAtMost(screenWidth - width - margin).coerceAtLeast(margin),
                (anchorTop - height - gap).coerceAtLeast(margin)
            )
    }
}
