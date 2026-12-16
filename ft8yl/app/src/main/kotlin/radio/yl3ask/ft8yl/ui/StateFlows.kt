@file:JvmName("StateFlows")

package radio.yl3ask.ft8yl.ui

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.function.Consumer

/** Collect on the main thread while visible, replaying the latest state on each start. */
fun <T> observe(
    owner: LifecycleOwner,
    state: StateFlow<T>,
    render: Consumer<T>,
) {
    owner.lifecycleScope.launch {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            state.collect(render::accept)
        }
    }
}

/** Collect in [scope] until it is cancelled, for owners without a lifecycle such as a view model. */
fun <T> collect(
    scope: CoroutineScope,
    state: StateFlow<T>,
    action: Consumer<T>,
): Job = scope.launch { state.collect(action::accept) }
