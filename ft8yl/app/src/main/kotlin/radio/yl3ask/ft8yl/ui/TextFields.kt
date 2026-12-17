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
