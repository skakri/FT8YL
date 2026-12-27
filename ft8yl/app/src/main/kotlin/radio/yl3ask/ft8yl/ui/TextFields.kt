package radio.yl3ask.ft8yl.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlin.math.roundToInt

/** Text fields built in code, as the Material outlined, dense field the layouts use. */
object TextFields {
    /** A field holding a new [TextInputEditText], reached through [TextInputLayout.getEditText]. */
    @JvmStatic
    fun make(context: Context, hint: CharSequence?): TextInputLayout {
        val box = TextInputLayout(context, null, com.google.android.material.R.attr.textInputOutlinedDenseStyle)
        box.addView(
            TextInputEditText(box.context),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        if (hint != null) box.hint = hint
        return box
    }

    /**
     * A field for the dense shelf rows: no floating label (the hint shows inside the box) and less
     * padding, so it is no taller than the plain field it replaced.
     */
    @JvmStatic
    fun compact(context: Context, hint: CharSequence?): TextInputLayout {
        val box = make(context, null)
        val pad = (8 * context.resources.displayMetrics.density).roundToInt()
        box.isHintEnabled = false
        box.editText!!.apply {
            this.hint = hint
            setPaddingRelative(pad + pad / 2, pad, pad + pad / 2, pad)
        }
        return box
    }

    /** A field without a box, for text typed where it is shown. */
    @JvmStatic
    fun bare(context: Context, hint: CharSequence?): TextInputLayout {
        val box = compact(context, hint)
        box.boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_NONE
        box.editText!!.apply {
            background = null
            setPadding(0, 0, 0, 0)
        }
        return box
    }

    /** [box] with the side padding an alert dialog's own view needs. */
    @JvmStatic
    fun inDialog(box: View): View {
        val padding = (20 * box.resources.displayMetrics.density).roundToInt()
        return FrameLayout(box.context).apply {
            setPadding(padding, padding / 2, padding, 0)
            addView(box)
        }
    }
}
