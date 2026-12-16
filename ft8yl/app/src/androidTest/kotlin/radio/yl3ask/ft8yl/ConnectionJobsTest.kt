package radio.yl3ask.ft8yl

import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectionJobsTest {
    @Test fun reconnectRetiresEveryPendingDelay() = runTest {
        val jobs = ConnectionJobs(backgroundScope)
        val seen = mutableListOf<String>()
        fun connect(name: String, readDelay: Long, headset: Boolean) {
            jobs.network({ seen += "$name open" }, readDelay, { seen += "$name read" }) {
                seen += "$name poll"
                true
            }
            jobs.delayRigCommand { seen += "$name mode" }
            jobs.settleSco(headset) { seen += "$name audio" }
            runCurrent()
        }

        connect("first", 1000, true)
        advanceTimeBy(499)
        jobs.disconnect()
        connect("second", 3000, false)
        advanceTimeBy(799)
        jobs.disconnect()
        connect("third", 3000, true)
        advanceTimeBy(5000)
        assertEquals(
            listOf(
                "first open", "first poll", "second open", "second poll", "third open", "third poll",
                "third audio", "third mode", "third poll", "third poll", "third read", "third poll", "third poll"
            ),
            seen
        )
        val beforeDisconnect = seen.toList()
        jobs.disconnect()
        advanceTimeBy(6000)
        assertEquals(beforeDisconnect, seen)
    }

    @Test fun latestScoDirectionWinsAndSessionStopCancelsChildren() = runTest {
        val session = Job()
        val jobs = ConnectionJobs(this + session)
        val events = mutableListOf<String>()
        jobs.settleSco(false) { events += "stale speaker" }
        runCurrent()
        advanceTimeBy(4500)
        jobs.settleSco(true) { events += "headset" }
        runCurrent()
        advanceTimeBy(500)
        runCurrent()
        assertEquals(listOf("headset"), events)
        jobs.settleSco(true) { events += "stale headset" }
        runCurrent()
        jobs.settleSco(false) { events += "speaker" }
        runCurrent()
        advanceTimeBy(4999)
        assertEquals(listOf("headset"), events)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("headset", "speaker"), events)

        jobs.network({}, 1000, { events += "read" }) {
            events += "poll"
            true
        }
        jobs.delayRigCommand { events += "mode" }
        jobs.settleSco(false) { events += "speaker" }
        runCurrent()
        session.cancel()
        jobs.start { events += "late callback" }
        advanceTimeBy(6000)
        assertEquals(listOf("headset", "speaker", "poll"), events)
    }

    @Test fun cancelledPairingLoadCannotResumeOrReportFailure() = runTest {
        val jobs = ConnectionJobs(backgroundScope, StandardTestDispatcher(testScheduler))
        val seen = mutableListOf<String>()
        for (fail in listOf(false, true)) {
            jobs.restorePairing({
                // A non-cooperative read finishes after the user chose another connection.
                jobs.disconnect()
                jobs.start { seen += "replacement" }
                if (fail) throw IOException("old pairing")
                null
            }, { seen += "restored" }, { seen += "error" })
            runCurrent()
        }
        jobs.start { seen += "queued" }
        jobs.disconnect()
        runCurrent()
        assertEquals(listOf("replacement", "replacement"), seen)
    }
}
