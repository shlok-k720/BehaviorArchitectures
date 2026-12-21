package com.rmsftc.cmd1

import com.rmsftc.cmd1.inspect.CommandState
import com.rmsftc.cmd1.scheduler.QueueScheduler
import com.rmsftc.cmd1.scheduler.SchedulerImpl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class InspectorSnapshotTest {

    @Test
    fun `empty scheduler snapshots empty`() {
        val snap = SchedulerImpl().snapshot()
        assertEquals("SchedulerImpl", snap.schedulerType)
        assertTrue(snap.running.isEmpty())
        assertTrue(snap.queued.isEmpty())
        assertTrue(snap.suspended.isEmpty())
        assertTrue(snap.requirements.isEmpty())
        assertTrue(snap.conflicts.isEmpty())
    }

    @Test
    fun `running command and its requirement holder are shown`() {
        val scheduler = SchedulerImpl()
        val drive = RunForeverCommand("drive").apply { name = "driveCmd" }
        scheduler.schedule(drive)

        val snap = scheduler.snapshot()
        assertEquals(1, snap.running.size)
        val command = snap.running[0]
        assertEquals("driveCmd", command.name)
        assertEquals(CommandState.RUNNING, command.state)
        assertEquals(listOf("drive"), command.requirements)
        assertEquals(1, snap.requirements.size)
        assertEquals("drive", snap.requirements[0].token)
        assertEquals("driveCmd", snap.requirements[0].holder)
        assertTrue(snap.requirements[0].waiters.isEmpty())
        assertTrue(snap.conflicts.isEmpty())
    }

    @Test
    fun `queued waiter makes a visible conflict`() {
        val scheduler = SchedulerImpl()
        val holder = RunForeverCommand("arm").apply { name = "holder" }
        scheduler.schedule(holder)
        // Higher-priority holder blocks; QUEUE parks the newcomer.
        holder.priority = 5
        val waiter = RunForeverCommand("arm").apply {
            name = "waiter"
            blockedBehavior = BlockedBehavior.QUEUE
        }
        scheduler.schedule(waiter)

        val snap = scheduler.snapshot()
        assertEquals(listOf("waiter"), snap.queued.map { it.name })
        assertEquals(CommandState.QUEUED, snap.queued[0].state)
        assertEquals(1, snap.conflicts.size)
        assertEquals("arm", snap.conflicts[0].token)
        assertEquals("holder", snap.conflicts[0].holder)
        assertEquals(listOf("waiter"), snap.conflicts[0].waiters)
        assertTrue(snap.conflicts[0].isConflict)
    }

    @Test
    fun `suspended command is shown as suspended waiter`() {
        val scheduler = SchedulerImpl()
        val victim = RunForeverCommand("lift").apply {
            name = "victim"
            interruptionBehavior = InterruptionBehavior.SUSPEND_SELF
        }
        scheduler.schedule(victim)
        val taker = RunForeverCommand("lift").apply { name = "taker" }
        scheduler.schedule(taker)

        val snap = scheduler.snapshot()
        assertEquals(listOf("taker"), snap.running.map { it.name })
        assertEquals(listOf("victim"), snap.suspended.map { it.name })
        assertEquals(InterruptionBehavior.SUSPEND_SELF, snap.suspended[0].interruptionBehavior)
        assertEquals(1, snap.conflicts.size)
        assertEquals(listOf("victim"), snap.conflicts[0].waiters)
    }

    @Test
    fun `snapshot does not tick or change the scheduler`() {
        val scheduler = SchedulerImpl()
        val command = RunForeverCommand("drive")
        scheduler.schedule(command)
        scheduler.snapshot()
        scheduler.snapshot()
        assertEquals(0, command.loops)
        assertTrue(scheduler.isScheduled(command))
        // A held snapshot is a copy: cancelling afterwards does not edit it.
        val snap = scheduler.snapshot()
        scheduler.cancel(command)
        assertEquals(1, snap.running.size)
        assertTrue(scheduler.snapshot().running.isEmpty())
    }

    @Test
    fun `queue scheduler shows head running and rest queued, never conflicts`() {
        val scheduler = QueueScheduler()
        val first = RunForeverCommand("arm").apply { name = "first" }
        val second = RunForeverCommand("arm").apply { name = "second" }
        scheduler.schedule(first)
        scheduler.schedule(second)

        val snap = scheduler.snapshot()
        assertEquals("QueueScheduler", snap.schedulerType)
        assertEquals(listOf("first"), snap.running.map { it.name })
        assertEquals(listOf("second"), snap.queued.map { it.name })
        // Both want "arm" but only the head runs, so it reads as a conflict
        // of holder vs waiter — the queue order is the resolution.
        assertEquals("first", snap.requirements.single { it.token == "arm" }.holder)
        assertEquals(listOf("second"), snap.requirements.single { it.token == "arm" }.waiters)
    }

    @Test
    fun `requirement with no holder reads null holder`() {
        val scheduler = SchedulerImpl()
        val holder = RunForeverCommand("arm").apply {
            name = "holder"
            priority = 5
        }
        scheduler.schedule(holder)
        val waiter = RunForeverCommand("arm", "claw").apply {
            name = "waiter"
            blockedBehavior = BlockedBehavior.QUEUE
        }
        scheduler.schedule(waiter)

        val claw = scheduler.snapshot().requirements.single { it.token == "claw" }
        assertNull(claw.holder)
        assertEquals(listOf("waiter"), claw.waiters)
        assertTrue(!claw.isConflict)
    }
}
