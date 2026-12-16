package com.rmsftc.ftc

import com.rmsftc.actors.core.Actors
import com.rmsftc.bttree.Captions as TreeCaptions
import com.rmsftc.bttree.NodeStatus
import com.rmsftc.cmd1.Captions as Cmd1Captions
import com.rmsftc.cmd1.cmd.Commands
import com.rmsftc.cmd2.dsl.TextScript
import com.rmsftc.cmd2.dsl.VerbRegistry
import com.rmsftc.cmd2.frp.Streams
import com.rmsftc.cmd2.requirements.Token
import com.rmsftc.dataflow.Dataflow
import com.rmsftc.fsm.Captions as FsmCaptions
import com.rmsftc.goap.agent.GoapAgent
import com.rmsftc.goap.core.Fact
import com.rmsftc.goap.core.GoapAction
import com.rmsftc.goap.core.WorldState
import com.rmsftc.utils.logger.LogSystem
import com.rmsftc.utils.logger.Logger
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * One-call wiring: enableLogging is quiet by default (WARN/ERROR only),
 * types opt in per module, and wireLogging() enables everything. Every
 * module is covered, including cmd1/fsm/trees: wiring routes them
 * under their BAType too.
 */
class LoggingWiringTest {

    private val events = ArrayList<Pair<String, String>>()
    private val recorder: LogSystem = LogSystem { caption, data, _ ->
        events.add(caption to data)
    }
    private var telemetryLogger: LogSystem? = null

    @BeforeEach
    fun attachRecorder() {
        Logger.reset()
        Logger.attachLogger(recorder)
    }

    @AfterEach
    fun restore() {
        telemetryLogger?.let(Logger::removeLogger)
        telemetryLogger = null
        // Back to standalone defaults: all types enabled, no sinks wired
        // into Logger, shared runtimes clean for the next test.
        ArchitectureManager().wireLogging()
        com.rmsftc.cmd1.logging.Log.setTypedSink(null)
        com.rmsftc.fsm.logging.Log.setTypedSink(null)
        com.rmsftc.bttree.logging.Log.setTypedSink(null)
        com.rmsftc.cmd2.logging.Log.setTypedSink(null)
        com.rmsftc.actors.logging.Log.setTypedSink(null)
        com.rmsftc.dataflow.logging.Log.setTypedSink(null)
        com.rmsftc.goap.logging.Log.setTypedSink(null)
        Actors.reset()
        Dataflow.reset()
        Logger.reset()
    }

    private fun anyCaption(caption: String): Boolean =
        events.any { it.first == caption }

    private fun anyMessage(fragment: String): Boolean =
        events.any { it.second.contains(fragment) }

    /** Exercises one INFO event from every module. */
    private fun exerciseEveryModule(manager: ArchitectureManager) {
        val cmd1 = Commands.runOnce(Runnable { })
        cmd1.name = "cmd1-info"
        manager.schedule(cmd1)
        manager.scheduleStream(Streams.runOnce(Runnable { }).withName("cmd2-info"))
        manager.tree {
            action("tree-info", tick = { NodeStatus.SUCCESS })
        }
        manager.stateMachine {
            case("fsm-info") { onExecute { } }
        }
        manager.startAll()
        manager.tickTrees()
        Actors.spawn<String>("actor-info") { behavior ->
            behavior.on(String::class.java) { _, _ -> }
        }
        Dataflow.reset()
        val scored = Fact.of(0)
        val agent = GoapAgent(
            java.util.function.Supplier { WorldState.empty().with(scored, 0) },
            WorldState.empty().with(scored, 1),
            listOf(
                GoapAction.named("goap-info").effect(scored, 1)
                    .perform(Runnable { }).doneWhen { true }.build()
            )
        )
        agent.tick()
        val verbs = VerbRegistry()
            .registerNoArgs("shoot") { Streams.runOnce(Runnable { }) }
        TextScript.parse(verbs, "shoot")
    }

    @Test
    fun `enableLogging is quiet by default but warnings pass`() {
        val manager = ArchitectureManager()
        telemetryLogger = manager.enableLogging(RecordingTelemetry())

        exerciseEveryModule(manager)

        assertTrue(!anyCaption(Cmd1Captions.CMD_SCHEDULED), "$events")
        assertTrue(!anyMessage("cmd2-info scheduled"), "$events")
        assertTrue(!anyCaption(TreeCaptions.NODE_STARTED), "$events")
        assertTrue(!anyCaption(FsmCaptions.FSM_STATE_ENTERED), "$events")
        assertTrue(!anyMessage("actor-info spawned"), "$events")
        assertTrue(!anyMessage("stateful nodes"), "$events")
        assertTrue(!anyMessage("goal goal selected"), "$events")
        assertTrue(!anyMessage("script parsed"), "$events")
        assertTrue(!anyCaption("com.rmsftc.ftc: Manager Start"), "$events")

        // A rejection (WARN) still reaches the sinks.
        val arm = Token.of("arm")
        val holder = Streams.run(Runnable { }).requiring(arm).withName("holder")
        holder.withPriority(10)
        manager.scheduleStream(holder)
        manager.scheduleStream(
            Streams.run(Runnable { }).requiring(arm).withName("junior")
        )
        assertTrue(anyMessage("junior rejected"), "$events")
        manager.cancelStream(holder)
    }

    @Test
    fun `enableLogging opts in only the named types`() {
        val manager = ArchitectureManager()
        telemetryLogger = manager.enableLogging(
            RecordingTelemetry(), BAType.CMD1, BAType.DSL
        )

        exerciseEveryModule(manager)

        assertTrue(anyCaption(Cmd1Captions.CMD_SCHEDULED), "$events")
        assertTrue(anyMessage("script parsed"), "$events")
        assertTrue(!anyMessage("cmd2-info scheduled"), "$events")
        assertTrue(!anyCaption(FsmCaptions.FSM_STATE_ENTERED), "$events")
        assertTrue(!anyCaption(TreeCaptions.NODE_STARTED), "$events")
    }

    @Test
    fun `wireLogging enables every module`() {
        val manager = ArchitectureManager()
        manager.wireLogging()

        exerciseEveryModule(manager)

        assertTrue(anyCaption(Cmd1Captions.CMD_SCHEDULED), "$events")
        assertTrue(anyMessage("cmd2-info scheduled"), "$events")
        assertTrue(anyCaption(TreeCaptions.NODE_STARTED), "$events")
        assertTrue(anyCaption(FsmCaptions.FSM_STATE_ENTERED), "$events")
        assertTrue(anyMessage("actor-info spawned"), "$events")
        assertTrue(anyMessage("stateful nodes"), "$events")
        assertTrue(anyMessage("goal goal selected"), "$events")
        assertTrue(anyMessage("script parsed"), "$events")
        assertTrue(anyCaption("com.rmsftc.ftc: Manager Start"), "$events")
    }
}
