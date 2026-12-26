package radio.yl3ask.ft8yl.ui

import android.content.Context
import android.view.LayoutInflater
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import radio.yl3ask.ft8yl.R

/** A shelf row's few choices as one connected Material button group, 36dp tall like the chips. */
object ShelfSegments {
    /** Two to four short choices fit one connected group; longer lists stay scrolling chips. */
    @JvmStatic
    fun fits(labels: List<String>) = labels.size in 2..4 && labels.all { it.length <= 18 }

    /** [selected] is checked; tapping an enabled choice runs [pick] with its index. */
    @JvmStatic
    fun make(
        context: Context,
        labels: List<String>,
        selected: Int,
        enabled: List<Boolean>,
        pick: java.util.function.IntConsumer,
    ): MaterialButtonToggleGroup {
        val inflater = LayoutInflater.from(context)
        val group = inflater.inflate(R.layout.shelf_segments, null) as MaterialButtonToggleGroup
        labels.forEachIndexed { index, label ->
            val button = inflater.inflate(R.layout.shelf_segment, group, false) as MaterialButton
            button.id = android.view.View.generateViewId()
            button.text = label
            group.addView(button)
            // After adding: the group sets its buttons' enabled state from its own.
            button.isEnabled = enabled.getOrElse(index) { true }
            if (index == selected) group.check(button.id)
            button.setOnClickListener { if (button.isEnabled) pick.accept(index) }
        }
        return group
    }

    /** Less room at the sides than on the shelf, so long counts fit a list's header. */
    @JvmStatic
    fun tighten(group: MaterialButtonToggleGroup) {
        val side = Math.round(7 * group.resources.displayMetrics.density)
        for (i in 0 until group.childCount) group.getChildAt(i).setPaddingRelative(side, 0, side, 0)
    }
}
