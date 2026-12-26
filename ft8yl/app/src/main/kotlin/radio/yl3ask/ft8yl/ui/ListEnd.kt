package radio.yl3ask.ft8yl.ui

import android.view.View
import androidx.core.view.isInvisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * Keeps [list] at its last row through new rows and changes of size, until the user scrolls away from it.
 * [arrow] leads back, and shows once a screenful or more lies below. Create it after the list has its adapter.
 */
class ListEnd(private val list: RecyclerView, private val arrow: View?) {
    private var following = true

    init {
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                // A layout reports 0: only a real scroll says where the user wants to be.
                if (dy != 0) following = below() == 0
                showArrow()
            }
        })
        list.adapter?.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() {
                if (count() == 0) following = true
                if (following) scroll()
                showArrow()
            }
        })
        list.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            // The waterfall or the transmit controls took room: a scroll asked for during layout would be lost.
            if (following && bottom - top != oldBottom - oldTop) list.post(::scroll)
        }
        arrow?.setOnClickListener { go() }
        scroll()
        showArrow()
    }

    /** Goes to the last row and stays there. */
    fun go() {
        following = true
        list.stopScroll()
        scroll()
        showArrow()
    }

    private fun scroll() {
        if (count() > 0) list.scrollToPosition(count() - 1)
    }

    private fun count() = list.adapter?.itemCount ?: 0

    /** Rows entirely below the screen. */
    private fun below(): Int {
        val last = (list.layoutManager as? LinearLayoutManager)?.findLastVisibleItemPosition() ?: return 0
        return if (last < 0) 0 else maxOf(0, count() - 1 - last)
    }

    // Invisible, not gone: this runs during layout, where a request for another one would be lost.
    private fun showArrow() {
        arrow?.isInvisible = following || below() < list.childCount
    }
}
