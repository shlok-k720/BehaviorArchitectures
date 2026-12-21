package com.rmsftc.cmd1

import com.rmsftc.cmd1.cmd.Commands
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.cmd1.scheduler.Scheduler
import com.rmsftc.cmd1.scheduler.QueueScheduler
import com.rmsftc.cmd1.scheduler.SchedulerImpl
import com.rmsftc.cmd1.scheduler.SchedulerEventListener
import com.rmsftc.cmd1.trigger.Trigger
import com.rmsftc.utils.blackboard.Blackboard
import java.util.function.BooleanSupplier
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** SchedulerImpl conflicts, queueing, suspension, listeners, and the
 * QueueScheduler: edges beyond SchedulerTest. */
class SchedulerExtraTest {

    private fun scheduler(active: () -> Boolean = { true }): SchedulerImpl =
        SchedulerImpl(isOpModeActive = BooleanSupplier { active() })

    @Test
    fun `commands with no requirements run side by side`() {
        val s = scheduler()
        val a = RunForeverCommand()
        val b = RunForeverCommand()
        assertEquals(ScheduleResult.SCHEDULED, s.schedule(a))
        assertEquals(ScheduleResult.SCHEDULED, s.schedule(b))
        s.execute()
        assertEquals(1, a.loops)
        assertEquals(1, b.loops)
        assertEquals(setOf(a, b), s.runningCommands())
    }

    @Test
    fun `requiring returns null for a free token`() {
        val s = scheduler()
        assertNull(s.requiring("arm"))
        val holder = RunForeverCommand("arm")
        s.schedule(holder)
        assertSame(holder, s.requiring("arm"))
        s.cancel(holder)
        assertNull(s.requiring("arm"))
    }

    @Test
    fun `cancelling a command that is not scheduled does nothing`() {
        val s = scheduler()
        val cmd = TestCommand(listOf(true))
        s.cancel(cmd)
        assertEquals(0, cmd.ends)
        assertFalse(s.isScheduled(cmd))
    }

    @Test
    fun `a finished command can be scheduled again`() {
        val s = scheduler()
        val cmd = TestCommand(listOf(false, false))
        s.schedule(cmd)
        s.execute()
        assertFalse(s.isScheduled(cmd))
        assertEquals(ScheduleResult.SCHEDULED, s.schedule(cmd))
        s.execute()
        assertEquals(2, cmd.starts)
    }

    @Test
    fun `one newcomer interrupts every conflicting holder`() {
        val s = scheduler()
        val a = RunForeverCommand("arm")
        val b = RunForeverCommand("claw")
        s.schedule(a)
        s.schedule(b)
        s.execute()
        val newcomer = RunForeverCommand("arm", "claw")
        assertEquals(ScheduleResult.SCHEDULED, s.schedule(newcomer))
        assertEquals(EndCondition.INTERRUPTED, a.lastEndCondition)
        assertEquals(EndCondition.INTERRUPTED, b.lastEndCondition)
        assertFalse(s.isScheduled(a))
        assertFalse(s.isScheduled(b))
        assertTrue(s.isScheduled(newcomer))
    }

    @Test
    fun `higher priority newcomer interrupts a lower holder at once`() {
        val s = scheduler()
        val holder = RunForeverCommand("arm")
        s.schedule(holder)
        s.execute()
        val newcomer = RunForeverCommand("arm")
        newcomer.priority = 5
        assertEquals(ScheduleResult.SCHEDULED, s.schedule(newcomer))
        assertEquals(EndCondition.INTERRUPTED, holder.lastEndCondition)
    }

    @Test
    fun `blocked queue command waits behind a cancel-incoming holder`() {
        val s = scheduler()
        val holder = RunForeverCommand("arm")
        holder.interruptionBehavior = InterruptionBehavior.CANCEL_INCOMING
        s.schedule(holder)
        val newcomer = TestCommand(listOf(false), false, "arm")
        newcomer.blockedBehavior = BlockedBehavior.QUEUE
        assertEquals(ScheduleResult.QUEUED, s.schedule(newcomer))
        assertEquals(listOf(newcomer), s.queuedCommands())
        s.execute()
        assertEquals(0, newcomer.starts)
        s.cancel(holder)
        s.execute()
        s.execute()
        assertEquals(1, newcomer.starts)
        assertTrue(s.queuedCommands().isEmpty())
    }

    @Test
    fun `queued command is dropped while the opmode is inactive`() {
        var active = true
        val s = scheduler { active }
        val holder = RunForeverCommand("arm")
        holder.priority = 10
        holder.runsWhenDisabled = true
        s.schedule(holder)
        val newcomer = TestCommand(listOf(false), false, "arm")
        newcomer.blockedBehavior = BlockedBehavior.QUEUE
        assertEquals(ScheduleResult.QUEUED, s.schedule(newcomer))
        active = false
        s.execute()
        assertFalse(s.isScheduled(newcomer))
        assertEquals(0, newcomer.starts)
        assertTrue(s.isScheduled(holder))
    }

    @Test
    fun `suspended runs-when-disabled command resumes while inactive`() {
        var active = true
        val s = scheduler { active }
        val holder = TestCommand(listOf(true, true, false), false, "arm")
        holder.interruptionBehavior = InterruptionBehavior.SUSPEND_SELF
        holder.runsWhenDisabled = true
        s.schedule(holder)
        s.execute()
        val newcomer = TestCommand(listOf(false), false, "arm")
        newcomer.runsWhenDisabled = true
        s.schedule(newcomer)
        assertEquals(listOf(holder), s.suspendedCommands())
        active = false
        s.execute()
        // The newcomer finished and the holder may run while disabled,
        // so it resumes even though the OpMode is inactive.
        assertTrue(s.suspendedCommands().isEmpty())
        assertTrue(s.isScheduled(holder))
    }

    @Test
    fun `suspended command that may not run while disabled is cancelled`() {
        var active = true
        val s = scheduler { active }
        val holder = TestCommand(listOf(true, true, false), false, "arm")
        holder.interruptionBehavior = InterruptionBehavior.SUSPEND_SELF
        s.schedule(holder)
        s.execute()
        val newcomer = TestCommand(listOf(false), false, "arm")
        newcomer.runsWhenDisabled = true
        s.schedule(newcomer)
        assertEquals(listOf(holder), s.suspendedCommands())
        active = false
        s.execute()
        assertTrue(s.suspendedCommands().isEmpty())
        assertFalse(s.isScheduled(holder))
        assertEquals(EndCondition.INTERRUPTED, holder.lastEndCondition)
    }

    @Test
    fun `listeners see interrupted suspended and resumed`() {
        val s = scheduler()
        val events = ArrayList<String>()
        s.addEventListener(object : SchedulerEventListener {
            override fun onInterrupted(command: Command) {
                events.add("interrupted:${command.name}")
            }

            override fun onSuspended(command: Command) {
                events.add("suspended:${command.name}")
            }

            override fun onResumed(command: Command) {
                events.add("resumed:${command.name}")
            }
        })
        val victim = RunForeverCommand("arm")
        victim.name = "victim"
        s.schedule(victim)
        s.execute()
        val winner = TestCommand(listOf(false), false, "arm")
        s.schedule(winner)
        assertEquals(listOf("interrupted:victim"), events)

        val sleeper = TestCommand(listOf(true, false), false, "claw")
        sleeper.name = "sleeper"
        sleeper.interruptionBehavior = InterruptionBehavior.SUSPEND_SELF
        s.schedule(sleeper)
        s.execute()
        val taker = TestCommand(listOf(false), false, "claw")
        s.schedule(taker)
        s.execute()
        assertEquals(
            listOf(
                "interrupted:victim",
                "suspended:sleeper",
                "resumed:sleeper"
            ),
            events
        )
    }

    @Test
    fun `reset cancels everything and forgets triggers and listeners`() {
        val s = scheduler()
        var pressed = false
        var count = 0
        Trigger(BooleanSupplier { pressed }, s)
            .onTrue(Commands.runOnce(Runnable { count++ }))
        val events = ArrayList<String>()
        s.addEventListener(object : SchedulerEventListener {
            override fun onScheduled(command: Command) {
                events.add("scheduled")
            }

            override fun onCancelled(command: Command) {
                events.add("cancelled")
            }
        })
        val running = RunForeverCommand()
        s.schedule(running)
        s.execute()
        s.reset()
        assertFalse(s.isScheduled(running))
        assertEquals(EndCondition.INTERRUPTED, running.lastEndCondition)
        // The listener saw the reset cancellation, then was forgotten:
        // scheduling after reset reports nothing to it.
        assertEquals(listOf("scheduled", "cancelled"), events)
        s.schedule(RunForeverCommand())
        assertEquals(listOf("scheduled", "cancelled"), events)
        pressed = true
        s.execute()
        assertEquals(0, count)
    }

    @Test
    fun `scheduler exposes its clock and blackboard`() {
        val clock = FakeClock()
        val board = Blackboard()
        val s = SchedulerImpl(clock = clock, blackboard = board)
        assertSame(clock, s.clock())
        assertSame(board, s.blackboard())
    }

    @Test
    fun `trigger bindings fire and run in the same tick`() {
        val s = scheduler()
        var pressed = false
        var count = 0
        Trigger(BooleanSupplier { pressed }, s)
            .onTrue(Commands.runOnce(Runnable { count++ }))
        s.execute()
        assertEquals(0, count)
        pressed = true
        s.execute()
        assertEquals(1, count)
    }

    @Test
    fun `adding the same trigger twice polls it once`() {
        val s = scheduler()
        var pressed = false
        var count = 0
        val trigger = Trigger(BooleanSupplier { pressed }, s)
        trigger.onTrue(Commands.runOnce(Runnable { count++ }))
        s.addTrigger(trigger)
        s.addTrigger(trigger)
        pressed = true
        s.execute()
        assertEquals(1, count)
    }

    @Test
    fun `a command can schedule and cancel itself through the scheduler`() {
        val s = scheduler()
        lateinit var self: Command
        var ticks = 0
        self = Commands.run(Runnable {
            ticks++
            if (ticks == 2) s.cancel(self)
        })
        s.schedule(self)
        s.execute()
        s.execute()
        assertFalse(s.isScheduled(self))
        s.execute()
        assertEquals(2, ticks)
    }

    @Test
    fun `a command cancelled by an earlier command does not execute from the snapshot`() {
        val s = scheduler()
        val victim = RunForeverCommand("arm")
        val canceller = Commands.run(Runnable { s.cancel(victim) })
        s.schedule(canceller)
        s.schedule(victim)

        s.execute()

        assertEquals(0, victim.loops)
        assertFalse(s.isScheduled(victim))
    }

    @Test
    fun `a command suspended by an earlier command does not execute until resumed`() {
        val s = scheduler()
        val victim = RunForeverCommand("arm")
        victim.interruptionBehavior = InterruptionBehavior.SUSPEND_SELF
        val replacement = RunForeverCommand("arm")
        var replace = false
        s.schedule(Commands.run(Runnable {
            if (replace) s.schedule(replacement)
        }))
        s.schedule(victim)
        s.execute()

        replace = true
        s.execute()

        assertEquals(1, victim.loops)
        assertEquals(listOf(victim), s.suspendedCommands())
        assertSame(replacement, s.requiring("arm"))
    }

    @Test
    fun `self cancellation is not also reported as a natural finish`() {
        val s = scheduler()
        var finishes = 0
        s.addEventListener(object : SchedulerEventListener {
            override fun onFinished(command: Command) {
                finishes++
            }
        })
        lateinit var command: Command
        command = Commands.runOnce(Runnable { s.cancel(command) })
        s.schedule(command)

        s.execute()

        assertEquals(0, finishes)
        assertFalse(s.isScheduled(command))
    }

    @Test
    fun `cancelAll drops queued commands without ending them`() {
        val s = scheduler()
        val holder = RunForeverCommand("arm")
        holder.priority = 10
        s.schedule(holder)
        val queued = TestCommand(listOf(true), false, "arm")
        queued.blockedBehavior = BlockedBehavior.QUEUE
        s.schedule(queued)
        s.execute()
        s.cancelAll()
        assertFalse(s.isScheduled(holder))
        assertFalse(s.isScheduled(queued))
        assertEquals(0, queued.ends)
        assertEquals(EndCondition.INTERRUPTED, holder.lastEndCondition)
    }

    // ---- QueueScheduler ----

    @Test
    fun `queue scheduler reports queued then already running`() {
        val q = QueueScheduler()
        val cmd = RunForeverCommand()
        assertEquals(ScheduleResult.QUEUED, q.schedule(cmd))
        assertEquals(ScheduleResult.ALREADY_RUNNING, q.schedule(cmd))
        assertTrue(q.isScheduled(cmd))
    }

    @Test
    fun `queue scheduler execute on empty does nothing`() {
        val q = QueueScheduler()
        q.execute()
        q.execute()
    }

    @Test
    fun `queue scheduler self cancellation leaves the next command queued`() {
        val q = QueueScheduler()
        lateinit var first: Command
        first = Commands.runOnce(Runnable { q.cancel(first) })
        val second = TestCommand(listOf(false))
        q.schedule(first)
        q.schedule(second)

        q.execute()

        assertTrue(q.isScheduled(second))
        assertEquals(0, second.loops)
        q.execute()
        assertEquals(1, second.loops)
    }

    @Test
    fun `queue scheduler self cancellation of the only command does not throw`() {
        val q = QueueScheduler()
        lateinit var command: Command
        command = Commands.runOnce(Runnable { q.cancel(command) })
        q.schedule(command)

        q.execute()

        assertFalse(q.isScheduled(command))
    }

    @Test
    fun `queue scheduler does not cancel a command it does not own`() {
        val q = QueueScheduler()
        val command = RunForeverCommand()
        command.execute()

        q.cancel(command)

        assertEquals(0, command.ends)
        command.invalidate()
    }

    @Test
    fun `queue scheduler cancelling the head interrupts it and moves on`() {
        val q = QueueScheduler()
        val first = RunForeverCommand()
        val second = TestCommand(listOf(false))
        q.schedule(first)
        q.schedule(second)
        q.execute()
        assertEquals(1, first.loops)
        assertEquals(0, second.loops)
        q.cancel(first)
        assertEquals(EndCondition.INTERRUPTED, first.lastEndCondition)
        q.execute()
        assertEquals(1, second.loops)
        assertFalse(q.isScheduled(second))
    }

    @Test
    fun `queue scheduler cancelAll ends the head and drops the rest`() {
        val q = QueueScheduler()
        val first = RunForeverCommand()
        val second = TestCommand(listOf(true))
        q.schedule(first)
        q.schedule(second)
        q.execute()
        q.cancelAll()
        assertFalse(q.isScheduled(first))
        assertFalse(q.isScheduled(second))
        assertEquals(EndCondition.INTERRUPTED, first.lastEndCondition)
        assertEquals(0, second.ends)
    }

    @Test
    fun `queue scheduler reset is cancelAll`() {
        val q = QueueScheduler()
        val cmd = RunForeverCommand()
        q.schedule(cmd)
        q.execute()
        q.reset()
        assertFalse(q.isScheduled(cmd))
    }

    @Test
    fun `queue scheduler defaults requiring is null and suspended is empty`() {
        val q = QueueScheduler()
        assertNull(q.requiring("arm"))
        assertTrue(q.suspendedCommands().isEmpty())
    }

    @Test
    fun `queue scheduler exposes its blackboard`() {
        val board = Blackboard()
        assertSame(board, QueueScheduler(board).blackboard())
    }

    @Test
    fun `queue scheduler rejects a composed command`() {
        val inner = Commands.none()
        Commands.sequence(inner)
        assertThrows(IllegalStateException::class.java) {
            QueueScheduler().schedule(inner)
        }
    }

    @Test
    fun `queue scheduler ignores triggers and listeners`() {
        val q = QueueScheduler()
        var pressed = false
        var count = 0
        Trigger(BooleanSupplier { pressed }, q)
            .onTrue(Commands.runOnce(Runnable { count++ }))
        q.addEventListener(object : SchedulerEventListener {})
        pressed = true
        q.execute()
        assertEquals(0, count)
    }

    @Test
    fun `default scheduler instance exists and can be ticked`() {
        val instance = Scheduler.instance
        assertSame(instance, Scheduler.getInstance())
        val cmd = Commands.none()
        assertEquals(ScheduleResult.SCHEDULED, instance.schedule(cmd))
        assertTrue(instance.isScheduled(cmd))
        instance.execute()
        assertFalse(instance.isScheduled(cmd))
    }

    @Test
    fun `setInstance replaces the shared scheduler`() {
        val previous = Scheduler.instance
        val queue = QueueScheduler()
        try {
            Scheduler.setInstance(queue)
            assertSame(queue, Scheduler.instance)
            assertSame(queue, Scheduler.getInstance())
            val cmd = Commands.none()
            cmd.schedule()
            assertTrue(queue.isScheduled(cmd))
            queue.execute()
            assertFalse(queue.isScheduled(cmd))
        } finally {
            Scheduler.setInstance(previous)
        }
    }

    @Test
    fun `command schedule cancel and isScheduled use the default scheduler`() {
        val cmd = RunForeverCommand()
        assertFalse(cmd.isScheduled())
        assertEquals(ScheduleResult.SCHEDULED, cmd.schedule())
        assertTrue(cmd.isScheduled())
        Scheduler.instance.execute()
        assertEquals(1, cmd.loops)
        cmd.cancel()
        assertFalse(cmd.isScheduled())
        assertEquals(EndCondition.INTERRUPTED, cmd.lastEndCondition)
    }

    @Test
    fun `scheduler with a fake clock still runs commands`() {
        val clock = FakeClock()
        val s = SchedulerImpl(clock = clock)
        val cmd = TestCommand(listOf(false))
        s.schedule(cmd)
        clock.advanceMs(1000)
        s.execute()
        assertFalse(s.isScheduled(cmd))
        assertSame(clock, s.clock())
    }
}
