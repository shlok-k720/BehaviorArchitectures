package com.rmsftc.ftc

import com.rmsftc.actors.core.Actors
import com.rmsftc.bttree.NodeStatus
import com.rmsftc.cmd1.cmd.Commands
import com.rmsftc.cmd2.frp.Streams
import com.rmsftc.cmd2.requirements.Token
import com.rmsftc.dataflow.Dataflow
import com.rmsftc.goap.agent.GoapAgent
import com.rmsftc.goap.core.Fact
import com.rmsftc.goap.core.GoapAction
import com.rmsftc.goap.core.WorldState
import com.rmsftc.utils.Clock
import com.rmsftc.utils.logger.LogSystem
import com.rmsftc.utils.logger.Logger
import com.rmsftc.utils.math.units.NumericalValue
import com.rmsftc.utils.math.units.basic.TimeUnit
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.function.Supplier

/**
 * Scenario/model tests for the logging surface: a full match
 * simulated through the manager (init, autonomous, teleop, stop),
 * telemetry clutter under the quiet default, the fault lifecycle
 * from real rejections/dead letters/no-plan, and loop-overrun
 * logging. These drive the same calls an OpMode makes, in order,
 * rather than asserting on isolated units.
 */
class LoggingScenarioTest {

    /** Deterministic clock: tests advance it explicitly. */
    private class FakeClock : Clock {
        var nanos: Long = 0
        override fun get(): NumericalValue<TimeUnit> =
            NumericalValue(nanos.toDouble(), TimeUnit.NANOSECOND)

        fun advanceMs(ms: Long) {
            nanos += ms * 1_000_000L
        }
    }

    private val events = ArrayList<Pair<String, String>>()
    private val recorder: LogSystem = LogSystem { caption, data, _ ->
        events.add(caption to data)
    }
    private var telemetryLogger: LogSystem? = null

    @BeforeEach
    fun setUp() {
        Logger.reset()
        Logger.attachLogger(recorder)
        Faults.reset()
        CrashCapture.uninstall()
    }

    @AfterEach
    fun tearDown() {
        telemetryLogger?.let(Logger::removeLogger)
        telemetryLogger = null
        CrashCapture.uninstall()
        // Back to standalone defaults for the next test.
        ArchitectureManager().wireLogging()
        com.rmsftc.cmd1.logging.Log.setTypedSink(null)
        com.rmsftc.fsm.logging.Log.setTypedSink(null)
        com.rmsftc.bttree.logging.Log.setTypedSink(null)
        com.rmsftc.cmd2.logging.Log.setTypedSink(null)
        com.rmsftc.actors.logging.Log.setTypedSink(null)
        com.rmsftc.dataflow.logging.Log.setTypedSink(null)
        com.rmsftc.goap.logging.Log.setTypedSink(null)
        com.rmsftc.cmd1.logging.Faults.setSink(null)
        com.rmsftc.cmd2.logging.Faults.setSink(null)
        com.rmsftc.actors.logging.Faults.setSink(null)
        com.rmsftc.goap.logging.Faults.setSink(null)
        Actors.reset()
        Dataflow.reset()
        Faults.reset()
        Logger.reset()
    }

    private fun messages(fragment: String): List<String> =
        events.map { it.second }.filter { it.contains(fragment) }

    @Test
    fun `full match simulation init auto teleop stop`() {
        val clock = FakeClock()
        val manager = ArchitectureManager(clock)
        val telemetry = RecordingTelemetry()

        // ---- init: quiet logging + session header (what
        // ArchitecturalOpMode does around build()).
        telemetryLogger = manager.enableLogging(telemetry)
        val header = manager.logSessionHeader("MatchSim")
        assertTrue(header.contains("opMode=MatchSim"), header)
        assertTrue(header.contains("quiet"), header)
        assertTrue(header.contains("faults: none"), header)

        // ---- build: one of everything, like a real OpMode.
        var treeTicks = 0
        manager.tree {
            action("drive", tick = {
                treeTicks++
                clock.advanceMs(5) // simulated loop work
                NodeStatus.RUNNING
            })
        }
        manager.stateMachine {
            case("auto") { onExecute { } }
        }
        manager.schedule(
            Commands.runOnce(Runnable { }).apply { name = "intake-on" }
        )
        manager.scheduleStream(
            Streams.runOnce(Runnable { }).withName("shooter-spin")
        )
        val intake = Actors.spawn<String>("intake") { behavior ->
            behavior.on(String::class.java) { _, _ -> }
        }
        val scored = Fact.of(0)
        val hasBall = Fact.of(false)
        var ballSeen = true
        val agent = GoapAgent(
            Supplier {
                WorldState.empty().with(hasBall, ballSeen).with(scored, 0)
            },
            WorldState.empty().with(scored, 1),
            listOf(
                GoapAction.named("shoot").requires(hasBall, true)
                    .effect(scored, 1).perform(Runnable { })
                    .doneWhen { true }.build()
            )
        )
        manager.agent(agent)

        // ---- autonomous: 20 loops at a healthy loop time.
        manager.startAll()
        repeat(20) {
            manager.tickAll()
            clock.advanceMs(10)
        }
        assertEquals(20, treeTicks)
        assertEquals(0L, manager.loopOverrunCount())
        assertEquals("faults: none", Faults.telemetryLine())

        // ---- teleop: things go wrong in four different modules.
        val arm = Token.of("arm")
        val streamHolder = Streams.run(Runnable { }).requiring(arm)
            .withName("arm-hold")
        streamHolder.withPriority(10)
        manager.scheduleStream(streamHolder)
        manager.scheduleStream(
            Streams.run(Runnable { }).requiring(arm).withName("arm-junior")
        )
        val cmd1Holder = Commands.run(Runnable { }, "lift").apply {
            name = "lift-hold"
            priority = 10
        }
        manager.schedule(cmd1Holder)
        manager.schedule(
            Commands.run(Runnable { }, "lift").apply { name = "lift-junior" }
        )
        Actors.stop(intake)
        intake.tell("spin")
        ballSeen = false
        // Wait out any plan state, then the agent finds no plan.
        repeat(30) {
            manager.tickAll()
            clock.advanceMs(10)
        }

        assertEquals(1L, Faults.count(BAFault.CMD2_COMMAND_REJECTED))
        assertEquals(1L, Faults.count(BAFault.CMD1_COMMAND_REJECTED))
        assertEquals(1L, Faults.count(BAFault.ACTOR_DEAD_LETTER))
        assertTrue(Faults.count(BAFault.GOAP_NO_PLAN) >= 1)
        assertTrue(Faults.isActive(BAFault.CMD2_COMMAND_REJECTED))
        assertTrue(Faults.isActive(BAFault.CMD1_COMMAND_REJECTED))
        assertTrue(Faults.isActive(BAFault.ACTOR_DEAD_LETTER))
        assertTrue(Faults.isActive(BAFault.GOAP_NO_PLAN))
        val faultLine = Faults.telemetryLine()
        assertTrue(faultLine.contains("CMD1_COMMAND_REJECTED x1 (active)"), faultLine)
        assertTrue(faultLine.contains("ACTOR_DEAD_LETTER x1 (active)"), faultLine)
        assertTrue(faultLine.contains("GOAP_NO_PLAN x"), faultLine)

        // ---- recovery: free commands are accepted, ball reappears.
        manager.scheduleStream(
            Streams.runOnce(Runnable { }).withName("free-stream")
        )
        manager.schedule(
            Commands.runOnce(Runnable { }).apply { name = "free-cmd1" }
        )
        assertFalse(Faults.isActive(BAFault.CMD2_COMMAND_REJECTED))
        assertFalse(Faults.isActive(BAFault.CMD1_COMMAND_REJECTED))
        // Counts survive clearing.
        assertEquals(1L, Faults.count(BAFault.CMD2_COMMAND_REJECTED))
        ballSeen = true
        repeat(40) {
            manager.tickAll()
            clock.advanceMs(10)
        }
        assertFalse(Faults.isActive(BAFault.GOAP_NO_PLAN))

        // ---- stop: invalidate everything; dead-letter fault clears
        // with the actor reset, counts remain for the post-match read.
        manager.invalidateAll()
        assertFalse(Faults.isActive(BAFault.ACTOR_DEAD_LETTER))
        assertTrue(Faults.activeFaults().isEmpty(), Faults.telemetryLine())
        assertTrue(
            Faults.telemetryLine().contains("ACTOR_DEAD_LETTER x1"),
            Faults.telemetryLine()
        )

        // ---- clutter: a whole match of loops produced a handful of
        // lines — header, the four problems, their fault
        // raise/clear transitions, nothing per-loop.
        assertTrue(events.size <= 20, "events=$events")
        assertTrue(messages("scheduled").isEmpty(), "$events")
        assertTrue(messages("spawned").isEmpty(), "$events")
        assertEquals(1, messages("opMode=MatchSim").size)
        // Each problem: its module WARN plus one fault-transition
        // WARN (the detail repeats the message), never per-loop.
        assertEquals(2, messages("arm-junior rejected").size)
        assertEquals(2, messages("dead letter").size)
        assertEquals(2, messages("no plan for goal").size)
    }

    @Test
    fun `telemetry clutter scenario quiet vs opted in`() {
        val clock = FakeClock()
        val manager = ArchitectureManager(clock)
        val telemetry = RecordingTelemetry()
        telemetryLogger = manager.enableLogging(telemetry)
        manager.logSessionHeader("ClutterSim")

        // A busy OpMode: many commands, trees, machines, loops.
        manager.tree {
            action("work", tick = { NodeStatus.RUNNING })
        }
        manager.stateMachine {
            case("run") { onExecute { } }
        }
        manager.startAll()
        repeat(50) { i ->
            manager.schedule(
                Commands.runOnce(Runnable { }).apply { name = "cmd-$i" }
            )
            manager.scheduleStream(
                Streams.runOnce(Runnable { }).withName("stream-$i")
            )
            manager.tickAll()
            clock.advanceMs(10)
        }

        // Quiet: only the session header reached the sinks.
        assertEquals(1, events.size, "$events")
        assertEquals("com.rmsftc.ftc: Session", events[0].first)

        // Opting cmd1 in surfaces its lifecycle, still nothing else.
        manager.enableLogging(telemetry, BAType.CMD1).also {
            telemetryLogger?.let(Logger::removeLogger)
            telemetryLogger = it
        }
        events.clear()
        manager.schedule(
            Commands.runOnce(Runnable { }).apply { name = "watched" }
        )
        manager.scheduleStream(
            Streams.runOnce(Runnable { }).withName("unwatched")
        )
        manager.tickAll()
        assertTrue(messages("name=watched").isNotEmpty(), "$events")
        assertTrue(messages("unwatched scheduled").isEmpty(), "$events")
    }

    @Test
    fun `fault lifecycle counts active and cleared`() {
        val manager = ArchitectureManager(FakeClock())
        telemetryLogger = manager.enableLogging(RecordingTelemetry())

        assertEquals("faults: none", Faults.telemetryLine())

        // Three rejections in a row: count grows, fault stays active.
        val arm = Token.of("arm")
        val holder = Streams.run(Runnable { }).requiring(arm)
            .withName("holder")
        holder.withPriority(10)
        manager.scheduleStream(holder)
        repeat(3) { i ->
            manager.scheduleStream(
                Streams.run(Runnable { }).requiring(arm)
                    .withName("junior-$i")
            )
        }
        assertEquals(3L, Faults.count(BAFault.CMD2_COMMAND_REJECTED))
        assertTrue(Faults.isActive(BAFault.CMD2_COMMAND_REJECTED))
        assertTrue(
            Faults.lastDetail(BAFault.CMD2_COMMAND_REJECTED)
                .contains("junior-2"),
            Faults.lastDetail(BAFault.CMD2_COMMAND_REJECTED)
        )
        assertEquals(
            "faults: CMD2_COMMAND_REJECTED x3 (active)",
            Faults.telemetryLine()
        )

        // One accept clears it; the count is the match total.
        manager.scheduleStream(
            Streams.runOnce(Runnable { }).withName("recovery")
        )
        assertFalse(Faults.isActive(BAFault.CMD2_COMMAND_REJECTED))
        assertEquals(
            "faults: CMD2_COMMAND_REJECTED x3",
            Faults.telemetryLine()
        )

        // Reset (OpMode init) starts counts over.
        Faults.reset()
        assertEquals("faults: none", Faults.telemetryLine())
        assertEquals(0L, Faults.count(BAFault.CMD2_COMMAND_REJECTED))
    }

    @Test
    fun `loop overrun logging threshold throttle and fault`() {
        val clock = FakeClock()
        val manager = ArchitectureManager(clock)
        telemetryLogger = manager.enableLogging(RecordingTelemetry())
        assertEquals(50L, manager.loopOverrunThresholdMs())

        var workMs = 5L
        manager.tree {
            action("work", tick = {
                clock.advanceMs(workMs)
                NodeStatus.RUNNING
            })
        }

        // Healthy loops: stats update, no fault, no log.
        repeat(5) { manager.tickAll() }
        assertEquals(5.0, manager.lastLoopTimeMs(), 0.001)
        assertEquals(0L, manager.loopOverrunCount())
        assertTrue(messages("Loop Overrun").isEmpty(), "$events")
        assertFalse(Faults.isActive(BAFault.LOOP_OVERRUN))

        // A slow loop: WARN once, fault active, count 1.
        workMs = 80
        manager.tickAll()
        assertEquals(80.0, manager.lastLoopTimeMs(), 0.001)
        assertEquals(80.0, manager.maxLoopTimeMs(), 0.001)
        assertEquals(1L, manager.loopOverrunCount())
        assertTrue(Faults.isActive(BAFault.LOOP_OVERRUN))
        assertEquals(1, messages("tickAll took 80.0 ms").size)

        // Still slow, but inside the 1s throttle window: fault count
        // grows, no second log line.
        repeat(3) { manager.tickAll() }
        assertEquals(4L, manager.loopOverrunCount())
        assertEquals(4L, Faults.count(BAFault.LOOP_OVERRUN))
        assertEquals(1, messages("tickAll took").size)

        // After the throttle window, the next overrun logs again.
        clock.advanceMs(1_100)
        manager.tickAll()
        assertEquals(2, messages("tickAll took").size)

        // Back on time: fault clears, count remains.
        workMs = 5
        manager.tickAll()
        assertFalse(Faults.isActive(BAFault.LOOP_OVERRUN))
        assertEquals(5L, Faults.count(BAFault.LOOP_OVERRUN))

        // Custom threshold, then disabled.
        manager.setLoopOverrunThresholdMs(3)
        manager.tickAll() // 5 ms work is now an overrun
        assertEquals(6L, manager.loopOverrunCount())
        manager.setLoopOverrunThresholdMs(0)
        workMs = 500
        manager.tickAll()
        assertEquals(6L, manager.loopOverrunCount())
        assertEquals(500.0, manager.maxLoopTimeMs(), 0.001)

        manager.resetLoopStats()
        assertEquals(0L, manager.loopOverrunCount())
        assertEquals(0.0, manager.maxLoopTimeMs(), 0.001)
    }
}
