package radio.yl3ask.ft8yl.ui

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.provider.Settings
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.animation.doOnEnd
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import com.google.android.material.color.MaterialColors
import java.util.function.Consumer
import kotlin.math.ceil
import kotlin.math.roundToInt
import radio.yl3ask.ft8yl.AppContext
import radio.yl3ask.ft8yl.GeneralVariables
import radio.yl3ask.ft8yl.MainViewModel
import radio.yl3ask.ft8yl.R
import radio.yl3ask.ft8yl.ft8transmit.Caller
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid

/**
 * The transmit controls in the tab bar's shelf, opened from the TX wing: Stop or Enable TX first,
 * then who is being called and how. It shares the shelf's panel with the VFO controls, one at a time.
 * [pin] keeps them open until the operator unpins or closes them.
 */
class TxEditor(
    private val model: MainViewModel,
    private val panel: LinearLayout,
    owner: LifecycleOwner,
    private val pin: Consumer<Boolean>,
) {
    private enum class Section { NONE, SEQUENCE, SLOT, HUNT, LIMITS, AUDIO, TIMING, CALLSIGNS }

    private val colors = ShelfColors(panel)
    private val density = panel.resources.displayMetrics.density
    private val sections = RadioSections(panel.context, colors, model, {}, { release() })
    private var watchdogView: TextView? = null
    private var toggleLabel: TextView? = null
    private var watchdogFill: GradientDrawable? = null
    private var expiredView: View? = null
    private var toggleFill: GradientDrawable? = null
    private var toggleProgress: Drawable? = null
    private var shownArmed = false

    /** One notice slides through the big button at a time; it goes on when the shelf is redrawn. */
    private val notice =
        TextView(panel.context).apply {
            textSize = 12f
            isSingleLine = true
            includeFontPadding = false
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
    private var slide: ObjectAnimator? = null
    private var stoppedAt = 0L
    private var messageView: TextView? = null
    private var toneHint: TextView? = null

    /** What is being typed in its own place, not used until it is entered. */
    private enum class Typing { NONE, TARGET, FREE_TEXT, TONE }

    private var typing = Typing.NONE
    private var draft = ""
    private var opened = ""
    private var typedIn: EditText? = null

    /** Why what was typed was not taken; shown until it is changed. */
    private var refused: String? = null
    private var section = Section.NONE

    /** A slider is being dragged: redrawing now would end the drag. */
    private var dragging = false
    private var sectionView: View? = null
    private var unfold = false
    private val pinIcon =
        PinIcon(
            panel.context,
            idleGrey(
                MaterialColors.compositeARGBWithAlpha(colors.text, 153),
                MaterialColors.getColor(panel, com.google.android.material.R.attr.colorSurfaceContainer)
            ),
            colors.text
        )

    /** Go on, between Stop TX and the time left: 0 is closed, 1 open. It outlives the views, which are rebuilt. */
    private var goOnView: View? = null
    private var goOnOpen = 0f
    private var goOnSlide: ValueAnimator? = null
    private var goOnOffered = false
    private var chipScrollX = 0

    var isShown = false
        private set

    init {
        val rerender = Observer<Any?> { refresh() }
        val tx = model.ft8TransmitSignal
        tx.mutableIsActivated.observe(owner, rerender)
        tx.mutableIsTransmitting.observe(owner, rerender)
        tx.mutableToCallsign.observe(owner, rerender)
        tx.mutableFunctions.observe(owner, rerender)
        tx.mutableFunctionOrder.observe(owner, rerender)
        tx.mutableSequential.observe(owner, rerender)
        tx.mutableCallers.observe(owner, rerender)
        model.timerSec.observe(owner) { updateWatchdog() }
        // The operating settings shown in the sections, wherever they are changed.
        observe(owner, AppContext.settings().settings) { refresh() }
        GeneralVariables.mutableHiddenCount.observe(owner, rerender)
        GeneralVariables.mutableBaseFrequency.observe(owner, rerender)
    }

    private fun dp(value: Int) = (value * density).roundToInt()

    private var shown: List<Any?>? = null

    /** What the shelf draws from the radio's side; the transmitter re-posts it every slot. */
    private fun shownState(): List<Any?> {
        val tx = tx()
        return listOf(
            armed(),
            tx.mutableToCallsign.value?.callsign,
            tx.functionList.map { it.functionOrder to it.functionMessage },
            tx.mutableFunctionOrder.value,
            tx.sequential,
            tx.isListening,
            tx.isFinishing,
            tx.isGoingOn,
            tx.isChoosing,
            tx.mutableCallers.value,
            freeText(),
            AppContext.preferences(),
            GeneralVariables.mutableHiddenCount.value,
            GeneralVariables.getBaseFrequency()
        )
    }

    /**
     * An update from the transmitter or settings: rebuild only if something shown changed, so
     * the rows do not jump back to their selected choice every time the decode list updates.
     */
    private fun refresh() {
        if (isShown && shownState() == shown) {
            updateToggle()
            return
        }
        redrawSoon()
    }

    private val redraw = Runnable { render() }

    /**
     * Redraw once, after the current event. A control reports its change from inside its own touch,
     * and removing it there reports again: a redraw within a redraw crashes.
     */
    private fun redrawSoon() {
        panel.removeCallbacks(redraw)
        panel.post(redraw)
    }

    fun show() {
        isShown = true
        pinIcon.set(AppContext.layout().shelfPinned)
        goOnOffered = offersGoingOn()
        goOnOpen = if (goOnOffered) 1f else 0f
        render()
    }

    fun hide() {
        if (!isShown) return
        releaseFocus()
        isShown = false
        slide?.end()
        goOnSlide?.cancel()
        goOnView = null
        section = Section.NONE
        sectionView = null
        watchdogView = null
        toggleLabel = null
        watchdogFill = null
        expiredView = null
        toggleFill = null
        toggleProgress = null
        messageView = null
        toneHint = null
        chipScrollX = 0
        panel.removeAllViews()
    }

    private fun tx() = model.ft8TransmitSignal

    private fun armed() = tx().isActivated

    private fun freeText() = model.transitIsFreeText

    private fun render() {
        panel.removeCallbacks(redraw)
        if (!isShown) return
        // Rebuilding would take the keyboard away from text being typed in the shelf; the big
        // button still follows TX, in place.
        if (dragging || panel.findFocus() is EditText) {
            updateToggle()
            return
        }
        shown = shownState()
        panel.removeAllViews()
        messageView = null
        toneHint = null
        addToggle()
        addTarget()
        addCallers()
        addSection()
        addChips()
    }

    private fun goOnButton(): View {
        val label =
            TextView(panel.context).apply {
                text = "Go on"
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(colors.text)
                gravity = Gravity.CENTER
                isSingleLine = true
                setPadding(dp(10), 0, dp(10), 0)
                val shape = GradientDrawable().apply { cornerRadius = 8 * density }
                shape.setColor(colors.action)
                background = ripple(shape)
                isFocusable = true
                setOnClickListener {
                    // Not while it slides in under a finger that aims at Stop TX.
                    if (goOnOpen < 1f || !offersGoingOn()) return@setOnClickListener
                    releaseFocus()
                    model.calls.goOn()
                }
            }
        // The button keeps its width; the frame around it opens and closes.
        return FrameLayout(panel.context).apply {
            addView(label, FrameLayout.LayoutParams(dp(GO_ON_DP), -1).apply { marginStart = dp(6) })
        }
    }

    private fun drawGoOn() {
        val view = goOnView ?: return
        view.visibility = if (goOnOpen > 0f) View.VISIBLE else View.GONE
        view.layoutParams = view.layoutParams?.apply { width = (dp(GO_ON_DP + 6) * goOnOpen).roundToInt() }
    }

    /** Opens or closes Go on when the offer begins or ends. */
    private fun updateGoOn() {
        val offered = offersGoingOn()
        if (offered == goOnOffered) return
        goOnOffered = offered
        goOnSlide?.cancel()
        goOnSlide =
            ValueAnimator.ofFloat(goOnOpen, if (offered) 1f else 0f).apply {
                duration = 250
                addUpdateListener {
                    goOnOpen = it.animatedValue as Float
                    drawGoOn()
                }
                start()
            }
    }

    /** Stop or Enable TX, with the watchdog's time as the button's progress; then its countdown, and the pin. */
    private fun addToggle() {
        val fill = GradientDrawable().apply { cornerRadius = 8 * density }
        val left = GradientDrawable().apply { cornerRadius = 8 * density }
        left.setColor(colors.danger)
        val progress = ClipDrawable(left, Gravity.START, ClipDrawable.HORIZONTAL)
        val toggle =
            LinearLayout(panel.context).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setPaddingRelative(dp(16), 0, dp(12), 0)
                background = ripple(LayerDrawable(arrayOf(fill, progress)))
                isClickable = true
                isFocusable = true
                setOnClickListener { press() }
            }
        val label =
            TextView(panel.context).apply {
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
            }
        toggle.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
        val expired =
            TextView(panel.context).apply {
                textSize = 12f
                setText(R.string.watchdog_expired_short)
                setTextColor(colors.alert)
            }
        toggle.addView(expired)
        val countdownFill = GradientDrawable().apply { cornerRadius = 8 * density }
        val countdown =
            TextView(panel.context).apply {
                textSize = 14f
                fontFeatureSettings = "tnum"
                gravity = Gravity.CENTER
                minimumHeight = dp(48)
                minWidth = dp(64)
                background = ripple(countdownFill)
                isFocusable = true
                setOnClickListener {
                    model.calls.confirmPresence()
                    updateWatchdog()
                }
            }
        val pinned = AppContext.layout().shelfPinned
        pinIcon.move(pinned)
        val pinButton =
            ImageButton(panel.context).apply {
                setImageDrawable(pinIcon)
                scaleType = ImageView.ScaleType.CENTER
                background = RippleDrawable(ColorStateList.valueOf(colors.selected), null, null)
                isSelected = pinned
                contentDescription = string(if (pinned) R.string.shelf_unpin else R.string.shelf_pin)
                setOnClickListener {
                    pin.accept(!pinned)
                    release()
                }
            }
        toggleLabel = label
        toggleFill = fill
        toggleProgress = progress
        expiredView = expired
        watchdogView = countdown
        watchdogFill = countdownFill
        if (notice.visibility == View.VISIBLE) {
            for (text in listOf(label, expired)) text.translationY = -dp(NOTICE_LIFT_DP).toFloat()
        }
        updateToggle()
        val row = LinearLayout(panel.context)
        val button = FrameLayout(panel.context)
        button.addView(toggle, FrameLayout.LayoutParams(-1, -2))
        (notice.parent as? ViewGroup)?.removeView(notice)
        button.addView(notice)
        row.addView(button, LinearLayout.LayoutParams(0, -2, 1f))
        goOnView = goOnButton().also { row.addView(it, LinearLayout.LayoutParams(0, dp(48))) }
        drawGoOn()
        row.addView(countdown, LinearLayout.LayoutParams(-2, dp(48)).apply { marginStart = dp(6) })
        row.addView(pinButton, LinearLayout.LayoutParams(dp(48), dp(48)))
        panel.addView(
            row,
            LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(10), dp(12), dp(6)) }
        )
    }

    private fun ripple(content: Drawable) = RippleDrawable(ColorStateList.valueOf(colors.selected), content, null)

    /** Shows Stop or Enable for the TX state now, and remembers which one the operator sees. */
    private fun updateToggle() {
        val label = toggleLabel ?: return
        shownArmed = armed()
        toggleFill?.setColor(if (shownArmed) colors.dangerSpent else colors.action)
        label.setText(TxShelfText.toggleLabel(shownArmed))
        label.setTextColor(if (shownArmed) colors.onDanger else colors.text)
        notice.setTextColor(label.currentTextColor)
        updateHints()
        updateGoOn()
        updateWatchdog()
    }

    private fun liftToggleText(y: Float) {
        for (text in listOfNotNull(toggleLabel, expiredView)) text.animate().translationY(y).setDuration(200)
    }

    /** Slides [message] once along the bottom of the big button. False when it cannot be shown there. */
    fun slideNotice(message: String): Boolean {
        val button = notice.parent as? View
        val scale = Settings.Global.getFloat(panel.context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        if (!isShown || button == null || button.width == 0 || scale == 0f) return false
        slide?.end()
        val width = ceil(notice.paint.measureText(message)).toInt()
        notice.text = message
        notice.layoutParams =
            FrameLayout.LayoutParams(width, -2, Gravity.BOTTOM or Gravity.LEFT).apply { bottomMargin = dp(5) }
        notice.visibility = View.VISIBLE
        liftToggleText(-dp(NOTICE_LIFT_DP).toFloat())
        slide =
            ObjectAnimator.ofFloat(notice, View.TRANSLATION_X, button.width.toFloat(), -width.toFloat()).apply {
                interpolator = LinearInterpolator()
                // At reading speed, also when the phone's animations are set faster or slower.
                duration = ((button.width + width) / (NOTICE_DP_PER_S * density) * 1000 / scale).toLong()
                doOnEnd {
                    notice.visibility = View.GONE
                    liftToggleText(0f)
                }
                start()
            }
        return true
    }

    /** The lines that say what goes out, or why what was typed was not taken. */
    private fun updateHints() {
        messageView?.let { show(it, shownMessage(), if (typingAbove()) refused else null) }
        toneHint?.let { show(it, "$TONES Hz. Now ${GeneralVariables.getBaseFrequencyStr()}", refused) }
    }

    private fun show(hint: TextView, text: String, problem: String?) {
        val now = problem ?: text
        if (hint.text.toString() != now) hint.text = now
        hint.setTextColor(if (problem == null) colors.secondary else colors.alert)
    }

    /**
     * The big button acts on the label shown, never the other way: a shown Stop only stops, and keeps
     * what is being typed.
     */
    private fun press() {
        if (typing == Typing.NONE) releaseFocus()
        val now = android.os.SystemClock.uptimeMillis()
        when (TxShelfText.toggleAction(shownArmed, armed(), now - stoppedAt)) {
            TxShelfText.Toggle.STOP -> {
                stoppedAt = now
                model.calls.stop()
            }

            TxShelfText.Toggle.ENABLE -> {
                // What is typed is what goes out, or nothing does; calling a station turns TX on by itself.
                val calls = typing == Typing.TARGET && draft.isNotBlank()
                if (enter() && !calls) model.toggleTransmitFromUser()
            }

            TxShelfText.Toggle.NONE -> Unit
        }
        render()
    }

    /** Who is called, at the size of a VFO dial, and the message going out to them. */
    private fun addTarget() {
        val textShown = typing == Typing.FREE_TEXT || (freeText() && typing != Typing.TARGET)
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
                text = if (textShown) "TEXT" else "TO"
                textSize = 12f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(colors.secondary)
                minWidth = dp(46)
            }
        )
        val place = LinearLayout.LayoutParams(0, -2, 1f)
        if (typingAbove()) {
            row.addView(typingField(), place)
        } else {
            row.addView(targetText(callsign, modifier), place)
        }
        row.addView(typingButton(textShown), LinearLayout.LayoutParams(dp(48), dp(48)))
        panel.addView(row)
        val message = shownMessage()
        if (message.isNotEmpty() || typingAbove()) {
            panel.addView(
                TextView(panel.context).also { messageView = it }.apply {
                    text = message
                    textSize = 12f
                    typeface = Typeface.MONOSPACE
                    setTextColor(colors.secondary)
                    setPaddingRelative(dp(16 + 46), 0, dp(12), dp(12))
                    if (typingAbove()) accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                },
                // Closer to the callsign it belongs to than to the chips below.
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(-6) }
            )
        }
    }

    private fun targetText(callsign: String?, modifier: String) = TextView(panel.context).apply {
        text =
            when {
                freeText() -> currentMessage()
                choosing() -> "Pick a caller"
                listening() -> "Waiting for a CQ"
                else -> TxShelfText.target(callsign, modifier)
            }
        textSize = 20f
        typeface = Typeface.MONOSPACE
        setTextColor(colors.text)
        maxLines = 1
    }

    /** The keyboard starts typing; while typing, a cross leaves everything as it was. */
    private fun typingButton(textShown: Boolean) = ImageButton(panel.context).apply {
        val open = typingAbove()
        setImageResource(if (open) R.drawable.icon_close else R.drawable.icon_keyboard)
        background = null
        contentDescription =
            string(
                when {
                    open -> R.string.cancel
                    textShown -> R.string.calling_edit_free_text
                    else -> R.string.calling_edit_target
                }
            )
        setOnClickListener {
            if (open) stopTyping() else startTyping(if (textShown) Typing.FREE_TEXT else Typing.TARGET)
        }
    }

    /** The field in the place and size of what it changes. FT8 free text has up to 13 characters. */
    private fun typingField(): View {
        val text = typing == Typing.FREE_TEXT
        val hint = if (text) "Free text" else string(R.string.pl_mycall)
        val box = TextFields.inPlace(panel.context, colors, hint, 20f, draft, ::typed) { enter() }
        typedIn = box.editText
        box.editText!!.apply {
            setRawInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                    InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            )
            filters =
                if (text) {
                    arrayOf(InputFilter.AllCaps(), InputFilter.LengthFilter(13), FREE_TEXT_CHARACTERS)
                } else {
                    arrayOf(InputFilter.AllCaps())
                }
        }
        return box
    }

    /** Typing in the target's place, and not in a section. */
    private fun typingAbove() = typing == Typing.TARGET || typing == Typing.FREE_TEXT

    private fun typed(text: String) {
        draft = text
        refused = null
        updateHints()
    }

    private fun startTyping(what: Typing) {
        releaseFocus()
        typing = what
        draft =
            when (what) {
                Typing.FREE_TEXT -> AppContext.preferences().sotamat.orEmpty()
                Typing.TONE -> GeneralVariables.getBaseFrequencyStr()
                else -> ""
            }
        opened = draft
        if (what != Typing.TONE) section = Section.NONE
        render()
        typedIn?.let(TextFields::open)
    }

    private fun stopTyping() {
        releaseFocus()
        render()
    }

    /** Leaves everything as it was; false when nothing was being typed. */
    fun cancelTyping(): Boolean {
        if (typing == Typing.NONE) return false
        stopTyping()
        return true
    }

    /**
     * Uses what was typed: calls the station, makes the text the message, or sets the tone. Nothing typed
     * changes nothing. False, and typing goes on, when it cannot be used.
     */
    private fun enter(): Boolean {
        val what = typing
        val entered = draft
        if (what == Typing.NONE) return true
        val nothing = entered.isBlank() || (what == Typing.TONE && entered == opened)
        val problem =
            when {
                nothing -> null
                what == Typing.TARGET && !TxShelfText.isCallsign(entered.trim()) -> "Not a callsign"
                what == Typing.TONE && entered.toIntOrNull() !in 100..2900 -> "Type $TONES Hz"
                else -> null
            }
        if (problem != null) {
            refused = problem
            updateHints()
            return false
        }
        stopTyping()
        if (nothing) return true
        when (what) {
            Typing.TARGET -> model.calls.callStation(entered.trim())

            Typing.TONE -> model.calls.setTone(entered.toFloat())

            else -> {
                AppContext.settings().setSotamat(entered)
                model.calls.selectFreeText(entered)
            }
        }
        render()
        return true
    }

    private fun listening() = tx().isListening && !freeText()

    private fun choosing() = tx().isChoosing && !freeText()

    /** The contact is done and TX only waits in case the station asks again: the next one may be started. */
    private fun offersGoingOn() = armed() && !freeText() && tx().isFinishing && !tx().isGoingOn

    /** The line below the target: what goes out, also while something else is typed above it. */
    private fun shownMessage() = if (freeText() && !typingAbove()) "Free text" else currentMessage()

    private fun currentMessage(): String {
        if (freeText()) return AppContext.preferences().sotamat.orEmpty()
        if (choosing()) return "Waiting for you"
        if (listening()) return "Listening in both slots"
        if (offersGoingOn()) return "Done, listening if it asks again"
        val message = tx().functionList.firstOrNull { it.isCurrentOrder }?.functionMessage.orEmpty()
        return if (armed() && tx().isGoingOn) "Next: $message" else message
    }

    /** Who calls us, for the operator to pick: one tap answers. Continue CQ passes them over. */
    private fun addCallers() {
        val callers = tx().mutableCallers.value.orEmpty()
        if (callers.isEmpty()) return
        val list = LinearLayout(panel.context).apply { orientation = LinearLayout.VERTICAL }
        callers.forEach { list.addView(callerRow(it), LinearLayout.LayoutParams(-1, dp(CALLER_DP))) }
        val scrolling = ScrollView(panel.context).apply { addView(list) }
        // Half a row more shows that the list goes on.
        val height = if (callers.size > CALLERS_SHOWN) dp(CALLER_DP * CALLERS_SHOWN + CALLER_DP / 2) else -2
        panel.addView(scrolling, LinearLayout.LayoutParams(-1, height))
        if (!choosing() || !armed()) return
        val next = sections.chipRow(null, 0, sections.actionChip("Continue CQ", true) { model.calls.callCQ() })
        panel.addView(next, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(4), dp(12), dp(8)) })
    }

    private fun callerRow(caller: Caller): View {
        val myGrid = AppContext.preferences().myMaidenheadGrid
        val distance = if (caller.grid.isEmpty()) "" else MaidenheadGrid.getDistStr(myGrid, caller.grid)
        val status = TxShelfText.callerStatus(caller.status)
        val worked = caller.status == Caller.Status.WORKED

        fun cell(value: String, size: Float, tint: Int, side: Int) = TextView(panel.context).apply {
            text = value
            textSize = size
            setTextColor(tint)
            gravity = side
            isSingleLine = true
        }
        return LinearLayout(panel.context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(16), 0, dp(16), 0)
            background = ripple(ColorDrawable(Color.TRANSPARENT))
            isFocusable = true
            contentDescription =
                listOf("Answer ${caller.callsign}", "${caller.snr} dB", distance, status)
                    .filter { it.isNotEmpty() }
                    .joinToString()
            val name = cell(caller.callsign, 16f, if (worked) colors.secondary else colors.text, Gravity.START)
            name.typeface = Typeface.MONOSPACE
            addView(name, LinearLayout.LayoutParams(0, -2, 1.4f))
            addView(cell("${caller.snr} dB", 12f, colors.secondary, Gravity.END), LinearLayout.LayoutParams(dp(48), -2))
            addView(cell(distance, 12f, colors.secondary, Gravity.END), LinearLayout.LayoutParams(0, -2, 1f))
            val gain = cell(status, 12f, if (worked) colors.secondary else colors.accent, Gravity.END)
            addView(gain, LinearLayout.LayoutParams(dp(76), -2))
            setOnClickListener {
                releaseFocus()
                model.calls.callStation(caller.callsign)
            }
        }
    }

    private fun addChips() {
        val row = LinearLayout(panel.context).apply { setPaddingRelative(dp(12), 0, dp(12), dp(8)) }
        val order = tx().mutableFunctionOrder.value ?: 1
        row.addView(
            ShelfChip.make(panel.context, colors, "CQ", true, false) {
                model.calls.callCQ()
                release()
            }.apply { setTextColor(colors.accent) }
        )
        row.addView(sectionChip(TxShelfText.sequenceLabel(order, freeText()) + " ▾", Section.SEQUENCE))
        row.addView(sectionChip("Slot ${tx().sequential} ▾", Section.SLOT))
        val saved = AppContext.preferences()
        val hunt = TxShelfText.huntLabel(saved.autoFollowCQ, saved.contestMode)
        row.addView(sectionChip(hunt + " ▾", Section.HUNT))
        row.addView(sectionChip("Limits ▾", Section.LIMITS))
        row.addView(sectionChip(TxShelfText.audioLabel(GeneralVariables.getBaseFrequency()) + " ▾", Section.AUDIO))
        row.addView(sectionChip("Timing ▾", Section.TIMING))
        row.addView(sectionChip("Callsigns ▾", Section.CALLSIGNS))
        val scrolling =
            HorizontalScrollView(panel.context).apply {
                isHorizontalScrollBarEnabled = false
                addView(row)
            }
        panel.addView(scrolling)
        // Kept as it moves: a row replaced before its first frame has not been scrolled yet.
        scrolling.setOnScrollChangeListener { _, x, _, _, _ -> chipScrollX = x }
        val restore = chipScrollX
        if (restore > 0) scrolling.post { scrolling.scrollTo(restore, 0) }
    }

    private fun sectionChip(label: String, which: Section) =
        ShelfChip.make(panel.context, colors, label, true, section == which) { toggleSection(which) }

    private fun toggleSection(which: Section) {
        releaseFocus()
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

                Section.HUNT -> hunt()

                Section.LIMITS -> limits()

                Section.AUDIO -> audio()

                Section.TIMING -> timing()

                Section.CALLSIGNS -> callsigns()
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
                        model.calls.selectMessage(functions[index].functionOrder)
                    }
                } else {
                    startTyping(Typing.FREE_TEXT)
                }
            }
        return list
    }

    private fun hold(held: Boolean) {
        dragging = held
    }

    private fun labels(choices: IntChoiceAdapter) = (0 until choices.count).map { choices.label(it) }

    private fun string(id: Int) = panel.context.getString(id)

    /** Contest mode, hunting stations that call CQ and which ones, and who answers callers. */
    private fun hunt(): View {
        val saved = AppContext.preferences()
        val settings = AppContext.settings()
        val order = IntChoiceAdapter.resource(panel.context, R.array.cq_order_opt_str_array)
        val filter = IntChoiceAdapter.qsoFilters(panel.context)
        return sections.stack(
            sections.choiceRow(
                "Contest",
                R.string.auto_follow_help,
                listOf("On", "Off"),
                if (saved.contestMode) 0 else 1,
                true
            ) {
                settings.setContestMode(it == 0)
                tx().settingsChanged()
            },
            sections.choiceRow(
                "Hunt",
                R.string.auto_follow_help,
                listOf("Off", "Pounce", "Call CQ"),
                if (!saved.autoFollowCQ || saved.contestMode) {
                    0
                } else if (!saved.huntCallsCq) {
                    1
                } else {
                    2
                },
                !saved.contestMode
            ) {
                if (it != 0) settings.setHuntCallsCq(it == 2)
                settings.setAutoFollowCQ(it != 0)
                tx().settingsChanged()
            },
            sections.choiceRow(
                "Call 1st",
                R.string.auto_follow_help,
                listOf("On", "Off"),
                if (saved.callFirst && !saved.contestMode) 0 else 1,
                !saved.contestMode
            ) {
                settings.setCallFirst(it == 0)
                tx().settingsChanged()
            },
            sections.choiceRow(
                string(R.string.cqOrderOpt),
                R.string.auto_follow_help,
                labels(order),
                order.getPosition(saved.autoFollowCQOrder),
                true
            ) {
                settings.setAutoFollowCQOrder(order.getValue(it))
            },
            sections.stepRow(
                string(R.string.cqFilterOpt),
                R.string.auto_follow_help,
                labels(filter),
                filter.getPosition(saved.qsoFilterOpt),
                true,
                ::hold
            ) { settings.setQsoFilterOpt(filter.getValue(it)) }
        )
    }

    /** When transmitting ends: after a contact, without an answer, without the operator. */
    private fun limits(): View {
        val saved = AppContext.preferences()
        val settings = AppContext.settings()
        val replies = IntChoiceAdapter.replyLimits(panel.context)
        val watchdog = IntChoiceAdapter.supervision(panel.context)
        return sections.stack(
            sections.choiceRow(
                "After a contact",
                R.string.auto_follow_help,
                listOf("Stop TX", "Go on"),
                if (saved.stopAfterContact || saved.contestMode) 0 else 1,
                !saved.contestMode
            ) {
                settings.setStopAfterContact(it == 0)
            },
            sections.stepRow("No reply", R.string.no_response_help, labels(replies), saved.noReplyLimit, true, ::hold) {
                settings.setNoReplyLimit(it)
            },
            sections.stepRow(
                "Watchdog",
                R.string.launch_supervision_help,
                labels(watchdog),
                watchdog.getPosition(saved.launchSupervision),
                true,
                ::hold
            ) { settings.setLaunchSupervision(watchdog.getValue(it)) }
        )
    }

    /** The transmit tone, or following the called station's tone (RX=TX). */
    private fun audio(): View {
        val sync = AppContext.preferences().synFrequency
        val tone =
            if (typing == Typing.TONE) {
                typingTone()
            } else {
                val shown = GeneralVariables.getBaseFrequencyStr() + " Hz"
                sections.valueRow("Tone", R.string.frequency_help, shown, !sync) { startTyping(Typing.TONE) }
            }
        return sections.stack(
            tone,
            sections.choiceRow("RX=TX", R.string.frequency_help, listOf("On", "Off"), if (sync) 0 else 1, true) {
                AppContext.settings().setSynFrequency(it == 0)
                // Leaving it returns to the tone shown above.
                if (it != 0) GeneralVariables.setBaseFrequency(GeneralVariables.getBaseFrequency())
            }
        )
    }

    private fun typingTone(): View {
        val box = TextFields.inPlace(panel.context, colors, null, 14f, draft, ::typed) { enter() }
        typedIn = box.editText!!.also { TextFields.numeric(it, false) }
        val row = sections.typingRow("Tone", R.string.frequency_help, box, { enter() }, { stopTyping() })
        val hint =
            TextView(panel.context).apply {
                textSize = 12f
                setPaddingRelative(dp(54), 0, 0, dp(4))
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
        toneHint = hint
        updateHints()
        return LinearLayout(panel.context).apply {
            orientation = LinearLayout.VERTICAL
            addView(row)
            addView(hint)
        }
    }

    /** Transmit delay and PTT delay. */
    private fun timing(): View {
        val saved = AppContext.preferences()
        val settings = AppContext.settings()
        val delays = IntChoiceAdapter.delays(panel.context)
        // A value saved between or beyond the steps is one too, until the slider is moved.
        val txDelays = ((0..1500 step 50) + saved.transmitDelay).distinct().sorted()
        return sections.stack(
            sections.stepRow(
                "TX delay",
                R.string.transDelay_help,
                txDelays.map { "$it ms" },
                txDelays.indexOf(saved.transmitDelay),
                true,
                ::hold
            ) { settings.setTransmitDelay(txDelays[it]) },
            sections.stepRow("PTT", R.string.pttdelay_help, labels(delays), saved.pttDelay / 10, true, ::hold) {
                settings.setPttDelay(it * 10)
            }
        )
    }

    /** Callsigns to follow (added one at a time) and to exclude (edited as a list), and those hidden by a swipe. */
    private fun callsigns(): View {
        val hidden = GeneralVariables.mutableHiddenCount.value ?: 0
        val followBox = field(string(R.string.html_target_callsign), "")
        val follow = followBox.editText!!
        val add =
            sections.actionChip(string(R.string.add_followcallsign), true) {
                val callsign = follow.text.toString().trim().uppercase()
                if (callsign.isNotEmpty()) {
                    model.addFollowCallsign(callsign)
                    ToastMessage.show(panel.context.getString(R.string.added_followcallsign, callsign))
                    follow.setText("")
                }
            }
        val excludeBox = field("", GeneralVariables.getExcludeCallsigns())
        val exclude = excludeBox.editText!!
        exclude.addTextChangedListener(
            afterChange {
                GeneralVariables.addExcludedCallsigns(it)
                model.databaseOpr.writeConfig("excludedCallsigns", GeneralVariables.getExcludeCallsigns(), null)
            }
        )
        return sections.stack(
            sections.viewRow("Follow", R.string.add_follow_help, followBox, add),
            sections.viewRow("Exclude", R.string.excludeCallsign_help, excludeBox),
            sections.chipRow(
                null,
                0,
                sections.actionChip(panel.context.getString(R.string.clear_hidden_stations, hidden), hidden > 0) {
                    GeneralVariables.clearHiddenCallsigns()
                }
            )
        )
    }

    private fun field(hint: String, value: String) =
        TextFields.compact(panel.context, hint.ifEmpty { null }).also { box ->
            box.editText!!.run {
                setText(value)
                textSize = 14f
                setTextColor(colors.text)
                setHintTextColor(colors.secondary)
                isSingleLine = true
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                filters = arrayOf(InputFilter.AllCaps())
            }
        }

    private fun afterChange(change: (String) -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

        override fun afterTextChanged(text: Editable) = change(text.toString())
    }

    /** Typing is over once another control in the shelf is used: forget it, and drop focus and the keyboard. */
    private fun releaseFocus() {
        typing = Typing.NONE
        refused = null
        typedIn = null
        panel.findFocus()?.clearFocus()
        panel.context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(panel.windowToken, 0)
    }

    /** A control in a section was used: leave any field being typed in, and show the result. */
    private fun release() {
        releaseFocus()
        redrawSoon()
    }

    /** The time left moves on by itself, without redrawing the shelf. */
    private fun updateWatchdog() {
        val view = watchdogView ?: return
        val watchdog = tx().watchdog
        val left = watchdog.remainingMs()
        val counting = shownArmed && left > 0
        toggleProgress?.level = if (counting) (MAX_LEVEL * left / watchdog.allowedMs()).toInt() else 0
        expiredView?.visibility = if (!shownArmed && watchdog.hasExpired()) View.VISIBLE else View.GONE
        view.visibility = if (counting) View.VISIBLE else View.GONE
        if (!counting) return
        val soon = left <= TxShelfText.WATCHDOG_SOON_MS
        val text = TxShelfText.watchdog(left)
        if (view.text?.toString() != text) {
            view.text = text
            view.contentDescription = panel.context.getString(R.string.watchdog_confirm, "$text left")
        }
        watchdogFill?.setColor(if (soon) colors.danger else colors.action)
        view.setTextColor(if (soon) colors.onDanger else colors.text)
        view.typeface = if (soon) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private companion object {
        const val TONES = "100 to 2900"
        const val NOTICE_DP_PER_S = 45

        const val GO_ON_DP = 62
        const val CALLER_DP = 44
        const val CALLERS_SHOWN = 4

        /** How far the button's text moves up to make room for a notice. */
        const val NOTICE_LIFT_DP = 7

        /** A ClipDrawable's level when nothing is clipped. */
        const val MAX_LEVEL = 10_000L

        /** The characters FT8 free text carries. */
        val FREE_TEXT_CHARACTERS =
            InputFilter { source, start, end, _, _, _ ->
                val allowed = " 0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ+-./?"
                val kept = source.subSequence(start, end).filter { it.uppercaseChar() in allowed }
                if (kept.length == end - start) null else kept
            }
    }
}
