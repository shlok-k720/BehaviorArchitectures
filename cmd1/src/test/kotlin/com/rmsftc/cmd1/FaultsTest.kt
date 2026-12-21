package com.rmsftc.cmd1

import com.rmsftc.cmd1.logging.Fault
import com.rmsftc.cmd1.logging.Faults
import com.rmsftc.cmd1.scheduler.QueueScheduler
import com.rmsftc.cmd1.scheduler.SchedulerImpl
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Named faults: rejections raise, the next accept clears. */
class FaultsTest {

    private val raised = ArrayList<Pair<Fault, String>>()
    private val cleared = ArrayList<Fault>()

    private fun capture() {
        Faults.setSink(object : Faults.Sink {
            override fun raise(fault: Fault, detail: String) {
                raised.add(fault to detail)
            }

            override fun clear(fault: Fault) {
                cleared.add(fault)
            }
        })
    }

    @AfterEach
    fun restore() {
        Faults.setSink(null)
    }

    @Test
    fun `rejection raises and next accept clears`() {
        capture()
        val scheduler = SchedulerImpl()
        val holder = RunForeverCommand("arm").apply {
            name = "holder"
            priority = 10
        }
        scheduler.schedule(holder)
        // The accept cleared (nothing was active yet: harmless).
        assertEquals(listOf(Fault.COMMAND_REJECTED), cleared)

        val blocked = RunForeverCommand("arm").apply { name = "blocked" }
        assertEquals(
            ScheduleResult.BLOCKED_BY_HIGHER_PRIORITY,
            scheduler.schedule(blocked)
        )
        assertEquals(1, raised.size)
        assertEquals(Fault.COMMAND_REJECTED, raised[0].first)
        assertTrue(raised[0].second.contains("name=blocked"))
        assertTrue(raised[0].second.contains("holders=holder"))

        val free = RunForeverCommand("lift").apply { name = "free" }
        assertEquals(ScheduleResult.SCHEDULED, scheduler.schedule(free))
        assertEquals(2, cleared.size)
    }

    @Test
    fun `queue scheduler already-running raises`() {
        capture()
        val scheduler = QueueScheduler()
        val command = RunForeverCommand().apply { name = "queued" }
        scheduler.schedule(command)
        assertEquals(
            ScheduleResult.ALREADY_RUNNING, scheduler.schedule(command)
        )
        assertEquals(1, raised.size)
        assertTrue(raised[0].second.contains("ALREADY_RUNNING"))
    }

    @Test
    fun `throwing sink never breaks scheduling`() {
        Faults.setSink(object : Faults.Sink {
            override fun raise(fault: Fault, detail: String) {
                throw RuntimeException("sink boom")
            }

            override fun clear(fault: Fault) {
                throw RuntimeException("sink boom")
            }
        })
        val scheduler = SchedulerImpl()
        val holder = RunForeverCommand("arm").apply { priority = 10 }
        assertEquals(ScheduleResult.SCHEDULED, scheduler.schedule(holder))
        assertEquals(
            ScheduleResult.BLOCKED_BY_HIGHER_PRIORITY,
            scheduler.schedule(RunForeverCommand("arm"))
        )
    }
}
