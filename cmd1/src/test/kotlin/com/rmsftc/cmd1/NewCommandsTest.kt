package com.rmsftc.cmd1

import com.rmsftc.cmd1.ConflictBehavior
import com.rmsftc.cmd1.InterruptionBehavior
import com.rmsftc.cmd1.ScheduleResult
import com.rmsftc.cmd1.cmd.CommandImpl
import com.rmsftc.cmd1.cmd.Commands
import com.rmsftc.cmd1.cmd.NotifierCommand
import com.rmsftc.cmd1.cmd.decorators.CallbackCommand
import com.rmsftc.cmd1.cmd.decorators.RepeatCommand
import com.rmsftc.cmd1.cmd.decorators.RetryCommand
import com.rmsftc.cmd1.scheduler.SchedulerImpl
import com.rmsftc.cmd1.trigger.Trigger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.BooleanSupplier
import java.util.function.IntSupplier

class NewCommandsTest {
    /** A command that finishes on its first tick every attempt, and reports
     * success once it has been attempted [succeedOnAttempt] times. */
    private class AttemptCommand(private val succeedOnAttempt: Int) : CommandImpl() {
        var attempts = 0
            private set
        var ends = 0
            private set
        val succeeded: Boolean
            get() = attempts >= succeedOnAttempt

        override fun start() {
            attempts++
        }

        override fun loop() {}
        override fun isRunning(): Boolean = false
        override fun end(endCondition: EndCondition) {
            ends++
        }
    }

    private fun runUntilDone(s: SchedulerImpl, command: CommandImpl, maxTicks: Int = 50) {
        var ticks = 0
        while (s.isScheduled(command) && ticks < maxTicks) {
            s.execute()
            ticks++
        }
    }

    // ---- RetryCommand ----

    @Test
    fun `retry succeeds on the second attempt`() {
        val s = SchedulerImpl()
        val attempt = AttemptCommand(succeedOnAttempt = 2)
        val retry = attempt.retryUntil(BooleanSupplier { attempt.succeeded }, 3)
        s.schedule(retry)
        runUntilDone(s, retry)
        assertFalse(s.isScheduled(retry))
        assertEquals(2, attempt.attempts)
        assertEquals(2, attempt.ends)
    }

    @Test
    fun `retry exhaustion runs 1 + maxRetries attempts and finishes`() {
        val s = SchedulerImpl()
        val attempt = AttemptCommand(succeedOnAttempt = Int.MAX_VALUE)
        val retry = RetryCommand(attempt, BooleanSupplier { false }, 2)
        s.schedule(retry)
        runUntilDone(s, retry)
        assertFalse(s.isScheduled(retry))
        assertEquals(3, attempt.attempts)
    }

    @Test
    fun `retry with a different retry command runs it for retries`() {
        val s = SchedulerImpl()
        val first = AttemptCommand(succeedOnAttempt = Int.MAX_VALUE)
        val second = AttemptCommand(succeedOnAttempt = 1)
        val retry = first.retryWith(second, BooleanSupplier { second.succeeded }, 1)
        s.schedule(retry)
        runUntilDone(s, retry)
        assertFalse(s.isScheduled(retry))
        assertEquals(1, first.attempts)
        assertEquals(1, second.attempts)
    }

    @Test
    fun `retry rejects negative maxRetries`() {
        val attempt = AttemptCommand(succeedOnAttempt = 1)
        assertThrows(IllegalArgumentException::class.java) {
            RetryCommand(attempt, BooleanSupplier { true }, -1)
        }
    }

    @Test
    fun `interrupting retry mid-attempt ends the child once`() {
        val s = SchedulerImpl()
        val child = RunForeverCommand()
        val retry = child.retryUntil(BooleanSupplier { false }, 2)
        s.schedule(retry)
        s.execute()
        s.cancel(retry)
        assertEquals(1, child.ends)
        assertEquals(EndCondition.INTERRUPTED, child.lastEndCondition)
    }

    // ---- PerpetualCommand ----

    @Test
    fun `perpetual never finishes and does not restart the child`() {
        val s = SchedulerImpl()
        val child = TestCommand(listOf(false))
        val perpetual = child.perpetually()
        s.schedule(perpetual)
        repeat(5) { s.execute() }
        assertTrue(s.isScheduled(perpetual))
        assertEquals(1, child.starts)
        assertEquals(5, child.loops)
        assertEquals(0, child.ends)
        s.cancel(perpetual)
        assertEquals(1, child.ends)
        assertEquals(EndCondition.INTERRUPTED, child.lastEndCondition)
    }

    // ---- CallbackCommand ----

    @Test
    fun `callback fires once when its condition becomes true`() {
        val s = SchedulerImpl()
        val wrapped = RunForeverCommand()
        var condition = false
        var fired = 0
        val callback = wrapped.`when`(BooleanSupplier { condition }, Runnable { fired++ })
        s.schedule(callback)
        s.execute()
        assertEquals(0, fired)
        condition = true
        s.execute()
        assertEquals(1, fired)
        s.execute()
        s.execute()
        assertEquals(1, fired)
        // Interrupting the wrapper interrupts the wrapped command.
        s.cancel(callback)
        assertEquals(1, wrapped.ends)
        assertEquals(EndCondition.INTERRUPTED, wrapped.lastEndCondition)
    }

    @Test
    fun `callback when-command schedules it once`() {
        val s = SchedulerImpl()
        var condition = false
        var ran = 0
        val callback = CallbackCommand(
            RunForeverCommand(), s
        ).`when`(
            BooleanSupplier { condition },
            Commands.runOnce(Runnable { ran++ })
        )
        s.schedule(callback)
        s.execute()
        condition = true
        s.execute()
        s.execute()
        assertEquals(1, ran)
        s.cancel(callback)
    }

    // ---- Bounded repeat ----

    @Test
    fun `repeat times runs exactly that many cycles`() {
        val s = SchedulerImpl()
        val child = TestCommand(listOf(false))
        val repeat = child.repeatedly(3)
        s.schedule(repeat)
        runUntilDone(s, repeat)
        assertFalse(s.isScheduled(repeat))
        assertEquals(3, child.starts)
    }

    @Test
    fun `repeat until stops after a cycle once the condition is true`() {
        val s = SchedulerImpl()
        val child = TestCommand(listOf(false))
        val repeat = child.repeatedly(BooleanSupplier { child.starts >= 2 })
        s.schedule(repeat)
        runUntilDone(s, repeat)
        assertFalse(s.isScheduled(repeat))
        assertEquals(2, child.starts)
    }

    @Test
    fun `repeat dynamic count is read at start`() {
        val s = SchedulerImpl()
        val child = TestCommand(listOf(false))
        val repeat = RepeatCommand(child, IntSupplier { 2 })
        s.schedule(repeat)
        runUntilDone(s, repeat)
        assertFalse(s.isScheduled(repeat))
        assertEquals(2, child.starts)
    }

    @Test
    fun `repeat dynamic count of zero finishes without running`() {
        val s = SchedulerImpl()
        val child = TestCommand(listOf(false))
        val repeat = RepeatCommand(child, IntSupplier { 0 })
        s.schedule(repeat)
        s.execute()
        assertFalse(s.isScheduled(repeat))
        assertEquals(0, child.starts)
    }

    @Test
    fun `repeat fixed times must be positive`() {
        val child = TestCommand(listOf(false))
        assertThrows(IllegalArgumentException::class.java) {
            child.repeatedly(0)
        }
    }

    // ---- NotifierCommand ----

    @Test
    fun `notifier runs repeatedly and stops after cancel`() {
        val s = SchedulerImpl()
        val count = AtomicInteger(0)
        val latch = CountDownLatch(3)
        val notifier = NotifierCommand(
            Runnable {
                count.incrementAndGet()
                latch.countDown()
            },
            10
        )
        s.schedule(notifier)
        s.execute()
        assertTrue(latch.await(2, TimeUnit.SECONDS), "notifier did not run 3 times")
        s.cancel(notifier)
        val stoppedAt = count.get()
        Thread.sleep(60)
        assertEquals(stoppedAt, count.get())
    }

    // ---- onInterrupt / afterTime / thenWait ----

    @Test
    fun `onInterrupt runs its callback on cancel`() {
        val s = SchedulerImpl()
        var fired = 0
        val command = Commands.onInterrupt(Runnable { fired++ })
        s.schedule(command)
        s.execute()
        s.execute()
        assertTrue(s.isScheduled(command))
        assertEquals(0, fired)
        s.cancel(command)
        assertEquals(1, fired)
    }

    @Test
    fun `afterTime waits before running`() {
        val s = SchedulerImpl()
        var ran = false
        val command = Commands.runOnce(Runnable { ran = true }).afterTime(30)
        s.schedule(command)
        s.execute()
        assertFalse(ran)
        Thread.sleep(50)
        runUntilDone(s, command)
        assertTrue(ran)
        assertFalse(s.isScheduled(command))
    }

    @Test
    fun `thenWait runs first, then waits`() {
        val s = SchedulerImpl()
        var ran = false
        val command = Commands.runOnce(Runnable { ran = true }).thenWait(30)
        s.schedule(command)
        s.execute()
        assertTrue(ran)
        assertTrue(s.isScheduled(command))
        Thread.sleep(50)
        runUntilDone(s, command)
        assertFalse(s.isScheduled(command))
    }

    // ---- Trigger.multiPress / ifTrue ----

    @Test
    fun `multiPress fires on two presses inside the window`() {
        val clock = FakeClock()
        val s = SchedulerImpl(clock = clock)
        var value = false
        var count = 0
        Trigger(BooleanSupplier { value }, s, clock)
            .multiPress(2, 500)
            .onTrue(Commands.runOnce(Runnable { count++ }))
        value = true
        s.execute()
        value = false
        s.execute()
        clock.advanceMs(100)
        value = true
        s.execute()
        assertEquals(1, count)
    }

    @Test
    fun `multiPress does not fire when presses are outside the window`() {
        val clock = FakeClock()
        val s = SchedulerImpl(clock = clock)
        var value = false
        var count = 0
        Trigger(BooleanSupplier { value }, s, clock)
            .multiPress(2, 500)
            .onTrue(Commands.runOnce(Runnable { count++ }))
        value = true
        s.execute()
        value = false
        s.execute()
        clock.advanceMs(600)
        value = true
        s.execute()
        assertEquals(0, count)
        // That press started a new count, so one more inside the window fires.
        value = false
        s.execute()
        clock.advanceMs(100)
        value = true
        s.execute()
        assertEquals(1, count)
    }

    @Test
    fun `ifTrue keeps its rising-edge behavior`() {
        val s = SchedulerImpl()
        var value = false
        var count = 0
        Trigger(BooleanSupplier { value }, s)
            .ifTrue(Commands.runOnce(Runnable { count++ }))
        s.execute()
        assertEquals(0, count)
        value = true
        s.execute()
        assertEquals(1, count)
        // Still true, but no new rising edge: not scheduled again.
        s.execute()
        assertEquals(1, count)
    }

    @Test
    fun `whileTrueContinuous is level-triggered and restarts a finished command`() {
        val s = SchedulerImpl()
        var value = false
        var count = 0
        Trigger(BooleanSupplier { value }, s)
            .whileTrueContinuous(Commands.runOnce(Runnable { count++ }))
        s.execute()
        assertEquals(0, count)
        value = true
        s.execute()
        assertEquals(1, count)
        // Still true: the finished command is scheduled again next poll.
        s.execute()
        assertEquals(2, count)
        value = false
        s.execute()
        assertEquals(2, count)
    }

    // ---- Commands.await ----

    @Test
    fun `await finishes when the inner command finishes`() {
        val s = SchedulerImpl()
        var ran = false
        val inner = Commands.runOnce(Runnable { ran = true })
        val await = Commands.await(inner, s)
        s.schedule(await)
        runUntilDone(s, await)
        assertTrue(ran)
        assertFalse(s.isScheduled(await))
        assertFalse(s.isScheduled(inner))
    }

    @Test
    fun `interrupting await does not cancel the inner command`() {
        val s = SchedulerImpl()
        val inner = RunForeverCommand()
        val await = Commands.await(inner, s)
        s.schedule(await)
        s.execute()
        s.execute()
        assertTrue(s.isScheduled(inner))
        s.cancel(await)
        assertTrue(s.isScheduled(inner))
        assertEquals(0, inner.ends)
        s.cancel(inner)
    }

    // ---- Suspend / resume ----

    /** A command that records its lifecycle and runs until cancelled. */
    private class RecordingCommand(
        private val finishAfterLoops: Int = Int.MAX_VALUE,
        vararg tokens: Any
    ) : CommandImpl() {
        var starts = 0
            private set
        var loops = 0
            private set
        val endConditions = ArrayList<EndCondition>()

        init {
            addRequirements(*tokens)
        }

        override fun start() {
            starts++
        }

        override fun loop() {
            loops++
        }

        override fun isRunning(): Boolean = (loops < finishAfterLoops)
        override fun end(endCondition: EndCondition) {
            endConditions.add(endCondition)
        }
    }

    @Test
    fun `suspended command resumes without restarting`() {
        val s = SchedulerImpl()
        val holder = RecordingCommand(tokens = arrayOf("arm"))
        holder.interruptionBehavior = InterruptionBehavior.SUSPEND_SELF
        val incoming = RunForeverCommand("arm")
        s.schedule(holder)
        s.execute()
        assertEquals(1, holder.starts)
        assertEquals(1, holder.loops)

        // Equal-priority conflict: holder suspends, incoming runs.
        assertEquals(ScheduleResult.SCHEDULED, s.schedule(incoming))
        assertTrue(s.isScheduled(holder))
        assertEquals(listOf(EndCondition.SUSPENDED), holder.endConditions)
        s.execute()
        assertEquals(1, holder.loops)

        // Requirements free up: holder resumes, start() does not run again.
        s.cancel(incoming)
        s.execute()
        assertEquals(1, holder.starts)
        s.execute()
        assertEquals(2, holder.loops)
        s.cancel(holder)
        assertEquals(
            listOf(EndCondition.SUSPENDED, EndCondition.INTERRUPTED),
            holder.endConditions
        )
    }

    @Test
    fun `cancel while suspended ends interrupted`() {
        val s = SchedulerImpl()
        val holder = RecordingCommand(tokens = arrayOf("arm"))
        holder.interruptionBehavior = InterruptionBehavior.SUSPEND_SELF
        val incoming = RunForeverCommand("arm")
        s.schedule(holder)
        s.execute()
        s.schedule(incoming)
        assertTrue(s.isScheduled(holder))
        s.cancel(holder)
        assertFalse(s.isScheduled(holder))
        assertEquals(
            listOf(EndCondition.SUSPENDED, EndCondition.INTERRUPTED),
            holder.endConditions
        )
        s.cancel(incoming)
        s.execute()
        assertEquals(1, holder.loops)
    }

    @Test
    fun `cancelAll ends suspended commands interrupted`() {
        val s = SchedulerImpl()
        val holder = RecordingCommand(tokens = arrayOf("arm"))
        holder.interruptionBehavior = InterruptionBehavior.SUSPEND_SELF
        s.schedule(holder)
        s.execute()
        s.schedule(RunForeverCommand("arm"))
        s.cancelAll()
        assertFalse(s.isScheduled(holder))
        assertEquals(
            listOf(EndCondition.SUSPENDED, EndCondition.INTERRUPTED),
            holder.endConditions
        )
    }

    @Test
    fun `group suspends and resumes mid-sequence`() {
        val s = SchedulerImpl()
        val first = RecordingCommand(finishAfterLoops = 3, tokens = arrayOf("arm"))
        var secondRan = false
        val group = Commands.sequence(
            first,
            Commands.runOnce(Runnable { secondRan = true })
        ).withInterruptBehavior(InterruptionBehavior.SUSPEND_SELF)
        s.schedule(group)
        s.execute()
        assertEquals(1, first.loops)

        val incoming = RunForeverCommand("arm")
        s.schedule(incoming)
        s.execute()
        assertEquals(1, first.loops)
        assertFalse(secondRan)

        s.cancel(incoming)
        runUntilDone(s, group)
        assertEquals(1, first.starts)
        assertTrue(secondRan)
        assertFalse(s.isScheduled(group))
    }

    // ---- ConflictBehavior ----

    @Test
    fun `conflict CANCEL rejects the incoming command`() {
        val s = SchedulerImpl()
        val holder = RunForeverCommand("arm")
        val incoming = RunForeverCommand("arm")
            .withConflictBehavior(ConflictBehavior.CANCEL)
        s.schedule(holder)
        s.execute()
        assertEquals(
            ScheduleResult.REJECTED_BY_RUNNING_COMMAND,
            s.schedule(incoming)
        )
        assertTrue(s.isScheduled(holder))
        assertFalse(s.isScheduled(incoming))
        assertEquals(0, holder.ends)
    }

    @Test
    fun `conflict QUEUE waits and starts when requirements free`() {
        val s = SchedulerImpl()
        val holder = RunForeverCommand("arm")
        val incomingInner = RunForeverCommand("arm")
        val incoming = incomingInner
            .withConflictBehavior(ConflictBehavior.QUEUE)
        s.schedule(holder)
        s.execute()
        assertEquals(ScheduleResult.QUEUED, s.schedule(incoming))
        s.execute()
        // Still waiting: holder was not interrupted.
        assertTrue(s.isScheduled(holder))
        assertEquals(0, holder.ends)
        s.cancel(holder)
        s.execute()
        assertTrue(s.isScheduled(incoming))
        s.execute()
        assertTrue(incomingInner.loops > 0)
        s.cancel(incoming)
    }

    @Test
    fun `conflict OVERRIDE is the default and takes over`() {
        val s = SchedulerImpl()
        val holder = RunForeverCommand("arm")
        val incoming = RunForeverCommand("arm")
        assertEquals(ConflictBehavior.OVERRIDE, incoming.conflictBehavior)
        assertEquals(
            InterruptionBehavior.CANCEL_SELF,
            incoming.interruptionBehavior
        )
        s.schedule(holder)
        s.execute()
        assertEquals(ScheduleResult.SCHEDULED, s.schedule(incoming))
        assertFalse(s.isScheduled(holder))
        assertEquals(EndCondition.INTERRUPTED, holder.lastEndCondition)
        assertTrue(s.isScheduled(incoming))
    }

    @Test
    fun `CANCEL_INCOMING holder rejects regardless of conflict behavior`() {
        val s = SchedulerImpl()
        val holder = RunForeverCommand("arm")
        holder.interruptionBehavior = InterruptionBehavior.CANCEL_INCOMING
        val incoming = RunForeverCommand("arm")
            .withConflictBehavior(ConflictBehavior.QUEUE)
        s.schedule(holder)
        s.execute()
        // BlockedBehavior is CANCEL, so the rejection is not queued either.
        assertEquals(
            ScheduleResult.REJECTED_BY_RUNNING_COMMAND,
            s.schedule(incoming)
        )
        assertFalse(s.isScheduled(incoming))
        assertTrue(s.isScheduled(holder))
    }
}
