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

    @Test
    fun equalStatesRenderOnceSoActionsAreCommandsNotState() {
        val runner = InstrumentationRegistry.getInstrumentation()
        val state = MutableStateFlow(0)
        val rendered = mutableListOf<Int>()
        lateinit var screen: Screen
        runner.runOnMainSync {
            screen = Screen()
            observe(screen, state) { rendered.add(it) }
            screen.lifecycle.currentState = Lifecycle.State.STARTED
        }
        state.value = 1
        state.value = 1 // a second, equal value is not a second event
        runner.runOnMainSync {
            assertEquals(listOf(0, 1), rendered)
            screen.lifecycle.currentState = Lifecycle.State.DESTROYED
        }
    }

    @Test
    fun collectStopsWithItsScope() {
        val state = MutableStateFlow(0)
        val seen = mutableListOf<Int>()
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        collect(scope, state) { seen.add(it) }
        state.value = 1
        assertEquals(1, state.subscriptionCount.value)
        scope.coroutineContext[kotlinx.coroutines.Job]!!.cancel() // e.g. a view model's scope at onCleared
        val until = android.os.SystemClock.elapsedRealtime() + 2000
        while (state.subscriptionCount.value != 0 && android.os.SystemClock.elapsedRealtime() < until) Thread.sleep(10)
        assertEquals(0, state.subscriptionCount.value)
        state.value = 2
        assertEquals(listOf(0, 1), seen)
    }
}
