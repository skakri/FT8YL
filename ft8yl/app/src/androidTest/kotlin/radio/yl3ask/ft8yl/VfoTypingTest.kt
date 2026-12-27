package radio.yl3ask.ft8yl

import android.app.Application
import android.content.Intent
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState
import radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal
import radio.yl3ask.ft8yl.radio.DialFrequency
import radio.yl3ask.ft8yl.radio.RadioController
import radio.yl3ask.ft8yl.ui.VfoEditor

/** Typing a frequency in the VFO controls, with a made-up radio that records what it is asked. */
class VfoTypingTest {
    private val runner = InstrumentationRegistry.getInstrumentation()

    private class Radio(app: Application) : MainViewModel(app) {
        val asked = mutableListOf<Pair<Boolean, Long>>()
        var sending = false
        private val made = MutableStateFlow<RadioPanelState?>(null)

        init {
            // In place of the model's own, which keeps reporting that no radio is connected.
            MainViewModel::class.java.getDeclaredField("radioPanel").apply { isAccessible = true }.set(this, made)
        }

        override fun requestSpectrumDial(panel: RadioPanelState?, tx: Boolean, hz: Long) {
            asked += tx to hz
        }

        override fun isTransmitAudioActive() = sending

        override fun refreshRadioPanel() = Unit

        fun close() = onCleared()

        fun reports(rxHz: Long, txHz: Long, rxVfo: Long = 1, connection: Long = 1) {
            val state = RadioController.State(rxVfo, 2, rxHz, txHz, RadioController.Split.ON, "USB", "USB")
            made.value = RadioPanelState(
                state,
                longArrayOf(1, 2),
                true,
                false,
                RadioController.Policy.FIXED_DIAL,
                connection,
                true,
                null
            )
        }
    }

    private lateinit var radio: Radio
    private lateinit var vfo: VfoEditor
    private lateinit var panel: LinearLayout

    private fun all(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { all(view.getChildAt(it)) } else emptyList()

    private fun typed() = all(panel).filterIsInstance<EditText>().firstOrNull()

    private fun click(name: Int) =
        all(panel).first { it.contentDescription == panel.context.getString(name) }.performClick()

    private fun shows(text: String) = all(panel).any { it is TextView && it.text.toString().startsWith(text) }

    /** The running session, whose transmitter the controls watch. */
    private fun session(): MainViewModel {
        val context = runner.targetContext
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val deadline = SystemClock.uptimeMillis() + 20_000
        var found: MainViewModel? = null
        while (found?.ft8TransmitSignal == null && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(100)
            runner.runOnMainSync {
                found = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .filterIsInstance<MainActivity>().firstOrNull()?.radioModel()
            }
        }
        return found ?: error("MainActivity did not resume")
    }

    private fun withRadio(body: () -> Unit) {
        val transmitter = session().ft8TransmitSignal
        runner.runOnMainSync { withRadio(transmitter, body) }
    }

    private fun withRadio(transmitter: FT8TransmitSignal, body: () -> Unit) {
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        panel = LinearLayout(ContextThemeWrapper(runner.targetContext, R.style.Theme_FT8YL))
        panel.orientation = LinearLayout.VERTICAL
        radio = Radio(runner.targetContext.applicationContext as Application)
        try {
            radio.ft8TransmitSignal = transmitter
            radio.reports(14_074_000, 14_076_000)
            vfo = VfoEditor(radio, panel, owner) {}
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
            vfo.show()
            body()
        } finally {
            if (::vfo.isInitialized) vfo.hide()
            owner.lifecycle.currentState = Lifecycle.State.DESTROYED
            radio.ft8TransmitSignal = null // not this one's to stop
            radio.close()
        }
    }

    @Test
    fun aFrequencyIsTypedInPlace() = withRadio {
        click(R.string.spectrum_vfo_edit_rx)
        val field = typed()!!
        assertEquals("14.074000", field.text.toString())
        assertEquals("the first key does not replace it", 9, field.selectionEnd - field.selectionStart)
        assertTrue("covers the controls in landscape", field.imeOptions and EditorInfo.IME_FLAG_NO_EXTRACT_UI != 0)
        assertTrue(shows("MHz. Radio is on 14.074000"))
        field.setText("14,0765")
        assertTrue("sent before it was entered", radio.asked.isEmpty())
        click(R.string.typing_accept)
        assertEquals(listOf(false to 14_076_500L), radio.asked)
        assertEquals(null, typed())

        click(R.string.spectrum_vfo_edit_tx)
        typed()!!.setText("14.08")
        typed()!!.onEditorAction(EditorInfo.IME_ACTION_GO)
        assertEquals(true to 14_080_000L, radio.asked.last())
    }

    @Test
    fun nothingIsSentUnlessAFrequencyWasEntered() = withRadio {
        click(R.string.spectrum_vfo_edit_rx)
        for (wrong in listOf("14074", "0", ".", "7.0741234")) {
            typed()!!.setText(wrong)
            click(R.string.typing_accept)
            assertTrue(wrong, shows("Type MHz, for example 14.074"))
        }
        typed()!!.setText("7.1")
        assertTrue("still refused", shows("MHz. Radio is on"))
        click(R.string.cancel)
        for (nothing in listOf(null, "", "  ")) {
            click(R.string.spectrum_vfo_edit_rx)
            nothing?.let { typed()!!.setText(it) }
            click(R.string.typing_accept)
            assertEquals(null, typed())
        }
        click(R.string.spectrum_vfo_edit_rx)
        typed()!!.setText("7.1")
        assertTrue(vfo.cancelTyping())
        assertTrue(typed() == null && !vfo.cancelTyping())
        assertTrue(radio.asked.isEmpty())
    }

    /** The radio is still followed, and what was typed is kept, until it would tune something else. */
    @Test
    fun theRadioIsFollowedWhileTyping() {
        withRadio {
            click(R.string.spectrum_vfo_edit_rx)
            typed()!!.setText("7.1")
            radio.reports(14_090_000, 14_076_000)
            vfo.setWaterfallVisible(true)
            assertEquals("7.1", typed()!!.text.toString())
            assertTrue(shows("MHz. Radio is on 14.090000"))
            radio.sending = true
            click(R.string.typing_accept)
            assertTrue(shows("Transmitting"))
            assertTrue(typed() != null && radio.asked.isEmpty())
            radio.sending = false
            radio.reports(14_090_000, 14_076_000, rxVfo = 3)
            vfo.setWaterfallVisible(false)
            assertTrue("could tune another VFO", typed() == null && radio.asked.isEmpty())
        }
    }

    @Test
    fun aWholeNumberOfKilohertzIsNotMegahertz() {
        assertEquals(14_074_000, DialFrequency.parse(" 14,074 "))
        assertEquals(7_000_000, DialFrequency.parse("7"))
        assertEquals(1_296_174_000, DialFrequency.parse("1296.174"))
        for (wrong in listOf("14074", "7074", "0", "-7", "7.0000001", "x")) {
            assertThrows(wrong, RuntimeException::class.java) { DialFrequency.parse(wrong) }
        }
    }
}
