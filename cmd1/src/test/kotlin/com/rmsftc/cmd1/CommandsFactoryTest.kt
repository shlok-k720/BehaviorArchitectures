package com.rmsftc.cmd1

import com.rmsftc.cmd1.cmd.Commands
import com.rmsftc.cmd1.cmd.FunctionalCommand
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.cmd1.cmd.InstantCommand
import com.rmsftc.cmd1.cmd.PrintCommand
import com.rmsftc.cmd1.cmd.RunCommand
import com.rmsftc.cmd1.cmd.StartEndCommand
import com.rmsftc.cmd1.cmd.WaitCommand
import com.rmsftc.cmd1.cmd.WaitUntilCommand
import com.rmsftc.cmd1.scheduler.SchedulerImpl
import java.util.EnumMap
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import java.util.function.Supplier
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The [Commands] factories and the basic command classes, driven directly
 * through `execute()`. Remember the cmd1 polarity: `execute()` returns
 * true while the command is still running, false once it has finished.
 */
class CommandsFactoryTest {

    @Test
    fun `none finishes on the first tick and needs nothing`() {
        val cmd = Commands.none()
        assertTrue(cmd.requirements.isEmpty())
        assertFalse(cmd.execute())
    }

    @Test
    fun `idle never finishes and holds its tokens`() {
        val cmd = Commands.idle("arm")
        assertEquals(setOf("arm"), cmd.requirements)
        assertTrue(cmd.execute())
        assertTrue(cmd.execute())
    }

    @Test
    fun `run runs its action every tick and never finishes`() {
        var count = 0
        val cmd = Commands.run(Runnable { count++ }, "arm")
        assertEquals(setOf("arm"), cmd.requirements)
        assertTrue(cmd.execute())
        assertTrue(cmd.execute())
        assertEquals(2, count)
    }

    @Test
    fun `startEnd runs start once and end once on invalidate`() {
        val events = ArrayList<String>()
        val cmd = Commands.startEnd(
            Runnable { events.add("start") },
            Runnable { events.add("end") },
            "arm"
        )
        assertTrue(cmd.execute())
        assertTrue(cmd.execute())
        assertEquals(listOf("start"), events)
        cmd.invalidate()
        assertEquals(listOf("start", "end"), events)
    }

    @Test
    fun `runEnd runs every tick and end once`() {
        val events = ArrayList<String>()
        val cmd = Commands.runEnd(
            Runnable { events.add("run") },
            Runnable { events.add("end") }
        )
        assertTrue(cmd.execute())
        assertTrue(cmd.execute())
        cmd.invalidate()
        assertEquals(listOf("run", "run", "end"), events)
    }

    @Test
    fun `startRun runs start once then run every tick`() {
        val events = ArrayList<String>()
        val cmd = Commands.startRun(
            Runnable { events.add("start") },
            Runnable { events.add("run") }
        )
        assertTrue(cmd.execute())
        assertTrue(cmd.execute())
        assertEquals(listOf("start", "run", "run"), events)
    }

    @Test
    fun `print finishes on the first tick`() {
        assertFalse(Commands.print("hello").execute())
    }

    @Test
    fun `waitMs with zero finishes on the first tick`() {
        assertFalse(Commands.waitMs(0).execute())
    }

    @Test
    fun `waitUntil finishes as soon as the condition holds`() {
        var ready = false
        val cmd = Commands.waitUntil(BooleanSupplier { ready })
        assertTrue(cmd.execute())
        ready = true
        assertFalse(cmd.execute())
    }

    @Test
    fun `onInterrupt callback runs when the scheduler cancels it`() {
        val scheduler = SchedulerImpl()
        var count = 0
        val cmd = Commands.onInterrupt(Runnable { count++ })
        scheduler.schedule(cmd)
        scheduler.execute()
        assertEquals(0, count)
        scheduler.cancel(cmd)
        assertEquals(1, count)
    }

    @Test
    fun `sequence factory runs children in order`() {
        val events = ArrayList<String>()
        val cmd = Commands.sequence(
            Commands.runOnce(Runnable { events.add("a") }),
            Commands.runOnce(Runnable { events.add("b") })
        )
        assertFalse(cmd.execute())
        assertEquals(listOf("a", "b"), events)
    }

    @Test
    fun `repeatingSequence starts over after the last child`() {
        var count = 0
        val cmd = Commands.repeatingSequence(
            Commands.runOnce(Runnable { count++ })
        )
        assertTrue(cmd.execute())
        assertTrue(cmd.execute())
        assertEquals(2, count)
    }

    @Test
    fun `parallel factory finishes when every child finishes`() {
        val slow = TestCommand(listOf(true, false))
        val fast = TestCommand(listOf(false))
        val cmd = Commands.parallel(slow, fast)
        assertTrue(cmd.execute())
        assertFalse(cmd.execute())
        assertEquals(1, fast.loops)
    }

    @Test
    fun `race factory finishes when the first child finishes`() {
        val slow = RunForeverCommand()
        val fast = TestCommand(listOf(false))
        val cmd = Commands.race(slow, fast)
        assertFalse(cmd.execute())
        assertEquals(EndCondition.INTERRUPTED, slow.lastEndCondition)
    }

    @Test
    fun `deadline factory finishes with the deadline child`() {
        val deadline = TestCommand(listOf(true, false))
        val other = RunForeverCommand()
        val cmd = Commands.deadline(deadline, other)
        assertTrue(cmd.execute())
        assertFalse(cmd.execute())
        assertEquals(EndCondition.INTERRUPTED, other.lastEndCondition)
    }

    @Test
    fun `either factory picks the false branch when the selector is false`() {
        val events = ArrayList<String>()
        val cmd = Commands.either(
            Commands.runOnce(Runnable { events.add("true") }),
            Commands.runOnce(Runnable { events.add("false") }),
            BooleanSupplier { false }
        )
        assertFalse(cmd.execute())
        assertEquals(listOf("false"), events)
    }

    @Test
    fun `select factory runs the mapped command`() {
        val events = ArrayList<String>()
        val cmd = Commands.select(
            mapOf(
                "a" to Commands.runOnce(Runnable { events.add("a") }),
                "b" to Commands.runOnce(Runnable { events.add("b") })
            ),
            Supplier { "b" }
        )
        assertFalse(cmd.execute())
        assertEquals(listOf("b"), events)
    }

    @Test
    fun `branch factory runs the first true branch`() {
        val events = ArrayList<String>()
        val branches = LinkedHashMap<BooleanSupplier, Command>()
        branches[BooleanSupplier { false }] =
            Commands.runOnce(Runnable { events.add("first") })
        branches[BooleanSupplier { true }] =
            Commands.runOnce(Runnable { events.add("second") })
        val cmd = Commands.branch(branches)
        assertFalse(cmd.execute())
        assertEquals(listOf("second"), events)
    }

    enum class Mode { LEFT, RIGHT }

    @Test
    fun `match factory with an EnumMap runs the mapped command`() {
        val events = ArrayList<String>()
        val map = EnumMap<Mode, Command>(Mode::class.java)
        map[Mode.LEFT] = Commands.runOnce(Runnable { events.add("left") })
        map[Mode.RIGHT] = Commands.runOnce(Runnable { events.add("right") })
        val cmd = Commands.match(map, Supplier { Mode.RIGHT })
        assertFalse(cmd.execute())
        assertEquals(listOf("right"), events)
    }

    @Test
    fun `match factory with a key type and plain map works too`() {
        val events = ArrayList<String>()
        val cmd = Commands.match(
            Mode::class.java,
            mapOf(Mode.LEFT to Commands.runOnce(Runnable { events.add("left") })),
            Supplier { Mode.LEFT }
        )
        assertFalse(cmd.execute())
        assertEquals(listOf("left"), events)
    }

    @Test
    fun `defer factory builds lazily and runs the built command`() {
        var built = 0
        var ran = 0
        val cmd = Commands.defer(Supplier<Command> {
            built++
            Commands.runOnce(Runnable { ran++ })
        })
        assertEquals(0, built)
        assertFalse(cmd.execute())
        assertEquals(1, built)
        assertEquals(1, ran)
    }

    @Test
    fun `await factory finishes when the inner command finishes`() {
        val scheduler = SchedulerImpl()
        val inner = TestCommand(listOf(true, false))
        val await = Commands.await(inner, scheduler)
        scheduler.schedule(await)
        scheduler.execute()
        assertTrue(scheduler.isScheduled(await))
        scheduler.execute()
        scheduler.execute()
        scheduler.execute()
        assertFalse(scheduler.isScheduled(await))
        assertFalse(scheduler.isScheduled(inner))
    }

    @Test
    fun `functional command runs its lambdas in lifecycle order`() {
        val events = ArrayList<String>()
        var running = true
        val cmd = FunctionalCommand(
            onStart = Runnable { events.add("start") },
            onLoop = Runnable { events.add("loop") },
            statusSupplier = Supplier { running },
            onEnd = Consumer { events.add("end:$it") },
            "arm"
        )
        assertEquals(setOf("arm"), cmd.requirements)
        assertTrue(cmd.execute())
        running = false
        assertFalse(cmd.execute())
        assertEquals(
            listOf("start", "loop", "loop", "end:NATURALLY"), events
        )
    }

    @Test
    fun `functional command defaults finish immediately`() {
        assertFalse(FunctionalCommand().execute())
    }

    @Test
    fun `instant command runs its action once and can restart`() {
        var count = 0
        val cmd = InstantCommand(Runnable { count++ }, "arm")
        assertEquals(setOf("arm"), cmd.requirements)
        assertFalse(cmd.execute())
        assertFalse(cmd.execute())
        assertEquals(2, count)
    }

    @Test
    fun `run command holds tokens and reports running`() {
        var count = 0
        val cmd = RunCommand(Runnable { count++ }, "arm", "claw")
        assertEquals(setOf("arm", "claw"), cmd.requirements)
        assertTrue(cmd.execute())
        assertEquals(1, count)
    }

    @Test
    fun `start end command class holds tokens`() {
        val cmd = StartEndCommand(Runnable {}, Runnable {}, "arm")
        assertEquals(setOf("arm"), cmd.requirements)
        assertTrue(cmd.execute())
    }

    @Test
    fun `print command class finishes immediately`() {
        assertFalse(PrintCommand("hi").execute())
    }

    @Test
    fun `wait until command class follows its condition`() {
        var ready = true
        val cmd = WaitUntilCommand(BooleanSupplier { ready })
        assertFalse(cmd.execute())
        ready = false
        assertTrue(cmd.execute())
    }

    @Test
    fun `wait command does not count time spent suspended`() {
        val clock = FakeClock()
        val cmd = WaitCommand(100, clock)
        assertTrue(cmd.execute())
        clock.advanceMs(50)
        cmd.suspend()
        clock.advanceMs(10_000)
        // Resuming: only 50 ms of the wait had passed before suspension,
        // so it is still running even though the clock jumped far ahead.
        assertTrue(cmd.execute())
        clock.advanceMs(49)
        assertTrue(cmd.execute())
        clock.advanceMs(1)
        assertFalse(cmd.execute())
    }

    @Test
    fun `wait command finishes exactly at its duration`() {
        val clock = FakeClock()
        val cmd = WaitCommand(100, clock)
        assertTrue(cmd.execute())
        clock.advanceMs(99)
        assertTrue(cmd.execute())
        clock.advanceMs(1)
        assertFalse(cmd.execute())
    }

    @Test
    fun `command defaults are the documented ones`() {
        val cmd = Commands.none()
        assertEquals(0, cmd.priority)
        assertEquals(InterruptionBehavior.CANCEL_SELF, cmd.interruptionBehavior)
        assertEquals(BlockedBehavior.CANCEL, cmd.blockedBehavior)
        assertEquals(ConflictBehavior.OVERRIDE, cmd.conflictBehavior)
        assertFalse(cmd.runsWhenDisabled)
        assertEquals("InstantCommand", cmd.name)
    }

    @Test
    fun `invalidate before start does nothing and the command still runs`() {
        var count = 0
        val cmd = Commands.runOnce(Runnable { count++ })
        cmd.invalidate()
        assertFalse(cmd.execute())
        assertEquals(1, count)
    }

    @Test
    fun `suspend and resume does not restart the command`() {
        val cmd = TestCommand(listOf(true, true, false))
        assertTrue(cmd.execute())
        cmd.suspend()
        assertEquals(EndCondition.SUSPENDED, cmd.lastEndCondition)
        assertTrue(cmd.execute())
        assertEquals(1, cmd.starts)
        assertFalse(cmd.execute())
        assertEquals(EndCondition.NATURALLY, cmd.lastEndCondition)
    }

    @Test
    fun `lightweight Command defaults need no overrides beyond execute`() {
        var ticks = 0
        val cmd = object : Command {
            override fun execute(): Boolean {
                ticks++
                return ticks < 2
            }

            override fun invalidate() {}
        }
        assertTrue(cmd.requirements.isEmpty())
        assertEquals(0, cmd.priority)
        assertEquals(InterruptionBehavior.CANCEL_SELF, cmd.interruptionBehavior)
        assertEquals(BlockedBehavior.CANCEL, cmd.blockedBehavior)
        assertEquals(ConflictBehavior.OVERRIDE, cmd.conflictBehavior)
        assertFalse(cmd.runsWhenDisabled)
        cmd.suspend() // default no-op, must not throw
        assertTrue(cmd.execute())
        assertFalse(cmd.execute())
    }

    @Test
    fun `enum values are complete`() {
        assertEquals(
            listOf(BlockedBehavior.CANCEL, BlockedBehavior.QUEUE),
            BlockedBehavior.values().toList()
        )
        assertEquals(
            listOf(
                ConflictBehavior.CANCEL,
                ConflictBehavior.OVERRIDE,
                ConflictBehavior.QUEUE
            ),
            ConflictBehavior.values().toList()
        )
        assertEquals(
            listOf(
                EndCondition.NATURALLY,
                EndCondition.INTERRUPTED,
                EndCondition.SUSPENDED
            ),
            EndCondition.values().toList()
        )
        assertEquals(
            listOf(
                InterruptionBehavior.CANCEL_SELF,
                InterruptionBehavior.CANCEL_INCOMING,
                InterruptionBehavior.SUSPEND_SELF
            ),
            InterruptionBehavior.values().toList()
        )
        assertEquals(6, ScheduleResult.values().size)
    }

    @Test
    fun `captions are distinct and namespaced`() {
        val captions = listOf(
            Captions.CMD_SCHEDULED,
            Captions.CMD_FINISHED,
            Captions.CMD_CANCELLED,
            Captions.CMD_INTERRUPTED,
            Captions.CMD_SUSPENDED,
            Captions.CMD_RESUMED,
            Captions.CMD_PRINT,
            Captions.CMD_QUEUED,
            Captions.CMD_REJECTED,
            Captions.CMD_ERROR
        )
        assertEquals(captions.size, captions.toSet().size)
        assertTrue(captions.all { it.startsWith("com.rmsftc.cmd1: ") })
    }
}
