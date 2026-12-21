package com.rmsftc.cmd1

import com.rmsftc.cmd1.cmd.CommandImpl
import com.rmsftc.cmd1.cmd.Commands
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.cmd1.cmd.decorators.CallbackCommand
import com.rmsftc.cmd1.cmd.decorators.ConflictBehaviorCommand
import com.rmsftc.cmd1.cmd.decorators.FinallyDoCommand
import com.rmsftc.cmd1.cmd.decorators.InterruptBehaviorCommand
import com.rmsftc.cmd1.cmd.decorators.NamedCommand
import com.rmsftc.cmd1.cmd.decorators.PerpetualCommand
import com.rmsftc.cmd1.cmd.decorators.RepeatCommand
import com.rmsftc.cmd1.cmd.decorators.RetryCommand
import com.rmsftc.cmd1.cmd.decorators.RunsWhenDisabledCommand
import com.rmsftc.cmd1.cmd.decorators.WrapperCommand
import com.rmsftc.cmd1.cmd.forking.AwaitCommand
import com.rmsftc.cmd1.cmd.forking.ProxyCommand
import com.rmsftc.cmd1.cmd.forking.ScheduleCommand
import com.rmsftc.cmd1.cmd.groups.ParallelCommandGroup
import com.rmsftc.cmd1.cmd.groups.ParallelDeadlineGroup
import com.rmsftc.cmd1.cmd.groups.ParallelRaceGroup
import com.rmsftc.cmd1.cmd.groups.SequentialCommandGroup
import com.rmsftc.cmd1.cmd.selectors.BranchCommand
import com.rmsftc.cmd1.cmd.selectors.ConditionalCommand
import com.rmsftc.cmd1.cmd.selectors.DeferredCommand
import com.rmsftc.cmd1.cmd.selectors.MatchCommand
import com.rmsftc.cmd1.cmd.selectors.SelectCommand
import com.rmsftc.cmd1.scheduler.SchedulerImpl
import java.util.EnumMap
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import java.util.function.Supplier
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Decorators, groups, selectors, and forking commands: the edges the
 * main test files do not already cover. */
class DecoratorsExtraTest {

    // ---- CommandImpl decorator methods ----

    @Test
    fun `andThen with an action runs it after the command`() {
        val events = ArrayList<String>()
        val cmd = Commands.runOnce(Runnable { events.add("first") })
            .andThen(Runnable { events.add("second") })
        assertFalse(cmd.execute())
        assertEquals(listOf("first", "second"), events)
    }

    @Test
    fun `beforeStarting runs the other command first`() {
        val events = ArrayList<String>()
        val cmd = Commands.runOnce(Runnable { events.add("main") })
            .beforeStarting(Commands.runOnce(Runnable { events.add("before") }))
        assertFalse(cmd.execute())
        assertEquals(listOf("before", "main"), events)
    }

    @Test
    fun `beforeStarting with an action runs the action first`() {
        val events = ArrayList<String>()
        val cmd = Commands.runOnce(Runnable { events.add("main") })
            .beforeStarting(Runnable { events.add("before") })
        assertFalse(cmd.execute())
        assertEquals(listOf("before", "main"), events)
    }

    @Test
    fun `alongWith runs both and finishes when both finish`() {
        val slow = TestCommand(listOf(true, false))
        val fast = TestCommand(listOf(false))
        val cmd = slow.alongWith(fast)
        assertTrue(cmd.execute())
        assertFalse(cmd.execute())
    }

    @Test
    fun `raceWith finishes when either finishes`() {
        val slow = RunForeverCommand()
        val cmd = slow.raceWith(TestCommand(listOf(false)))
        assertFalse(cmd.execute())
        assertEquals(EndCondition.INTERRUPTED, slow.lastEndCondition)
    }

    @Test
    fun `deadlineWith finishes when the deadline finishes`() {
        val main = RunForeverCommand()
        val cmd = main.deadlineWith(TestCommand(listOf(true, false)))
        assertTrue(cmd.execute())
        assertFalse(cmd.execute())
        assertEquals(EndCondition.INTERRUPTED, main.lastEndCondition)
    }

    @Test
    fun `withDeadline finishes when this command finishes`() {
        val other = RunForeverCommand()
        val cmd = TestCommand(listOf(false)).withDeadline(other)
        assertFalse(cmd.execute())
        assertEquals(EndCondition.INTERRUPTED, other.lastEndCondition)
    }

    @Test
    fun `onlyWhile ends the command when the condition goes false`() {
        var allowed = true
        val inner = RunForeverCommand()
        val cmd = inner.onlyWhile(BooleanSupplier { allowed })
        assertTrue(cmd.execute())
        allowed = false
        assertFalse(cmd.execute())
        assertEquals(EndCondition.INTERRUPTED, inner.lastEndCondition)
    }

    @Test
    fun `repeatedly without a bound never finishes`() {
        var count = 0
        val cmd = Commands.runOnce(Runnable { count++ }).repeatedly()
        assertTrue(cmd.execute())
        assertTrue(cmd.execute())
        assertTrue(cmd.execute())
        assertEquals(3, count)
    }

    @Test
    fun `finallyDo with a runnable runs on natural finish`() {
        var count = 0
        val cmd = Commands.none().finallyDo(Runnable { count++ })
        assertFalse(cmd.execute())
        assertEquals(1, count)
    }

    @Test
    fun `withInterruptBehavior overrides the behavior`() {
        val cmd = Commands.idle()
            .withInterruptBehavior(InterruptionBehavior.CANCEL_INCOMING)
        assertEquals(
            InterruptionBehavior.CANCEL_INCOMING, cmd.interruptionBehavior
        )
    }

    @Test
    fun `withConflictBehavior overrides the behavior`() {
        val cmd = Commands.idle().withConflictBehavior(ConflictBehavior.QUEUE)
        assertEquals(ConflictBehavior.QUEUE, cmd.conflictBehavior)
    }

    @Test
    fun `ignoringDisable sets runsWhenDisabled`() {
        assertTrue(Commands.idle().ignoringDisable(true).runsWhenDisabled)
        assertFalse(Commands.idle().ignoringDisable(false).runsWhenDisabled)
    }

    @Test
    fun `asProxy on an explicit scheduler ends with the inner command`() {
        val scheduler = SchedulerImpl()
        val inner = TestCommand(listOf(true, false))
        val proxy = inner.asProxy(scheduler)
        scheduler.schedule(proxy)
        scheduler.execute()
        assertTrue(scheduler.isScheduled(proxy))
        scheduler.execute()
        scheduler.execute()
        // The proxy notices the inner command ended one tick later.
        scheduler.execute()
        assertFalse(scheduler.isScheduled(proxy))
    }

    // ---- WrapperCommand subclasses ----

    @Test
    fun `wrapper copies requirements priority behaviors and name`() {
        val inner = TestCommand(listOf(true), false, "arm")
        inner.priority = 5
        inner.interruptionBehavior = InterruptionBehavior.SUSPEND_SELF
        inner.blockedBehavior = BlockedBehavior.QUEUE
        inner.conflictBehavior = ConflictBehavior.CANCEL
        inner.runsWhenDisabled = true
        inner.name = "inner"
        val wrapped = NamedCommand(inner, "outer")
        assertEquals(setOf("arm"), wrapped.requirements)
        assertEquals(5, wrapped.priority)
        assertEquals(
            InterruptionBehavior.SUSPEND_SELF, wrapped.interruptionBehavior
        )
        assertEquals(BlockedBehavior.QUEUE, wrapped.blockedBehavior)
        assertEquals(ConflictBehavior.CANCEL, wrapped.conflictBehavior)
        assertTrue(wrapped.runsWhenDisabled)
        assertEquals("outer", wrapped.name)
    }

    @Test
    fun `wrapper drives the wrapped command through execute`() {
        val inner = TestCommand(listOf(true, false))
        val wrapped = object : WrapperCommand(inner) {}
        assertTrue(wrapped.execute())
        assertFalse(wrapped.execute())
        assertEquals(1, inner.starts)
        assertEquals(EndCondition.NATURALLY, inner.lastEndCondition)
    }

    @Test
    fun `wrapper invalidate and suspend forward to the wrapped command`() {
        val inner = TestCommand(listOf(true, true, false))
        val wrapped = object : WrapperCommand(inner) {}
        assertTrue(wrapped.execute())
        wrapped.suspend()
        assertEquals(EndCondition.SUSPENDED, inner.lastEndCondition)
        assertTrue(wrapped.execute())
        assertEquals(1, inner.starts)
        wrapped.invalidate()
        assertEquals(EndCondition.INTERRUPTED, inner.lastEndCondition)
    }

    @Test
    fun `finallyDo hook runs exactly once even if invalidated after finish`() {
        val seen = ArrayList<EndCondition>()
        val cmd = FinallyDoCommand(
            Commands.none(), Consumer { seen.add(it) }
        )
        assertFalse(cmd.execute())
        cmd.invalidate()
        assertEquals(listOf(EndCondition.NATURALLY), seen)
    }

    @Test
    fun `finallyDo hook sees interrupted on invalidate`() {
        val seen = ArrayList<EndCondition>()
        val cmd = FinallyDoCommand(
            RunForeverCommand(), Consumer { seen.add(it) }
        )
        assertTrue(cmd.execute())
        cmd.invalidate()
        assertEquals(listOf(EndCondition.INTERRUPTED), seen)
    }

    @Test
    fun `interrupt behavior command class sets the behavior`() {
        val cmd = InterruptBehaviorCommand(
            Commands.idle(), InterruptionBehavior.SUSPEND_SELF
        )
        assertEquals(
            InterruptionBehavior.SUSPEND_SELF, cmd.interruptionBehavior
        )
    }

    @Test
    fun `runs when disabled command class sets the flag`() {
        assertTrue(
            RunsWhenDisabledCommand(Commands.idle(), true).runsWhenDisabled
        )
    }

    @Test
    fun `conflict behavior command class sets the behavior`() {
        val cmd = ConflictBehaviorCommand(
            Commands.idle(), ConflictBehavior.CANCEL
        )
        assertEquals(ConflictBehavior.CANCEL, cmd.conflictBehavior)
    }

    // ---- CallbackCommand ----

    @Test
    fun `callback copies the wrapped command properties`() {
        val inner = TestCommand(listOf(true), false, "arm")
        inner.priority = 3
        inner.name = "inner"
        val cmd = CallbackCommand(inner)
        assertEquals(setOf("arm"), cmd.requirements)
        assertEquals(3, cmd.priority)
        assertEquals("inner", cmd.name)
    }

    @Test
    fun `callback fires on the tick the wrapped command finishes`() {
        var count = 0
        val cmd = CallbackCommand(TestCommand(listOf(false)))
            .`when`(BooleanSupplier { true }, Runnable { count++ })
        assertFalse(cmd.execute())
        assertEquals(1, count)
    }

    @Test
    fun `callback can fire again when the command restarts`() {
        var count = 0
        val cmd = CallbackCommand(Commands.runOnce(Runnable {}))
            .`when`(BooleanSupplier { true }, Runnable { count++ })
        assertFalse(cmd.execute())
        assertFalse(cmd.execute())
        assertEquals(2, count)
    }

    @Test
    fun `interrupting a callback command interrupts the wrapped command`() {
        val inner = RunForeverCommand()
        val cmd = CallbackCommand(inner)
        assertTrue(cmd.execute())
        cmd.invalidate()
        assertEquals(EndCondition.INTERRUPTED, inner.lastEndCondition)
    }

    // ---- Repeat / Retry / Perpetual edges ----

    @Test
    fun `repeat suspends and resumes the child mid-cycle`() {
        val inner = TestCommand(listOf(true, true, false), repeatLast = false)
        val cmd = RepeatCommand(inner, 1)
        assertTrue(cmd.execute())
        cmd.suspend()
        assertEquals(EndCondition.SUSPENDED, inner.lastEndCondition)
        assertTrue(cmd.execute())
        assertEquals(1, inner.starts)
        assertFalse(cmd.execute())
    }

    @Test
    fun `retry with zero retries runs one attempt`() {
        var attempts = 0
        val cmd = RetryCommand(
            Commands.runOnce(Runnable { attempts++ }),
            BooleanSupplier { false },
            0
        )
        assertFalse(cmd.execute())
        assertEquals(1, attempts)
    }

    @Test
    fun `retry stops as soon as the success condition holds`() {
        var attempts = 0
        val cmd = RetryCommand(
            Commands.runOnce(Runnable { attempts++ }),
            BooleanSupplier { true },
            5
        )
        assertFalse(cmd.execute())
        assertEquals(1, attempts)
    }

    @Test
    fun `retry merges requirements and takes the higher priority`() {
        val first = TestCommand(listOf(false), false, "arm")
        first.priority = 2
        val second = TestCommand(listOf(false), false, "claw")
        second.priority = 7
        val cmd = RetryCommand(first, second, BooleanSupplier { true }, 1)
        assertEquals(setOf("arm", "claw"), cmd.requirements)
        assertEquals(7, cmd.priority)
    }

    @Test
    fun `perpetual drives a plain Command child and ignores its finish`() {
        var ticks = 0
        var invalidated = false
        val child = object : Command {
            override fun execute(): Boolean {
                ticks++
                return false
            }

            override fun invalidate() {
                invalidated = true
            }
        }
        val cmd = PerpetualCommand(child)
        assertTrue(cmd.execute())
        assertTrue(cmd.execute())
        assertEquals(2, ticks)
        cmd.invalidate()
        assertTrue(invalidated)
    }

    @Test
    fun `perpetual invalidate before start does not end the child`() {
        val inner = TestCommand(listOf(true))
        val cmd = PerpetualCommand(inner)
        cmd.invalidate()
        assertEquals(0, inner.ends)
        assertTrue(cmd.execute())
        assertEquals(1, inner.starts)
    }

    @Test
    fun `perpetual suspend and resume keeps looping without restart`() {
        val inner = TestCommand(listOf(true), repeatLast = true)
        val cmd = PerpetualCommand(inner)
        assertTrue(cmd.execute())
        cmd.suspend()
        assertEquals(EndCondition.SUSPENDED, inner.lastEndCondition)
        assertTrue(cmd.execute())
        assertEquals(1, inner.starts)
    }

    // ---- Groups ----

    @Test
    fun `groups reject zero children`() {
        assertThrows(IllegalArgumentException::class.java) {
            SequentialCommandGroup()
        }
        assertThrows(IllegalArgumentException::class.java) {
            ParallelCommandGroup()
        }
        assertThrows(IllegalArgumentException::class.java) {
            ParallelRaceGroup()
        }
    }

    @Test
    fun `group requirements are the union and priority is the max`() {
        val a = TestCommand(listOf(true), false, "arm")
        a.priority = 1
        val b = TestCommand(listOf(true), false, "claw")
        b.priority = 9
        val group = SequentialCommandGroup(a, b)
        assertEquals(setOf("arm", "claw"), group.requirements)
        assertEquals(9, group.priority)
    }

    @Test
    fun `group interruption behavior is cancel-self if any child is`() {
        val a = TestCommand(listOf(true))
        a.interruptionBehavior = InterruptionBehavior.CANCEL_INCOMING
        val b = TestCommand(listOf(true))
        val group = ParallelCommandGroup(a, b)
        assertEquals(
            InterruptionBehavior.CANCEL_SELF, group.interruptionBehavior
        )
    }

    @Test
    fun `group interruption behavior is suspend-self over cancel-incoming`() {
        val a = TestCommand(listOf(true))
        a.interruptionBehavior = InterruptionBehavior.CANCEL_INCOMING
        val b = TestCommand(listOf(true))
        b.interruptionBehavior = InterruptionBehavior.SUSPEND_SELF
        val group = ParallelCommandGroup(a, b)
        assertEquals(
            InterruptionBehavior.SUSPEND_SELF, group.interruptionBehavior
        )
    }

    @Test
    fun `group runs when disabled only if every child does`() {
        val a = TestCommand(listOf(true))
        a.runsWhenDisabled = true
        val b = TestCommand(listOf(true))
        b.runsWhenDisabled = true
        assertTrue(ParallelCommandGroup(a, b).runsWhenDisabled)
        val c = TestCommand(listOf(true))
        val d = TestCommand(listOf(true))
        d.runsWhenDisabled = true
        assertFalse(ParallelCommandGroup(c, d).runsWhenDisabled)
    }

    @Test
    fun `parallel does not retick finished children`() {
        val fast = TestCommand(listOf(false))
        val slow = TestCommand(listOf(true, true, false))
        val group = ParallelCommandGroup(fast, slow)
        assertTrue(group.execute())
        assertTrue(group.execute())
        assertFalse(group.execute())
        assertEquals(1, fast.loops)
        assertEquals(3, slow.loops)
    }

    @Test
    fun `deadline keeps running when a non-deadline child finishes first`() {
        val deadline = TestCommand(listOf(true, true, false))
        val other = TestCommand(listOf(false))
        val group = ParallelDeadlineGroup(deadline, other)
        assertTrue(group.execute())
        assertTrue(group.execute())
        assertFalse(group.execute())
    }

    @Test
    fun `sequential group can run again after finishing`() {
        var count = 0
        val group = SequentialCommandGroup(
            Commands.runOnce(Runnable { count++ }),
            Commands.runOnce(Runnable { count++ })
        )
        assertFalse(group.execute())
        assertFalse(group.execute())
        assertEquals(4, count)
    }

    @Test
    fun `race suspends the losers instead of interrupting them`() {
        val a = TestCommand(listOf(true, true, false))
        val b = TestCommand(listOf(true, true, false))
        val group = ParallelRaceGroup(a, b)
        assertTrue(group.execute())
        group.suspend()
        assertEquals(EndCondition.SUSPENDED, a.lastEndCondition)
        assertEquals(EndCondition.SUSPENDED, b.lastEndCondition)
        assertTrue(group.execute())
        assertEquals(1, a.starts)
        assertFalse(group.execute())
    }

    // ---- Selectors ----

    @Test
    fun `selectors reject empty command sets`() {
        assertThrows(IllegalArgumentException::class.java) {
            SelectCommand(emptyMap<String, Command>(), Supplier { "a" })
        }
        assertThrows(IllegalArgumentException::class.java) {
            BranchCommand(emptyMap())
        }
        assertThrows(IllegalArgumentException::class.java) {
            MatchCommand(
                EnumMap<Mode, Command>(Mode::class.java), Supplier { Mode.LEFT }
            )
        }
    }

    enum class Mode { LEFT, RIGHT }

    @Test
    fun `select with an unknown key throws at start`() {
        val cmd = SelectCommand(
            mapOf("a" to Commands.none()), Supplier { "missing" }
        )
        assertThrows(IllegalStateException::class.java) { cmd.execute() }
    }

    @Test
    fun `match with an unknown key throws at start`() {
        val map = EnumMap<Mode, Command>(Mode::class.java)
        map[Mode.LEFT] = Commands.none()
        val cmd = MatchCommand(map, Supplier { Mode.RIGHT })
        assertThrows(IllegalStateException::class.java) { cmd.execute() }
    }

    @Test
    fun `conditional merges requirements of both branches`() {
        val cmd = ConditionalCommand(
            TestCommand(listOf(false), false, "arm"),
            TestCommand(listOf(false), false, "claw"),
            BooleanSupplier { true }
        )
        assertEquals(setOf("arm", "claw"), cmd.requirements)
    }

    @Test
    fun `interrupting a selector interrupts the chosen child only`() {
        val chosen = RunForeverCommand()
        val other = RunForeverCommand()
        val cmd = ConditionalCommand(chosen, other, BooleanSupplier { true })
        assertTrue(cmd.execute())
        cmd.invalidate()
        assertEquals(EndCondition.INTERRUPTED, chosen.lastEndCondition)
        assertEquals(0, other.ends)
    }

    @Test
    fun `interrupting a deferred command interrupts the built command`() {
        val inner = RunForeverCommand()
        val cmd = DeferredCommand(Supplier<Command> { inner })
        assertTrue(cmd.execute())
        cmd.invalidate()
        assertEquals(EndCondition.INTERRUPTED, inner.lastEndCondition)
    }

    @Test
    fun `deferred command declares its tokens up front`() {
        val cmd = DeferredCommand(
            Supplier<Command> { Commands.idle("arm") }, "arm"
        )
        assertEquals(setOf("arm"), cmd.requirements)
        assertTrue(cmd.execute())
    }

    // ---- Forking ----

    @Test
    fun `proxy interrupt cancels the inner command`() {
        val scheduler = SchedulerImpl()
        val inner = RunForeverCommand()
        val proxy = ProxyCommand(inner, scheduler)
        scheduler.schedule(proxy)
        scheduler.execute()
        assertTrue(scheduler.isScheduled(inner))
        scheduler.execute()
        scheduler.cancel(proxy)
        assertFalse(scheduler.isScheduled(inner))
        assertEquals(EndCondition.INTERRUPTED, inner.lastEndCondition)
    }

    @Test
    fun `proxy copies the inner command properties`() {
        val inner = TestCommand(listOf(true), false, "arm")
        inner.priority = 4
        inner.runsWhenDisabled = true
        val proxy = ProxyCommand(inner, SchedulerImpl())
        assertEquals(emptySet<Any>(), proxy.requirements) // inner claims its own
        assertEquals(4, proxy.priority)
        assertTrue(proxy.runsWhenDisabled)
    }

    @Test
    fun `proxy of a token-holding inner does not conflict with itself`() {
        val scheduler = SchedulerImpl()
        val inner = RunForeverCommand("arm")
        val proxy = ProxyCommand(inner, scheduler)
        scheduler.schedule(proxy)
        scheduler.execute()
        assertTrue(scheduler.isScheduled(proxy))
        assertTrue(scheduler.isScheduled(inner))
        scheduler.cancel(proxy)
        assertFalse(scheduler.isScheduled(inner))
    }

    @Test
    fun `await on an already running command waits for it`() {
        val scheduler = SchedulerImpl()
        val inner = TestCommand(listOf(true, false))
        scheduler.schedule(inner)
        val await = AwaitCommand(inner, scheduler)
        scheduler.schedule(await)
        scheduler.execute()
        assertTrue(scheduler.isScheduled(await))
        scheduler.execute()
        scheduler.execute()
        assertFalse(scheduler.isScheduled(await))
    }

    @Test
    fun `await finishes at once when the inner command is rejected`() {
        val scheduler = SchedulerImpl()
        val holder = RunForeverCommand("arm")
        holder.priority = 10
        scheduler.schedule(holder)
        val inner = TestCommand(listOf(true), false, "arm")
        val await = AwaitCommand(inner, scheduler)
        assertFalse(await.execute())
    }

    @Test
    fun `interrupting await leaves the inner command running`() {
        val scheduler = SchedulerImpl()
        val inner = RunForeverCommand()
        val await = AwaitCommand(inner, scheduler)
        scheduler.schedule(await)
        scheduler.execute()
        scheduler.cancel(await)
        assertTrue(scheduler.isScheduled(inner))
        scheduler.cancelAll()
    }

    @Test
    fun `schedule command finishes even if the forked command is rejected`() {
        val scheduler = SchedulerImpl()
        val holder = RunForeverCommand("arm")
        holder.priority = 10
        scheduler.schedule(holder)
        val forked = TestCommand(listOf(true), false, "arm")
        val cmd = ScheduleCommand(forked, scheduler)
        assertFalse(cmd.execute())
        assertFalse(scheduler.isScheduled(forked))
    }

    @Test
    fun `a composed command cannot be composed again`() {
        val inner = Commands.none()
        Commands.sequence(inner)
        assertThrows(IllegalStateException::class.java) {
            Commands.parallel(inner)
        }
    }

    @Test
    fun `command name defaults to the class name`() {
        val cmd: CommandImpl = Commands.idle()
        assertEquals("RunCommand", cmd.name)
    }
}
