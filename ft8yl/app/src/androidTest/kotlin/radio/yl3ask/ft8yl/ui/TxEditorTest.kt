package radio.yl3ask.ft8yl.ui

import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.google.android.material.slider.Slider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import radio.yl3ask.ft8yl.AppContext
import radio.yl3ask.ft8yl.Ft8Message
import radio.yl3ask.ft8yl.GeneralVariables
import radio.yl3ask.ft8yl.MainActivity
import radio.yl3ask.ft8yl.OperatorWatchdog
import radio.yl3ask.ft8yl.R
import radio.yl3ask.ft8yl.RadioState

class TxEditorTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private lateinit var activity: MainActivity
    private lateinit var shelf: VfoShelf

    @Before
    fun setUp() {
        val context = runner.targetContext
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val deadline = SystemClock.uptimeMillis() + 20_000
        var found: MainActivity? = null
        while (found == null && SystemClock.uptimeMillis() < deadline) {
            runner.runOnMainSync {
                found = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .filterIsInstance<MainActivity>().firstOrNull()
            }
            if (found == null) SystemClock.sleep(100)
        }
        activity = found ?: error("MainActivity did not resume")
        shelf = activity.findViewById(R.id.vfoShelf)
        while (activity.radioModel().coreInitialized.value != true && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(100)
        }
        assertTrue("core did not start", activity.radioModel().coreInitialized.value == true)
    }

    @After
    fun tearDown() {
        AppContext.layout().shelfPinned = false
        if (!::shelf.isInitialized) return
        shell("input keyevent KEYCODE_WAKEUP")
        runner.runOnMainSync {
            activity.radioModel().calls.stop()
            shelf.pinned = false
            shelf.close()
        }
    }

    private fun all(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { all(view.getChildAt(it)) } else emptyList()

    private fun textView(text: String): View =
        all(shelf.panel).first { it is TextView && it.text.toString().startsWith(text) }

    /** The scrolling choice list holding [text]. */
    private fun rowWith(text: String): HorizontalScrollView {
        var view: View = textView(text)
        while (view !is HorizontalScrollView) view = view.parent as View
        return view
    }

    @Test
    fun anUnchangedUpdateLeavesTheChoiceRowsWhereTheyAre() {
        runner.runOnMainSync { activity.findViewById<LiquidTabBar>(R.id.nav_view).onTxTap?.invoke() }
        SystemClock.sleep(500)
        runner.runOnMainSync { textView("Hunt ").performClick() }
        SystemClock.sleep(300)
        lateinit var row: HorizontalScrollView
        runner.runOnMainSync {
            row = rowWith("Strong & Nearby")
            row.scrollTo(120, 0)
        }
        SystemClock.sleep(100)
        // The transmitter re-posts what it shows every slot; nothing in it changed here.
        runner.runOnMainSync {
            GeneralVariables.mutableHiddenCount.value = GeneralVariables.mutableHiddenCount.value ?: 0
        }
        SystemClock.sleep(300)
        runner.runOnMainSync {
            val now = rowWith("Strong & Nearby")
            assertSame("the row was rebuilt", row, now)
            assertEquals(120, now.scrollX)
        }
    }

    private fun touch(view: View, action: Int, part: Float) {
        val at = IntArray(2)
        view.getLocationInWindow(at)
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, action, at[0] + view.width * part, at[1] + view.height / 2f, 0)
        activity.window.decorView.dispatchTouchEvent(event)
        event.recycle()
    }

    /** Drag the slider in the row named [label] a few times, with and without the focus on it. */
    private fun dragSlider(label: String, saved: (Slider) -> Unit) {
        for ((part, focus) in listOf(0.2f to false, 0.8f to true, 0.4f to true, 0.9f to false)) {
            lateinit var slider: Slider
            runner.runOnMainSync {
                slider = sliderIn(label)
                if (focus) {
                    slider.isFocusableInTouchMode = true
                    slider.requestFocus()
                }
                touch(slider, MotionEvent.ACTION_DOWN, 0.5f)
            }
            SystemClock.sleep(50)
            runner.runOnMainSync { touch(slider, MotionEvent.ACTION_MOVE, part) }
            SystemClock.sleep(50)
            runner.runOnMainSync { touch(slider, MotionEvent.ACTION_UP, part) }
            SystemClock.sleep(300)
            runner.runOnMainSync {
                val now = sliderIn(label)
                assertEquals(slider.value, now.value)
                saved(now)
            }
        }
    }

    private fun sliderIn(label: String): Slider {
        val names = all(shelf.panel).filter { it is TextView && it.text.toString() == label }
        assertEquals("rows named $label", 1, names.size)
        return all(names.single().parent as ViewGroup).filterIsInstance<Slider>().single()
    }

    /** The VFO shelf's volume slider saves while it moves, and must survive the same drags. */
    @Test
    fun draggingTheTxLevelRedrawsOnce() {
        val before = AppContext.preferences().volume
        try {
            runner.runOnMainSync { activity.findViewById<LiquidTabBar>(R.id.nav_view).onRxTap?.invoke() }
            SystemClock.sleep(500)
            runner.runOnMainSync { textView("TX level ").performClick() }
            SystemClock.sleep(500)
            dragSlider("TX level") {
                assertEquals(it.value, AppContext.preferences().volume * 100, 0.5f)
            }
        } finally {
            AppContext.settings().setVolumePercent((before * 100).toInt())
        }
    }

    /** Letting go of a slider saves the setting and drops the focus, and each redraws the shelf. */
    @Test
    fun draggingTheWatchdogRedrawsOnce() {
        val before = AppContext.preferences().launchSupervision
        try {
            runner.runOnMainSync { activity.findViewById<LiquidTabBar>(R.id.nav_view).onTxTap?.invoke() }
            SystemClock.sleep(500)
            runner.runOnMainSync { textView("Limits").performClick() }
            SystemClock.sleep(500)
            dragSlider("Watchdog") {
                assertEquals(AppContext.preferences().launchSupervision, OperatorWatchdog.choices()[it.value.toInt()])
            }
        } finally {
            AppContext.settings().setLaunchSupervision(before)
        }
    }

    /** Stations that call us, heard in the slot we do not send in. */
    private fun hearCallers(vararg calls: String) {
        val tx = activity.radioModel().ft8TransmitSignal
        val heard = calls.mapIndexed { index, call ->
            Ft8Message(1, 0, AppContext.preferences().myCallsign, call, "JO62").apply {
                utcTime = (1 - tx.sequential) * 15_000L
                snr = -5 - 7 * index
                freq_hz = 1500f
                transmitState = RadioState.current()
                band = transmitState.band
            }
        }
        tx.remember(heard)
    }

    /** Call 1st off: callers are counted on the tab, listed in the controls, and answered by a tap. */
    @Test
    fun aTapAnswersACaller() {
        val tx = activity.radioModel().ft8TransmitSignal
        val station = AppContext.preferences().myCallsign
        try {
            AppContext.settings().setMyCallsign("N0CALL")
            AppContext.settings().setCallFirst(false)
            runner.runOnMainSync { tx.resetToCQ() }
            hearCallers("DL1ABC", "JA1XYZ")
            SystemClock.sleep(500)
            assertTrue("the controls opened by themselves", !shelf.isOpen)
            openTx(enable = true)
            assertTrue("no choice", tx.isChoosing)
            runner.runOnMainSync {
                textView("Continue CQ")
                (textView("JA1XYZ").parent as View).performClick()
            }
            SystemClock.sleep(500)
            assertEquals("JA1XYZ", tx.mutableToCallsign.value?.callsign)
            assertTrue("TX is off", tx.isActivated)
            assertEquals(listOf("DL1ABC"), tx.mutableCallers.value?.map { it.callsign })
        } finally {
            runner.runOnMainSync {
                activity.radioModel().calls.stop()
                activity.radioModel().ft8TransmitSignal.selectSlot(1 - tx.sequential) // forgets the callers
            }
            AppContext.settings().setCallFirst(true)
            AppContext.settings().setMyCallsign(station)
        }
    }

    private fun typed(): EditText? = all(shelf.panel).filterIsInstance<EditText>().firstOrNull { it.isShown }

    private fun button(name: Int): View =
        all(shelf.panel).first { it.contentDescription == activity.getString(name) && it.isShown }

    private fun click(view: () -> View) {
        runner.runOnMainSync { view().performClick() }
        SystemClock.sleep(400)
    }

    private fun type(text: String) = runner.runOnMainSync {
        val field = typed()!!
        assertTrue("cannot type at once", field.isFocused)
        field.setText(text)
    }

    private fun enter() {
        runner.runOnMainSync { typed()!!.onEditorAction(EditorInfo.IME_ACTION_GO) }
        SystemClock.sleep(400)
    }

    /** The target is typed where it is shown: Enter calls it, the cross leaves everything as it was. */
    @Test
    fun theTargetIsTypedInPlace() {
        val tx = activity.radioModel().ft8TransmitSignal
        val before = AppContext.preferences()
        try {
            AppContext.settings().setMyCallsign("N0CALL")
            AppContext.settings().setAutoFollowCQ(false)
            runner.runOnMainSync { tx.resetToCQ() }
            openTx(enable = false)
            click { button(R.string.calling_edit_target) }
            type("dl1abc")
            click { button(R.string.cancel) }
            assertEquals("the cross left the field", null, typed())
            assertEquals("CQ", tx.mutableToCallsign.value?.callsign)
            assertTrue("the cross turned TX on", !tx.isActivated)

            click { button(R.string.calling_edit_target) }
            runner.runOnMainSync { assertEquals("", typed()!!.text.toString()) }
            type(" dl1abc ")
            enter()
            assertEquals(null, typed())
            assertEquals("DL1ABC", tx.mutableToCallsign.value?.callsign)
            assertTrue("TX is off", tx.isActivated)

            // The big button takes what is in the field, and nothing typed calls nobody.
            runner.runOnMainSync { activity.radioModel().calls.stop() }
            SystemClock.sleep(300)
            click { button(R.string.calling_edit_target) }
            enter()
            assertTrue("called nobody", !tx.isActivated && typed() == null)
            click { button(R.string.calling_edit_target) }
            type("OH2XYZ")
            click { textView("Enable TX").parent as View }
            assertEquals("OH2XYZ", tx.mutableToCallsign.value?.callsign)
            assertTrue("TX is off", tx.isActivated && typed() == null)
        } finally {
            runner.runOnMainSync {
                activity.radioModel().calls.stop()
                tx.resetToCQ()
            }
            AppContext.settings().setAutoFollowCQ(before.autoFollowCQ)
            AppContext.settings().setMyCallsign(before.myCallsign)
        }
    }

    /** Free text goes out only once it is entered, never half typed. */
    @Test
    fun freeTextIsTypedInPlace() {
        val tx = activity.radioModel().ft8TransmitSignal
        val before = AppContext.preferences().sotamat
        try {
            AppContext.settings().setSotamat("OLD TEXT")
            runner.runOnMainSync { tx.resetToCQ() }
            openTx(enable = false)
            val open = {
                click { textView("TX6") }
                click { textView("Free text…") }
            }
            open()
            runner.runOnMainSync { assertEquals("OLD TEXT", typed()!!.text.toString()) }
            type("half")
            assertTrue(
                "used before it was entered",
                !tx.isTransmitFreeText && AppContext.preferences().sotamat == "OLD TEXT"
            )
            click { button(R.string.cancel) }
            assertTrue("the cross chose it", !tx.isTransmitFreeText && AppContext.preferences().sotamat == "OLD TEXT")

            open()
            type("tnx 73 gl é")
            enter()
            assertTrue("not chosen", tx.isTransmitFreeText && typed() == null)
            assertEquals("TNX 73 GL ", AppContext.preferences().sotamat)
            // The keyboard icon now edits the text.
            click { button(R.string.calling_edit_free_text) }
            type("QRP 5W")
            enter()
            assertEquals("QRP 5W", AppContext.preferences().sotamat)
            runner.runOnMainSync { textView("QRP 5W") }
        } finally {
            runner.runOnMainSync {
                activity.radioModel().calls.stop()
                activity.radioModel().calls.selectMessage(6)
            }
            AppContext.settings().setSotamat(before)
        }
    }

    /** What is typed is forgotten once another control is used, so it cannot be called later by mistake. */
    @Test
    fun anotherControlOrBackCancelsTyping() {
        val tx = activity.radioModel().ft8TransmitSignal
        val before = AppContext.preferences()
        try {
            AppContext.settings().setMyCallsign("N0CALL")
            AppContext.settings().setAutoFollowCQ(false)
            runner.runOnMainSync { tx.resetToCQ() }
            openTx(enable = false)
            for (control in listOf("CQ", "Hunt ")) {
                click { button(R.string.calling_edit_target) }
                type("DL1ABC")
                click { all(shelf.panel).last { it is TextView && it.text.toString().startsWith(control) } }
                assertEquals("still typing after $control", null, typed())
                assertEquals("CQ", tx.mutableToCallsign.value?.callsign)
                runner.runOnMainSync { activity.radioModel().calls.stop() }
                SystemClock.sleep(300)
            }
            click { button(R.string.calling_edit_target) }
            type("DL1ABC")
            @Suppress("DEPRECATION")
            runner.runOnMainSync { activity.onBackPressed() }
            SystemClock.sleep(400)
            assertTrue("Back closed the controls", shelf.isOpen && typed() == null)
        } finally {
            runner.runOnMainSync {
                activity.radioModel().calls.stop()
                tx.resetToCQ()
            }
            AppContext.settings().setAutoFollowCQ(before.autoFollowCQ)
            AppContext.settings().setMyCallsign(before.myCallsign)
        }
    }

    @Test
    fun onlyACallsignCanBeCalled() {
        val tx = activity.radioModel().ft8TransmitSignal
        val before = AppContext.preferences()
        try {
            AppContext.settings().setMyCallsign("N0CALL")
            AppContext.settings().setAutoFollowCQ(false)
            runner.runOnMainSync { tx.resetToCQ() }
            openTx(enable = false)
            click { button(R.string.calling_edit_target) }
            runner.runOnMainSync {
                val options = typed()!!.imeOptions
                assertTrue("covers the controls in landscape", options and EditorInfo.IME_FLAG_NO_EXTRACT_UI != 0)
            }
            type("C")
            enter()
            runner.runOnMainSync { textView("Not a callsign") }
            click { textView("Enable TX").parent as View }
            assertTrue("called C", !tx.isActivated && tx.mutableToCallsign.value?.callsign == "CQ")
            type("DL1ABC")
            runner.runOnMainSync {
                assertTrue(
                    "still refused",
                    all(shelf.panel).none { it is TextView && it.text.toString() == "Not a callsign" }
                )
            }
            enter()
            assertEquals("DL1ABC", tx.mutableToCallsign.value?.callsign)
        } finally {
            runner.runOnMainSync {
                activity.radioModel().calls.stop()
                tx.resetToCQ()
            }
            AppContext.settings().setAutoFollowCQ(before.autoFollowCQ)
            AppContext.settings().setMyCallsign(before.myCallsign)
        }
    }

    /** The tone is typed in place, is never corrected silently, and follows the waterfall meanwhile. */
    @Test
    fun theToneIsTypedInPlace() {
        val tx = activity.radioModel().ft8TransmitSignal
        val tone = GeneralVariables.getBaseFrequency()
        val before = AppContext.preferences()
        try {
            AppContext.settings().setSynFrequency(false)
            AppContext.settings().setAutoFollowCQ(false)
            runner.runOnMainSync { activity.radioModel().calls.setTone(1000f) }
            openTx(enable = false)
            click { textView("Audio ") }
            val edit = { click { all(shelf.panel).first { it.contentDescription == "Edit tone" } } }
            edit()
            runner.runOnMainSync { assertEquals("1000", typed()!!.text.toString()) }
            runner.runOnMainSync { activity.radioModel().calls.setTone(1200f) }
            SystemClock.sleep(300)
            runner.runOnMainSync { textView("100 to 2900 Hz. Now 1200") }
            click { button(R.string.typing_accept) }
            assertEquals("an untouched field changed the tone", 1200f, GeneralVariables.getBaseFrequency())

            edit()
            type("5000")
            click { button(R.string.typing_accept) }
            runner.runOnMainSync { textView("Type 100 to 2900 Hz") }
            click { textView("Enable TX").parent as View }
            assertTrue("TX went on", !tx.isActivated)
            assertEquals(1200f, GeneralVariables.getBaseFrequency())
            type("1525")
            enter()
            assertEquals(null, typed())
            assertEquals(1525f, GeneralVariables.getBaseFrequency())
            edit()
            type("700")
            click { button(R.string.cancel) }
            assertTrue(typed() == null && GeneralVariables.getBaseFrequency() == 1525f)
        } finally {
            runner.runOnMainSync {
                activity.radioModel().calls.stop()
                activity.radioModel().calls.setTone(tone)
            }
            AppContext.settings().setSynFrequency(before.synFrequency)
            AppContext.settings().setAutoFollowCQ(before.autoFollowCQ)
        }
    }

    /** A delay saved between the slider's steps shows as it is, until the slider is moved. */
    @Test
    fun theTxDelayIsASlider() {
        val before = AppContext.preferences().transmitDelay
        try {
            AppContext.settings().setTransmitDelay(525)
            openTx(enable = false)
            click { textView("Timing") }
            runner.runOnMainSync { textView("525 ms") }
            assertEquals(525, AppContext.preferences().transmitDelay)
            dragSlider("TX delay") {
                val saved = AppContext.preferences().transmitDelay
                assertTrue("$saved", saved % 50 == 0 && saved in 0..1500)
            }
        } finally {
            AppContext.settings().setTransmitDelay(before)
        }
    }

    private fun left(view: View) = IntArray(2).also { view.getLocationOnScreen(it) }[0]

    private fun offersGoOn() = all(shelf.panel).any { it is TextView && it.text.toString() == "Go on" && it.isShown }

    /** Answers a report with RR73, as if that had gone out in full. */
    private fun finishContact(call: String) {
        val tx = activity.radioModel().ft8TransmitSignal
        val message =
            Ft8Message(1, 0, AppContext.preferences().myCallsign, call, "R-10").apply {
                utcTime = (1 - tx.sequential) * 15_000L
                freq_hz = 1500f
                transmitState = RadioState.current()
                band = transmitState.band
            }
        activity.radioModel().calls.reply(message)
        val type = tx.javaClass
        val sent = type.declaredMethods.first { it.name == "sentSuccessfully" }.apply { isAccessible = true }
        val pick = type.getDeclaredField("pick").apply { isAccessible = true }.get(tx)
        val playback = type.getDeclaredField("playbackId").apply { isAccessible = true }.get(tx)
        val final = tx.getFunctionCommand(4).apply { transmitState = RadioState.current() }
        val now = System.currentTimeMillis()
        val id = (playback as java.util.concurrent.atomic.AtomicInteger).get()
        sent.invoke(tx, final, pick, Long.MAX_VALUE / 2, now, AppContext.preferences(), id, null)
    }

    /** After a contact TX waits in case the station asks again; Go on lines up the next contact meanwhile. */
    @Test
    fun goOnIsOfferedWhileAContactFinishes() {
        val tx = activity.radioModel().ft8TransmitSignal
        val before = AppContext.preferences()
        try {
            AppContext.settings().setMyCallsign("N0CALL")
            AppContext.settings().setAutoFollowCQ(false)
            AppContext.settings().setStopAfterContact(true)
            // Clear of the slot's ends, where the wait would move on by itself.
            while (System.currentTimeMillis() % 15_000 !in 3_000..8_000) SystemClock.sleep(100)
            openTx(enable = true)
            assertTrue("offered without a contact", !offersGoOn())
            runner.runOnMainSync { finishContact("OH2XYZ") }
            SystemClock.sleep(500)
            runner.runOnMainSync {
                textView("Done, listening if it asks again")
                val go = textView("Go on")
                val stop = textView("Stop TX") as TextView
                assertTrue("not right of Stop TX", left(stop) + stop.width <= left(go))
                assertTrue("not left of the time", left(go) + go.width <= left(countdown()))
                assertTrue("Stop TX is cut", stop.paint.measureText("Stop TX") <= stop.width && stop.lineCount == 1)
                go.performClick()
            }
            SystemClock.sleep(500)
            assertTrue("not going on", tx.isGoingOn && tx.isActivated)
            runner.runOnMainSync {
                textView("Next: CQ N0CALL ${AppContext.preferences().grid4()}")
                textView("Stop TX")
                assertTrue("still offered", !offersGoOn())
            }
        } finally {
            runner.runOnMainSync { activity.radioModel().calls.stop() }
            AppContext.settings().setStopAfterContact(before.stopAfterContact)
            AppContext.settings().setAutoFollowCQ(before.autoFollowCQ)
            AppContext.settings().setMyCallsign(before.myCallsign)
        }
    }

    /** Contest mode shows and locks the strict settings, and gives the everyday ones back. */
    @Test
    fun contestModeLocksTheSettingsItReplaces() {
        val settings = AppContext.settings()
        val before = AppContext.preferences()
        try {
            settings.setAutoFollowCQ(true)
            settings.setHuntCallsCq(false)
            settings.setCallFirst(true)
            settings.setContestMode(true)
            openTx(enable = false)
            runner.runOnMainSync { textView("Contest").performClick() }
            SystemClock.sleep(500)
            runner.runOnMainSync {
                val pounce = textView("Pounce")
                assertTrue("Pounce can be picked", !pounce.isEnabled || !pounce.hasOnClickListeners())
                pounce.performClick()
            }
            SystemClock.sleep(300)
            val now = AppContext.preferences()
            assertTrue("the everyday settings changed", now.autoFollowCQ && !now.huntCallsCq && now.callFirst)
        } finally {
            settings.setContestMode(before.contestMode)
            settings.setAutoFollowCQ(before.autoFollowCQ)
            settings.setHuntCallsCq(before.huntCallsCq)
            settings.setCallFirst(before.callFirst)
        }
    }

    private fun shell(command: String) {
        android.os.ParcelFileDescriptor.AutoCloseInputStream(runner.uiAutomation.executeShellCommand(command))
            .use { it.readBytes() }
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 15_000
        var done = false
        while (!done && SystemClock.uptimeMillis() < deadline) {
            runner.runOnMainSync { done = condition() }
            if (!done) SystemClock.sleep(50)
        }
        assertTrue(what, done)
    }

    private fun openTx(enable: Boolean) {
        runner.runOnMainSync {
            if (enable) activity.radioModel().calls.toggleTransmit()
            activity.findViewById<LiquidTabBar>(R.id.nav_view).onTxTap?.invoke()
        }
        SystemClock.sleep(500)
    }

    private fun tap(view: View) {
        runner.runOnMainSync { touch(view, MotionEvent.ACTION_DOWN, 0.5f) }
        SystemClock.sleep(50)
        runner.runOnMainSync { touch(view, MotionEvent.ACTION_UP, 0.5f) }
        SystemClock.sleep(300)
    }

    private fun pin(): View = all(shelf.panel).first {
        it.contentDescription?.toString() in
            listOf(activity.getString(R.string.shelf_pin), activity.getString(R.string.shelf_unpin))
    }

    private fun countdown(): View =
        all(shelf.panel).first { it is TextView && it.text.matches(Regex("""\d+:\d\d""")) && it.isShown }

    @Test
    fun onlyTheCountdownConfirmsPresenceAndItLeavesTxOn() {
        openTx(enable = true)
        val tx = activity.radioModel().ft8TransmitSignal
        val watchdog = tx.watchdog
        val start = watchdog.deadline()
        assertTrue("TX is off", start > 0)
        // Opening a section, dragging, switching tabs and touching the list are not operating.
        runner.runOnMainSync { textView("Timing").performClick() }
        SystemClock.sleep(400)
        dragSlider("PTT") {}
        runner.runOnMainSync {
            activity.openTab(R.id.menu_nav_spectrum)
            activity.onUserInteraction()
        }
        SystemClock.sleep(500)
        runner.runOnMainSync { activity.openTab(R.id.menu_nav_calling_list) }
        assertEquals("something other than the operator renewed it", start, watchdog.deadline())
        lateinit var button: View
        runner.runOnMainSync { button = countdown() }
        tap(button)
        assertTrue("the countdown did not renew the watchdog", watchdog.deadline() > start)
        assertTrue("the countdown stopped TX", tx.isActivated)
        lateinit var stop: View
        runner.runOnMainSync { stop = textView(activity.getString(R.string.calling_stop_tx)).parent as View }
        tap(stop)
        assertTrue("Stop did not stop", !tx.isActivated)
    }

    @Test
    fun aPinnedShelfStaysOpenUntilItIsClosed() {
        openTx(enable = false)
        lateinit var button: View
        runner.runOnMainSync { button = pin() }
        val icon = (button as android.widget.ImageButton).drawable as PinIcon
        assertEquals("shown as pinned", 0f, icon.depth)
        tap(button)
        assertTrue(shelf.pinned && AppContext.layout().shelfPinned)
        waitFor("the pin did not go in") { icon.depth == 1f }
        tap(activity.findViewById(R.id.fragmentContainerView))
        assertTrue("a touch outside closed the pinned shelf", shelf.isOpen)
        val screens = activity.findViewById<View>(R.id.fragmentContainerView)
        val bar = activity.findViewById<LiquidTabBar>(R.id.nav_view)
        // Only the bar's shadow separates them.
        val gap = 10 * screens.resources.displayMetrics.density
        waitFor("the list does not end at the lifted bar") { bar.visibleTop - screens.bottom in 0f..gap }

        // The VFO controls show in its place, and it comes back when they close.
        runner.runOnMainSync { bar.onRxTap?.invoke() }
        SystemClock.sleep(400)
        assertTrue("the VFO controls were pinned", !shelf.pinned)
        runner.runOnMainSync {
            touch(activity.findViewById(R.id.fragmentContainerView), MotionEvent.ACTION_DOWN, 0.5f)
            assertTrue("a touch outside slid the shelf shut before the pinned controls came back", shelf.isOpen)
            touch(activity.findViewById(R.id.fragmentContainerView), MotionEvent.ACTION_UP, 0.5f)
            textView(activity.getString(R.string.calling_enable_tx))
            assertTrue(shelf.pinned)
            bar.onRxTap?.invoke()
        }
        SystemClock.sleep(400)
        runner.runOnMainSync { bar.onRxTap?.invoke() }
        SystemClock.sleep(400)
        runner.runOnMainSync { textView(activity.getString(R.string.calling_enable_tx)) }
        assertTrue(shelf.isOpen && shelf.pinned)

        // Rotation and TX: neither the pin nor the running watchdog depends on the activity.
        runner.runOnMainSync { activity.radioModel().calls.toggleTransmit() }
        val deadline = activity.radioModel().ft8TransmitSignal.watchdog.deadline()
        val old = activity
        runner.runOnMainSync { old.recreate() }
        waitFor("the activity did not come back") {
            ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                .filterIsInstance<MainActivity>().firstOrNull { it !== old }?.also { activity = it } != null
        }
        shelf = activity.findViewById(R.id.vfoShelf)
        waitFor("the pinned shelf did not reopen") { shelf.isOpen && shelf.pinned }
        val tx = activity.radioModel().ft8TransmitSignal
        assertTrue("recreating the activity stopped TX", tx.isActivated)
        assertEquals(deadline, tx.watchdog.deadline())

        runner.runOnMainSync { activity.findViewById<LiquidTabBar>(R.id.nav_view).onTxTap?.invoke() }
        waitFor("closing did not close it") { !shelf.isOpen }
        assertTrue("closing did not unpin it", !AppContext.layout().shelfPinned)
    }

    @Test
    fun aShortLockKeepsTxAndAnUnattendedPhoneStopsIt() {
        openTx(enable = true)
        val model = activity.radioModel()
        val tx = model.ft8TransmitSignal
        val deadline = tx.watchdog.deadline()
        assertTrue(tx.isActivated && model.hamRecorder.isRunning)
        shell("input keyevent KEYCODE_SLEEP")
        waitFor("the lock went unnoticed") { tx.watchdog.isLocked }
        SystemClock.sleep(1500)
        assertTrue("a short lock stopped TX", tx.isActivated)
        assertTrue("a locked phone kept all its time", tx.watchdog.remainingMs() < 60_000)
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
        waitFor("the unlock went unnoticed") { !tx.watchdog.isLocked }
        assertEquals("a short lock moved the deadline", deadline, tx.watchdog.deadline())

        shell("input keyevent KEYCODE_SLEEP")
        waitFor("the lock went unnoticed") { tx.watchdog.isLocked }
        // As if it had been locked a minute ago.
        OperatorWatchdog::class.java.getDeclaredField("lockedAt").apply { isAccessible = true }
            .setLong(tx.watchdog, SystemClock.elapsedRealtime() - 60_000L)
        waitFor("TX went on with the phone unattended") { !tx.isActivated }
        SystemClock.sleep(1500)
        assertTrue("receiving stopped with the phone locked", model.hamRecorder.isRunning)
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
        waitFor("the unlock went unnoticed") { !tx.watchdog.isLocked }
        assertTrue("unlocking turned TX on", !tx.isActivated)
        assertTrue("nothing says why TX is off", tx.watchdog.hasExpired())
    }

    @Test
    fun anExpiredWatchdogShowsAndReceivingGoesOn() {
        openTx(enable = true)
        val model = activity.radioModel()
        val watchdog = model.ft8TransmitSignal.watchdog
        // The time is up, as if the operator had last been here long ago.
        OperatorWatchdog::class.java.getDeclaredField("renewedAt").apply { isAccessible = true }
            .setLong(watchdog, SystemClock.elapsedRealtime() - OperatorWatchdog.DEFAULT_MS * 10L)
        waitFor("no expiration status") { model.txStatus.value == radio.yl3ask.ft8yl.TxStatus.EXPIRED }
        waitFor("the shelf does not say so") {
            all(shelf.panel).any {
                it is TextView && it.isShown && it.text == activity.getString(R.string.watchdog_expired_short)
            }
        }
        assertTrue(model.hamRecorder.isRunning)
        runner.runOnMainSync { model.calls.confirmPresence() }
        assertTrue("confirming presence turned TX on", !model.ft8TransmitSignal.isActivated)
        runner.runOnMainSync { model.calls.toggleTransmit() }
        waitFor("enabling TX kept the old status") { model.txStatus.value == radio.yl3ask.ft8yl.TxStatus.ENABLED }
    }

    @Test
    fun aTransmitNoticeSlidesOnceThroughTheOpenButton() {
        val text = "DB100FT is busy, will call it later"
        fun notice() = all(shelf.panel).filterIsInstance<TextView>().firstOrNull { it.text == text && it.isShown }
        fun topOf(view: View) = IntArray(2).also { view.getLocationInWindow(it) }[1]
        fun bottomOf(view: View) = topOf(view) + view.height
        fun toast() =
            all(activity.window.decorView as ViewGroup).any { it is TextView && it.text == text && notice() != it }
        openTx(enable = true)
        ToastMessage.showTx(text)
        waitFor("no notice in the button") { notice() != null }
        var before = 0f
        lateinit var stop: View
        runner.runOnMainSync {
            assertTrue("shown as a toast as well", !toast())
            before = notice()!!.translationX
            // The target changes right after the notice, and that redraws the shelf.
            activity.radioModel().calls.switchSlot()
        }
        SystemClock.sleep(500)
        runner.runOnMainSync {
            val moved = before - notice()!!.translationX
            assertTrue("the redraw stopped the notice: $moved", moved > 0)
            val label = textView(activity.getString(R.string.calling_stop_tx))
            assertTrue("the notice runs into the label", bottomOf(label) <= topOf(notice()!!))
            stop = textView(activity.getString(R.string.calling_stop_tx)).parent as View
        }
        tap(stop)
        assertTrue("the notice took the touch from Stop", !activity.radioModel().ft8TransmitSignal.isActivated)
        waitFor("the notice stayed") { notice() == null }
        waitFor("the label stayed up") { textView(activity.getString(R.string.calling_enable_tx)).translationY == 0f }
        runner.runOnMainSync { shelf.close() }
        SystemClock.sleep(500)
        ToastMessage.showTx(text)
        waitFor("no toast with the shelf closed") { toast() }
    }
}
