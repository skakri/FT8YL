package radio.yl3ask.ft8yl.ui

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import kotlin.math.roundToInt
import radio.yl3ask.ft8yl.AppContext
import radio.yl3ask.ft8yl.GeneralVariables
import radio.yl3ask.ft8yl.MainViewModel
import radio.yl3ask.ft8yl.R

/**
 * The transmit controls in the tab bar's shelf, opened from the TX wing: Stop or Enable TX first,
 * then who is being called and how. It shares the shelf's panel with the VFO controls, one at a time.
 */
class TxEditor(private val model: MainViewModel, private val panel: LinearLayout, owner: LifecycleOwner) {
    private enum class Section { NONE, SEQUENCE, SLOT }

    private val colors = ShelfColors(panel)
    private val density = panel.resources.displayMetrics.density
    private val sections = RadioSections(panel.context, colors, model, {}, { render() })
    private var watchdogView: TextView? = null
    private var freeTextField: EditText? = null
    private var section = Section.NONE
    private var sectionView: View? = null
    private var unfold = false
    private var chipScroll: HorizontalScrollView? = null
    private var chipScrollX = 0

    var isShown = false
        private set

    init {
        val rerender = Observer<Any?> { render() }
        val tx = model.ft8TransmitSignal
        tx.mutableIsActivated.observe(owner, rerender)
        tx.mutableIsTransmitting.observe(owner, rerender)
        tx.mutableToCallsign.observe(owner, rerender)
        tx.mutableFunctions.observe(owner, rerender)
        tx.mutableFunctionOrder.observe(owner, rerender)
        tx.mutableSequential.observe(owner, rerender)
        model.timerSec.observe(owner) { updateWatchdog() }
    }

    private fun dp(value: Int) = (value * density).roundToInt()

    fun show() {
        isShown = true
        render()
    }

    fun hide() {
        if (!isShown) return
        hideKeyboard()
        isShown = false
        section = Section.NONE
        sectionView = null
        watchdogView = null
        freeTextField = null
        chipScroll = null
        chipScrollX = 0
        panel.removeAllViews()
    }

    private fun tx() = model.ft8TransmitSignal

    private fun armed() = tx().isActivated

    private fun freeText() = model.transitIsFreeText

    private fun render() {
        if (!isShown) return
        // Rebuilding would take the keyboard away from the free text being typed.
        if (freeTextField?.hasFocus() == true) return
        chipScroll?.let { chipScrollX = it.scrollX }
        panel.removeAllViews()
        freeTextField = null
        addToggle()
        addTarget()
        addSection()
        addChips()
    }

    /** Stop TX in red while armed or transmitting, Enable TX otherwise; the watchdog at its end. */
    private fun addToggle() {
        val armed = armed()
        val fill = if (armed) colors.danger else colors.action
        val row =
            LinearLayout(panel.context).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setPaddingRelative(dp(16), 0, dp(16), 0)
                background =
                    android.graphics.drawable.RippleDrawable(
                        android.content.res.ColorStateList.valueOf(colors.selected),
                        GradientDrawable().apply {
                            setColor(fill)
                            cornerRadius = 8 * density
                        },
                        null
                    )
                isClickable = true
                isFocusable = true
                setOnClickListener { model.toggleTransmitFromUser() }
            }
        val text = if (armed) colors.onDanger else colors.text
        row.addView(
            TextView(panel.context).apply {
                setText(TxShelfText.toggleLabel(armed))
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(text)
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        watchdogView =
            TextView(panel.context).apply {
                textSize = 12f
                setTextColor(text)
            }
        row.addView(watchdogView)
        updateWatchdog()
        panel.addView(
            row,
            LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(10), dp(12), dp(6)) }
        )
    }

    /** Who is called, at the size of a VFO dial, and the message going out to them. */
    private fun addTarget() {
        val callsign = tx().mutableToCallsign.value?.callsign
        val modifier = if (callsign == null || callsign == "CQ") AppContext.preferences().toModifier.orEmpty() else ""
        val row =
            LinearLayout(panel.context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPaddingRelative(dp(16), 0, dp(4), 0)
                minimumHeight = dp(48)
            }
        row.addView(
            TextView(panel.context).apply {
                text = "TO"
                textSize = 12f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(colors.secondary)
                minWidth = dp(46)
            }
        )
        row.addView(
            TextView(panel.context).apply {
                text = TxShelfText.target(callsign, modifier)
                textSize = 20f
                typeface = Typeface.MONOSPACE
                setTextColor(colors.text)
                maxLines = 1
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        row.addView(
            ImageButton(panel.context).apply {
                setImageResource(R.drawable.lucide_keyboard)
                imageTintList = android.content.res.ColorStateList.valueOf(colors.text)
                background = null
                contentDescription = panel.context.getString(R.string.calling_edit_target)
                setOnClickListener { editTarget() }
            },
            LinearLayout.LayoutParams(dp(48), dp(48))
        )
        panel.addView(row)
        val message = currentMessage()
        if (message.isNotEmpty()) {
            panel.addView(
                TextView(panel.context).apply {
                    text = message
                    textSize = 12f
                    typeface = Typeface.MONOSPACE
                    setTextColor(colors.secondary)
                    setPaddingRelative(dp(16 + 46), 0, dp(12), dp(6))
                }
            )
        }
    }

    private fun currentMessage(): String {
        if (freeText()) return AppContext.preferences().sotamat.orEmpty()
        return tx().functionList.firstOrNull { it.isCurrentOrder }?.functionMessage.orEmpty()
    }

    private fun editTarget() {
        val input =
            EditText(panel.context).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                filters = arrayOf(InputFilter.AllCaps())
            }
        AlertDialog
            .Builder(panel.context)
            .setTitle(R.string.html_target_callsign)
            .setView(input)
            .setPositiveButton(R.string.ok_confirmed) { _, _ ->
                val callsign = input.text.toString().trim()
                if (callsign.isNotEmpty()) model.calls.callStation(callsign)
            }.setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun addChips() {
        val row = LinearLayout(panel.context).apply { setPaddingRelative(dp(12), 0, dp(12), dp(8)) }
        val order = tx().mutableFunctionOrder.value ?: 1
        row.addView(sectionChip(TxShelfText.sequenceLabel(order, freeText()) + " ▾", Section.SEQUENCE))
        row.addView(sectionChip("Slot ${tx().sequential} ▾", Section.SLOT))
        row.addView(ShelfChip.make(panel.context, colors, "CQ", true, false) { model.calls.callCQ() })
        val scrolling =
            HorizontalScrollView(panel.context).apply {
                isHorizontalScrollBarEnabled = false
                addView(row)
            }
        panel.addView(scrolling)
        chipScroll = scrolling
        val restore = chipScrollX
        if (restore > 0) scrolling.post { scrolling.scrollTo(restore, 0) }
    }

    private fun sectionChip(label: String, which: Section) =
        ShelfChip.make(panel.context, colors, label, true, section == which) { toggleSection(which) }

    private fun toggleSection(which: Section) {
        hideKeyboard()
        freeTextField?.clearFocus()
        val open = sectionView
        if (section == which && open != null) {
            RadioSections.fold(open) {
                if (section == which) {
                    section = Section.NONE
                    render()
                }
            }
            return
        }
        section = which
        unfold = true
        render()
    }

    /** A final pick folds its section away. */
    private fun pick(action: () -> Unit) {
        action()
        toggleSection(section)
    }

    private fun addSection() {
        sectionView = null
        val view =
            when (section) {
                Section.NONE -> return

                Section.SEQUENCE -> sequence()

                Section.SLOT ->
                    sections.choices(listOf("Slot 0", "Slot 1"), tx().sequential, true) { index ->
                        pick { if (index != tx().sequential) model.calls.switchSlot() }
                    }
            }
        sectionView = view
        panel.addView(view, LinearLayout.LayoutParams(-1, if (unfold) 0 else -2))
        if (unfold) {
            unfold = false
            panel.post { RadioSections.unfold(view) }
        }
    }

    /** The six messages, then free text, which is typed in place when chosen. */
    private fun sequence(): View {
        val functions = tx().functionList.toList()
        val messages = functions.map { "TX${it.functionOrder}  ${it.functionMessage}" }
        val freeText = freeText()
        val order = tx().mutableFunctionOrder.value ?: 1
        val selected = if (freeText) messages.size else functions.indexOfFirst { it.functionOrder == order }
        val list =
            sections.list(messages + "Free text…", selected, true) { index ->
                if (index < messages.size) {
                    pick {
                        model.setTransmitIsFreeText(false)
                        tx().selectMessage(functions[index].functionOrder)
                    }
                } else {
                    model.setTransmitIsFreeText(true)
                    tx().setFreeText(AppContext.preferences().sotamat.orEmpty())
                    render()
                    freeTextField?.let { field ->
                        field.requestFocus()
                        panel.context
                            .getSystemService(InputMethodManager::class.java)
                            ?.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
                    }
                }
            }
        if (freeText) list.addView(freeTextEditor())
        return list
    }

    /** FT8 free text: up to 13 of the characters it can carry, upper case; saved as it is typed. */
    private fun freeTextEditor(): EditText {
        val field =
            EditText(panel.context).apply {
                setText(AppContext.preferences().sotamat.orEmpty())
                textSize = 14f
                typeface = Typeface.MONOSPACE
                setTextColor(colors.text)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                filters = arrayOf(InputFilter.AllCaps(), InputFilter.LengthFilter(13), FREE_TEXT_CHARACTERS)
                hint = panel.context.getString(R.string.transmit_freeText)
                setSelection(text.length)
                addTextChangedListener(
                    object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

                        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

                        override fun afterTextChanged(text: Editable) {
                            tx().setFreeText(text.toString())
                            AppContext.settings().setSotamat(text.toString())
                        }
                    }
                )
                setOnFocusChangeListener { _, focused -> if (!focused) render() }
            }
        freeTextField = field
        return field
    }

    private fun hideKeyboard() {
        val field = freeTextField ?: return
        panel.context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(field.windowToken, 0)
    }

    private fun updateWatchdog() {
        val view = watchdogView ?: return
        val left =
            TxShelfText.watchdog(
                AppContext.preferences().launchSupervision,
                GeneralVariables.launchSupervisionCount().toLong(),
                armed()
            )
        if (view.text?.toString() != left.orEmpty()) view.text = left.orEmpty()
    }

    private companion object {
        /** The characters FT8 free text carries. */
        val FREE_TEXT_CHARACTERS =
            InputFilter { source, start, end, _, _, _ ->
                val allowed = " 0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ+-./?"
                val kept = source.subSequence(start, end).filter { it.uppercaseChar() in allowed }
                if (kept.length == end - start) null else kept
            }
    }
}
