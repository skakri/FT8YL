package radio.yl3ask.ft8yl.ui

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Test

class StateFlowsTest {
    private class Screen : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }

    @Test
    fun onlyStartedViewsRenderAndRestartReplaysLatest() {
        val runner = InstrumentationRegistry.getInstrumentation()
        val state = MutableStateFlow<String?>(null)
        val rendered = mutableListOf<String?>()
        lateinit var screen: Screen
        runner.runOnMainSync {
            screen = Screen()
            observe(screen, state) { rendered.add(it) }
            assertEquals(0, state.subscriptionCount.value)
            screen.lifecycle.currentState = Lifecycle.State.STARTED
            assertEquals(listOf<String?>(null), rendered)
        }
        state.value = "USB"
        runner.runOnMainSync {
            assertEquals(listOf(null, "USB"), rendered)
            screen.lifecycle.currentState = Lifecycle.State.CREATED
            assertEquals(0, state.subscriptionCount.value)
        }
        state.value = "AM"
        state.value = "LSB"
        runner.runOnMainSync {
            screen.lifecycle.currentState = Lifecycle.State.STARTED
            assertEquals(1, state.subscriptionCount.value)
            state.value = null
            screen.lifecycle.currentState = Lifecycle.State.DESTROYED
            assertEquals(0, state.subscriptionCount.value)
            assertEquals(listOf(null, "USB", "LSB", null), rendered)
        }
    }
}
