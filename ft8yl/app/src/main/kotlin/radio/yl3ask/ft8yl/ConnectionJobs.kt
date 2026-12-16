package radio.yl3ask.ft8yl

import java.io.IOException
import java.util.concurrent.Callable
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext
import radio.yl3ask.ft8yl.digibrig.PairingStore

/** Connection work is a cancellable group of children of the session ViewModel.
 * Transport teardown and PTT release deliberately run outside this group.
 */
internal class ConnectionJobs @JvmOverloads constructor(
    session: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val group = SupervisorJob(session.coroutineContext.job)
    private val work = session + group
    private var sco: Job? = null

    /** A blocking keystore read may finish after disconnect. Only resume a live request. */
    fun restorePairing(
        load: Callable<PairingStore.SavedPairing?>,
        restored: Consumer<PairingStore.SavedPairing?>,
        failed: Consumer<IOException>,
    ) {
        work.launch {
            val saved = try {
                withContext(io) { load.call() }
            } catch (error: IOException) {
                if (isActive) failed.accept(error)
                return@launch
            }
            if (isActive) restored.accept(saved)
        }
    }

    /** Dispatch transport startup and callbacks on the session's main dispatcher. */
    fun start(task: Runnable) {
        work.launch { task.run() }
    }

    /** Network transports have no common connected callback. Poll until the owner changes. */
    fun network(open: Runnable, readDelayMs: Long, read: Runnable, refresh: BooleanSupplier) {
        work.launch {
            open.run()
            launch {
                delay(readDelayMs)
                read.run()
            }
            while (isActive && refresh.asBoolean) delay(1000)
        }
    }

    fun delayRigCommand(task: Runnable) {
        work.launch {
            delay(800)
            task.run()
        }
    }

    /** A newer audio route supersedes either direction of the previous transition. */
    fun settleSco(headset: Boolean, apply: Runnable) {
        sco?.cancel()
        sco = work.launch {
            delay(if (headset) 500 else 5000)
            apply.run()
        }
    }

    /** Keep the session available for an immediate reconnect. */
    fun disconnect() = group.cancelChildren()

    fun close() = group.cancel()
}
