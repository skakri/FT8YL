package radio.yl3ask.ft8yl.ui

import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.text.method.DigitsKeyListener
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import androidx.core.widget.doAfterTextChanged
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
            imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setPaddingRelative(pad + pad / 2, pad, pad + pad / 2, pad)
        }
        return box
    }

    /**
     * A field without a box, for text typed where it is shown. [changed] gets each change and [entered]
     * runs on Enter. In landscape the keyboard leaves the controls in view.
     */
    @JvmStatic
    fun inPlace(
        context: Context,
        colors: ShelfColors,
        hint: CharSequence?,
        size: Float,
        text: String,
        changed: java.util.function.Consumer<String>,
        entered: Runnable,
    ): TextInputLayout {
        val box = compact(context, hint)
        box.boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_NONE
        box.editText!!.apply {
            background = null
            setPadding(0, 0, 0, 0)
            textSize = size
            typeface = Typeface.MONOSPACE
            setTextColor(colors.text)
            setHintTextColor(colors.secondary)
            minimumHeight = (48 * resources.displayMetrics.density).roundToInt()
            gravity = Gravity.CENTER_VERTICAL
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setText(text)
            setSelection(this.text.length)
            doAfterTextChanged { changed.accept(it.toString()) }
            setOnEditorActionListener { _, _, key ->
                if (key == null || key.action == KeyEvent.ACTION_DOWN) entered.run()
                true
            }
        }
        return box
    }

    /** Turns an [inPlace] field into one for a number, its current value selected so that typing replaces it. */
    @JvmStatic
    fun numeric(field: EditText, decimal: Boolean) {
        // Both separators, as keyboards differ; the raw type only picks the keyboard.
        field.keyListener = DigitsKeyListener.getInstance(if (decimal) "0123456789.," else "0123456789")
        field.setRawInputType(
            InputType.TYPE_CLASS_NUMBER or if (decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0
        )
        field.setSelectAllOnFocus(true)
        field.selectAll()
    }

    /** Starts typing in [field]. */
    @JvmStatic
    fun open(field: EditText) {
        field.requestFocus()
        field.context
            .getSystemService(InputMethodManager::class.java)
            ?.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
    }
}
