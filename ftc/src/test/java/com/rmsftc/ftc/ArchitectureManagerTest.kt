@file:Suppress("DEPRECATION")

package com.rmsftc.ftc

// ArchitectureManager is deprecated for OpMode code (use
// ArchitecturalOpMode delegates); these tests exercise it directly.

import com.rmsftc.bttree.NodeStatus
import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.cmd.CommandImpl
import com.rmsftc.cmd1.cmd.Commands
import com.rmsftc.cmd1.scheduler.Scheduler
import com.rmsftc.cmd1.scheduler.SchedulerImpl
import com.rmsftc.fsm.State
import com.rmsftc.ftc.fsm.TestCase
import com.rmsftc.utils.blackboard.Blackboard
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

/** A command that records which blackboard the scheduler attached to it. */
private class BoardProbe : CommandImpl() {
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
    fun `custom active supplier gets its own scheduler and board`() {
        val manager = ArchitectureManager(
            isOpModeActive = java.util.function.BooleanSupplier { true }
        )

        assertNotSame(Scheduler.instance, manager.scheduler())
        assertTrue(manager.scheduler() is SchedulerImpl)
        assertNotSame(
            (Scheduler.instance as SchedulerImpl).blackboard(),
            manager.blackboard()
        )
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
        // The shared instance and its board cannot be replaced: same
        // scheduler, same board, values still there (documented).
        assertSame(Scheduler.instance, manager.scheduler())
        assertSame(board, manager.blackboard())
        assertEquals("go", manager.blackboard().getIfPresent("flag", String::class.java))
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
