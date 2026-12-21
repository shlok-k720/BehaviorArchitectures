package com.rmsftc.ftc

import com.rmsftc.bttree.NodeStatus
import com.rmsftc.cmd1.cmd.Commands
import com.rmsftc.cmd1.scheduler.Scheduler
import com.rmsftc.cmd1.scheduler.SchedulerImpl
import com.rmsftc.fsm.State
import com.rmsftc.fsm.StateMachine
import com.rmsftc.ftc.fsm.TestCase
import com.rmsftc.ftc.inspect.InspectorPage
import com.rmsftc.ftc.inspect.addInspectorPage
import com.rmsftc.ftc.inspect.defaultInspector
import com.rmsftc.ftc.inspect.inspector
import com.rmsftc.utils.blackboard.Blackboard
import com.rmsftc.utils.ftc.dashboard.UtilDashboard
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The Kotlin spellings from the inspector docs, compile-checked:
 * the `inspector { }` DSL, `defaultInspector { }`, and
 * `dashboard.addInspectorPage(...)`. Plus ArchitecturalOpMode wiring:
 * `inspector()` sees the OpMode's machines/trees/agents.
 */
class InspectorKotlinTest {

    @Test
    fun `inspector DSL registers and snapshots`() {
        val scheduler = SchedulerImpl()
        scheduler.schedule(Commands.run(Runnable {}, "drive"))
        val board = Blackboard()
        board.set("hasPollen", true)
        val machine = StateMachine(TestCase(State.of("idle")))
        machine.start()

        val inspector = inspector {
            cmd1Scheduler(scheduler)
            stateMachine("intake", machine)
            watchBlackboard("shared", board, "hasPollen")
            watchValue("battery") { 12.4 }
        }

        val snap = inspector.snapshot()
        assertTrue(snap.errors.isEmpty(), "errors: ${snap.errors}")
        assertEquals(1, snap.cmd1!!.running.size)
        assertEquals("idle", snap.machines[0].snapshot.currentState)
        assertTrue(snap.blackboards[0].entries[0].isPresent)
        assertEquals("12.4", snap.values[0].value)
    }

    @Test
    fun `defaultInspector starts from the shared instances`() {
        val inspector = defaultInspector {
            watchValue("extra") { 1 }
        }
        val snap = inspector.snapshot()
        assertTrue(snap.cmd1 != null)
        assertTrue(snap.cmd2 != null)
        assertTrue(snap.actors != null)
        assertTrue(snap.dataflow != null)
        assertEquals("shared", snap.blackboards[0].name)
        assertEquals("1", snap.values[0].value)
    }

    @Test
    fun `addInspectorPage adds the page to a dashboard`() {
        val dashboard = UtilDashboard()
        val page = dashboard.addInspectorPage(inspector { })
        assertEquals(InspectorPage.ID, page.id())
        assertTrue(dashboard.pageList().contains(page))
    }

    private class InspectorOpMode : ArchitecturalOpMode() {
        public override fun build() {
            kDSLTree { it.action("count", tick = { NodeStatus.RUNNING }) }
            kDSLStateMachine { it.add(TestCase(State.of("stuck"))) }
            inspector().watchBlackboard("shared", blackboard(), "pose")
        }
    }

    @Test
    fun `opMode inspector sees its machines trees and blackboard keys`() {
        val opMode = InspectorOpMode()
        opMode.build()
        val inspector = opMode.inspector()
        assertSame(inspector, opMode.inspector())

        val snap = inspector.snapshot()
        assertTrue(snap.errors.isEmpty(), "errors: ${snap.errors}")
        assertEquals(1, snap.trees.size)
        assertEquals(1, snap.machines.size)
        assertEquals("shared", snap.blackboards[0].name)
        assertEquals(listOf("pose"), snap.blackboards[0].entries.map { it.key })
        // Shared cmd1 scheduler is the one the OpMode ticks.
        assertSame(Scheduler.instance, opMode.scheduler())
        assertEquals(Scheduler.instance.snapshot().schedulerType, snap.cmd1!!.schedulerType)
    }
}
