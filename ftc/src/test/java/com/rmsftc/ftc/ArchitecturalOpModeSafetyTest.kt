@file:Suppress("DEPRECATION")

package com.rmsftc.ftc

// ArchitectureManager is deprecated for OpMode code (use
// ArchitecturalOpMode delegates); these tests exercise it directly.

import com.rmsftc.bttree.NodeStatus
import com.rmsftc.fsm.Case
import com.rmsftc.fsm.State
import com.rmsftc.ftc.fsm.TestCase
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Stop/exception safety of [ArchitecturalOpMode]: stop during init must
 * not start anything, and invalidateAll + onStop must run exactly once
 * whatever throws.
 */
class ArchitecturalOpModeSafetyTest {

    @AfterEach
    fun tearDown() {
        ArchitectureManager().invalidateAll()
    }

    private open class RecordingOpMode : ArchitecturalOpMode() {
        val events = mutableListOf<String>()
        var loopsRemaining = 0
        var active = true
        var machineCase: TestCase? = null

        override fun onInit() {
            events.add("init")
        }

        override fun build(manager: ArchitectureManager) {
            events.add("build")
            val case = TestCase(State.of("stuck"))
            machineCase = case
            manager.stateMachine { add(case) }
            manager.tree { action("ok", tick = { NodeStatus.RUNNING }) }
        }

        override fun onStart() {
            events.add("start")
        }

        override fun onLoop() {
            events.add("loop")
            loopsRemaining--
        }

        override fun onStop() {
            events.add("stop")
        }

        fun initAndBuild() {
            telemetry = RecordingTelemetry()
            onInit()
            build(manager)
        }

        fun drive(ticks: Int) {
            telemetry = RecordingTelemetry()
            onInit()
            build(manager)
            loopsRemaining = ticks
            runLoop { active && loopsRemaining > 0 }
        }
    }

    @Test
    fun `stop during init never starts and stops once`() {
        val opMode = RecordingOpMode()
        opMode.active = false
        opMode.drive(5)
        assertEquals(listOf("init", "build", "stop"), opMode.events)
        assertEquals(0, opMode.machineCase!!.starts, "machine never started")
    }

    @Test
    fun `stop pressed inside onStart does not start machines`() {
        val opMode = object : RecordingOpMode() {
            override fun onStart() {
                super.onStart()
                active = false
            }
        }
        opMode.drive(5)
        assertEquals(listOf("init", "build", "start", "stop"), opMode.events)
        assertEquals(0, opMode.machineCase!!.starts)
    }

    @Test
    fun `exception in onLoop still invalidates and stops once`() {
        val opMode = object : RecordingOpMode() {
            override fun onLoop() {
                super.onLoop()
                throw IllegalStateException("loop boom")
            }
        }
        val thrown = assertThrows(IllegalStateException::class.java) {
            opMode.drive(5)
        }
        assertEquals("loop boom", thrown.message)
        assertEquals(listOf("init", "build", "start", "loop", "stop"), opMode.events)
        assertEquals(1, opMode.machineCase!!.transitions, "machine was stopped")
    }

    @Test
    fun `exception in onStart still stops once`() {
        val opMode = object : RecordingOpMode() {
            override fun onStart() {
                events.add("start")
                throw IllegalStateException("start boom")
            }
        }
        assertThrows(IllegalStateException::class.java) { opMode.drive(5) }
        assertEquals(listOf("init", "build", "start", "stop"), opMode.events)
    }

    @Test
    fun `exception in build still stops once via runOpMode`() {
        val opMode = object : RecordingOpMode() {
            override fun build(manager: ArchitectureManager) {
                events.add("build")
                throw IllegalStateException("build boom")
            }
        }
        opMode.telemetry = RecordingTelemetry()
        val thrown = assertThrows(IllegalStateException::class.java) {
            opMode.runOpMode()
        }
        assertEquals("build boom", thrown.message)
        assertEquals(listOf("init", "build", "stop"), opMode.events)
    }

    @Test
    fun `exception in onInit still stops once via runOpMode`() {
        val opMode = object : RecordingOpMode() {
            override fun onInit() {
                events.add("init")
                throw IllegalStateException("init boom")
            }
        }
        opMode.telemetry = RecordingTelemetry()
        assertThrows(IllegalStateException::class.java) { opMode.runOpMode() }
        assertEquals(listOf("init", "stop"), opMode.events)
    }

    @Test
    fun `onStop runs even when invalidate throws`() {
        val opMode = object : RecordingOpMode() {
            override fun build(manager: ArchitectureManager) {
                events.add("build")
                val throwing = object : Case(State.of("boom")) {
                    override fun onExecute() {}

                    override fun onTransition(other: Case?) {
                        throw IllegalStateException("exit boom")
                    }
                }
                manager.stateMachine { add(throwing) }
            }
        }
        val thrown = assertThrows(IllegalStateException::class.java) {
            opMode.drive(1)
        }
        assertEquals("exit boom", thrown.message)
        assertEquals("stop", opMode.events.last(), "onStop still ran")
        assertEquals(1, opMode.events.count { it == "stop" })
    }

    @Test
    fun `loop exception is not masked by onStop exception`() {
        val opMode = object : RecordingOpMode() {
            override fun onLoop() {
                super.onLoop()
                throw IllegalStateException("loop boom")
            }

            override fun onStop() {
                events.add("stop")
                throw IllegalStateException("stop boom")
            }
        }
        val thrown = assertThrows(IllegalStateException::class.java) {
            opMode.drive(5)
        }
        assertEquals("loop boom", thrown.message, "primary failure wins")
        assertEquals(1, thrown.suppressed.size)
        assertEquals("stop boom", thrown.suppressed[0].message)
    }

    @Test
    fun `runStop is idempotent`() {
        val opMode = RecordingOpMode()
        opMode.initAndBuild()
        opMode.runStop()
        opMode.runStop()
        assertEquals(1, opMode.events.count { it == "stop" })
        assertFalse(opMode.events.contains("start"))
        assertTrue(opMode.machineCase!!.transitions <= 1)
    }
}
