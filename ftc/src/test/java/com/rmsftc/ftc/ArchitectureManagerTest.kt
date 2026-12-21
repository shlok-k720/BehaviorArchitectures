@file:Suppress("DEPRECATION")

package com.rmsftc.ftc

// ArchitectureManager is deprecated for OpMode code (use
// ArchitecturalOpMode delegates); these tests exercise it directly.

import com.rmsftc.bttree.NodeStatus
import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.cmd.CommandBase
import com.rmsftc.cmd1.cmd.Commands
import com.rmsftc.cmd1.scheduler.Scheduler
import com.rmsftc.cmd1.scheduler.QueueScheduler
import com.rmsftc.cmd1.scheduler.SchedulerImpl
import com.rmsftc.fsm.State
import com.rmsftc.ftc.fsm.TestCase
import com.rmsftc.utils.blackboard.Blackboard
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

/** A command that records which blackboard the scheduler attached to it. */
private class BoardProbe : CommandBase() {
    var seen: Blackboard? = null

    override fun start() {}
    override fun loop() {
        seen = blackboard()
    }

    override fun isRunning(): Boolean = false
    override fun end(endCondition: EndCondition) {}
}

class ArchitectureManagerTest {

    @AfterEach
    fun tearDown() {
        // Default managers share Scheduler.instance: leave it clean.
        ArchitectureManager().invalidateAll()
    }

    @Test
    fun `tree machine and scheduled command share one blackboard`() {
        val manager = ArchitectureManager()

        manager.tree {
            action("set", tick = {
                manager.blackboard().set("flag", "go")
                NodeStatus.SUCCESS
            })
        }
        manager.tickAll()
        assertEquals("go", manager.blackboard().getIfPresent("flag", String::class.java))

        val machine = manager.stateMachine {
            case("check") { onExecute { } }
        }
        assertSame(manager.blackboard(), machine.blackboard())

        val probe = BoardProbe()
        manager.schedule(probe)
        manager.tickAll()
        assertSame(manager.blackboard(), probe.seen)
    }

    @Test
    fun `tickAll ticks trees machines and the scheduler`() {
        val manager = ArchitectureManager()
        var treeTicks = 0
        var commandRuns = 0

        manager.tree {
            action("count", tick = {
                treeTicks++
                NodeStatus.RUNNING
            })
        }
        val counting = TestCase(State.of("count"))
        manager.stateMachine {
            add(counting)
        }
        manager.schedule(Commands.runOnce(Runnable { commandRuns++ }))
        manager.startAll()

        manager.tickAll()
        assertEquals(1, treeTicks)
        assertEquals(1, counting.ticks)
        assertEquals(1, commandRuns)

        manager.tickAll()
        assertEquals(2, treeTicks)
        assertEquals(2, counting.ticks)
        assertEquals(1, commandRuns)
    }

    @Test
    fun `default manager uses the shared scheduler instance and its board`() {
        val manager = ArchitectureManager()
        val other = ArchitectureManager()

        assertSame(Scheduler.instance, manager.scheduler())
        assertSame(manager.scheduler(), other.scheduler())
        assertSame(manager.blackboard(), other.blackboard())
        assertSame(
            (Scheduler.instance as SchedulerImpl).blackboard(),
            manager.blackboard()
        )
    }

    @Test
    fun `setInstance installs a QueueScheduler as the shared scheduler`() {
        val previous = Scheduler.instance
        val queue = QueueScheduler()
        try {
            Scheduler.setInstance(queue)
            val manager = ArchitectureManager()
            // scheduler() is typed as the interface: a QueueScheduler fits.
            assertSame(queue, manager.scheduler())
            assertSame(queue.blackboard(), manager.blackboard())
            val probe = BoardProbe()
            manager.schedule(probe)
            manager.tickAll()
            assertSame(queue.blackboard(), probe.seen)
        } finally {
            ArchitectureManager().invalidateAll()
            Scheduler.setInstance(previous)
        }
    }

    @Test
    fun `resetAndInitialize clears everything and resets the shared scheduler in place`() {
        val manager = ArchitectureManager()
        val board = manager.blackboard()
        manager.blackboard().set("flag", "go")

        manager.tree {
            action("ok", tick = { NodeStatus.SUCCESS })
        }
        manager.stateMachine {
            case("check") { onExecute { } }
        }
        val probe = BoardProbe()
        manager.schedule(probe)
        assertEquals(1, manager.trees().size)
        assertEquals(1, manager.machines().size)
        assertTrue(manager.scheduler().isScheduled(probe))

        manager.resetAndInitialize()
        assertTrue(manager.trees().isEmpty())
        assertTrue(manager.machines().isEmpty())
        assertFalse(manager.scheduler().isScheduled(probe))
        // The shared instance and its board keep their identity, but
        // the board is cleared: no stale values leak into the next run.
        assertSame(Scheduler.instance, manager.scheduler())
        assertSame(board, manager.blackboard())
        assertNull(manager.blackboard().getIfPresent("flag", String::class.java))
    }

    @Test
    fun `invalidateAll and resetAll clear the blackboard`() {
        val manager = ArchitectureManager()
        manager.blackboard().set("flag", "go")
        manager.invalidateAll()
        assertNull(manager.blackboard().getIfPresent("flag", String::class.java))
        // A fresh manager (next OpMode) sees the same shared board: empty.
        assertNull(ArchitectureManager().blackboard()
            .getIfPresent("flag", String::class.java))

        manager.blackboard().set("flag", "go")
        manager.resetAll()
        assertNull(manager.blackboard().getIfPresent("flag", String::class.java))
    }

    @Test
    fun `second manager tickAll throws instead of double ticking`() {
        val first = ArchitectureManager()
        val second = ArchitectureManager()
        var ticks = 0
        second.tree {
            action("count", tick = {
                ticks++
                NodeStatus.RUNNING
            })
        }
        first.tickAll()
        // Same runtime ticking again is fine; a second one is not.
        first.tickAll()
        assertThrows(IllegalStateException::class.java) { second.tickAll() }
        assertThrows(IllegalStateException::class.java) {
            second.executeScheduler()
        }
        assertEquals(0, ticks)
        // Teardown releases the claim, even through another manager.
        ArchitectureManager().invalidateAll()
        second.tickAll()
        assertEquals(1, ticks)
    }

    @Test
    fun `nested tickAll or executeScheduler throws instead of double ticking`() {
        val manager = ArchitectureManager()
        var nestedTickThrew = false
        var nestedExecuteThrew = false
        manager.tree {
            action("reenter", tick = {
                try {
                    manager.tickAll()
                } catch (e: IllegalStateException) {
                    nestedTickThrew = true
                }
                try {
                    manager.executeScheduler()
                } catch (e: IllegalStateException) {
                    nestedExecuteThrew = true
                }
                NodeStatus.RUNNING
            })
        }
        manager.tickAll()
        assertTrue(nestedTickThrew)
        assertTrue(nestedExecuteThrew)
        // The guard releases after the outer tick: ticking again works.
        manager.tickAll()
    }

    @Test
    fun `scheduler returns the shared instance as the interface type`() {
        val manager = ArchitectureManager()
        assertSame(Scheduler.instance, manager.scheduler())
        // Impl-only accessors need a cast now.
        val impl = manager.scheduler() as SchedulerImpl
        assertSame(manager.blackboard(), impl.blackboard())
        assertTrue(impl.runningCommands().isEmpty())
    }

    @Test
    fun `reset clears the shared board in place`() {
        val manager = ArchitectureManager()
        val board = manager.blackboard()
        board.set("flag", "go")
        manager.resetAndInitialize()
        assertSame(board, manager.blackboard())
        assertNull(board.getIfPresent("flag", String::class.java))
    }

    @Test
    fun `invalidateAll stops a running machine`() {
        val manager = ArchitectureManager()
        val stuck = TestCase(State.of("stuck"))
        val machine = manager.stateMachine {
            add(stuck)
        }

        manager.startAll()
        manager.tickAll()
        assertEquals(State.of("stuck"), machine.getCurrentState())

        manager.invalidateAll()
        assertTrue(machine.isFinished())
        assertEquals(1, stuck.transitions)
    }
}
