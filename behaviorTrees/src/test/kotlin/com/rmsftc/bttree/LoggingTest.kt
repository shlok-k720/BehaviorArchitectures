package com.rmsftc.bttree

import com.rmsftc.bttree.logging.Log
import com.rmsftc.bttree.logging.LogLevel
import com.rmsftc.bttree.logging.LogType
import com.rmsftc.bttree.nodes.RetryNode
import com.rmsftc.bttree.nodes.TimeoutNode
import com.rmsftc.utils.Clock
import com.rmsftc.utils.blackboard.Blackboard
import com.rmsftc.utils.logger.Logger
import com.rmsftc.utils.math.units.NumericalValue
import com.rmsftc.utils.math.units.basic.TimeUnit
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Typed logging: no per-tick spam from a running node, and timeout /
 * retry-exhaustion say why the node failed.
 */
class LoggingTest {

    private data class Event(
        val type: LogType,
        val level: LogLevel,
        val caption: String,
        val message: String
    )

    private val events = ArrayList<Event>()

    @BeforeEach
    fun capture() {
        Logger.reset()
        Log.setEnabledTypes(LogType.TREES)
        Log.setTypedSink { type, level, caption, message ->
            events.add(Event(type, level, caption, message))
        }
    }

    @AfterEach
    fun restore() {
        Log.setTypedSink(null)
        Log.setEnabledTypes(LogType.TREES)
        Logger.reset()
    }

    @Test
    fun `a running node logs once, not per tick`() {
        val node = TestBehaviorNode("slow", Blackboard())
        repeat(10) { assertEquals(NodeStatus.RUNNING, node.tick()) }
        assertEquals(1, events.size)
        assertEquals(Captions.NODE_STARTED, events[0].caption)

        node.invalidate()
        assertEquals(
            listOf(Captions.NODE_STARTED, Captions.NODE_INVALIDATED),
            events.map { it.caption }
        )
    }

    @Test
    fun `timeout logs why it failed, once`() {
        var nowNs = 0L
        val clock = Clock { NumericalValue(nowNs.toDouble(), TimeUnit.NANOSECOND) }
        val child = TestBehaviorNode("child", Blackboard())
        val timeout = TimeoutNode("limit", Blackboard(), 100, child, clock)
        assertEquals(NodeStatus.RUNNING, timeout.tick())
        nowNs = 200_000_000L
        assertEquals(NodeStatus.FAILURE, timeout.tick())

        val timeouts = events.filter { it.message.contains("timed out") }
        assertEquals(1, timeouts.size)
        assertTrue(timeouts[0].message.contains("100ms"))
    }

    @Test
    fun `retry exhaustion logs the attempt count`() {
        val child = TestBehaviorNode(
            "flaky", Blackboard(),
            mutableListOf(NodeStatus.FAILURE, NodeStatus.FAILURE)
        )
        val retry = RetryNode("retry", Blackboard(), 2, child)
        assertEquals(NodeStatus.FAILURE, retry.tick())
        assertTrue(events.any {
            it.message.contains("failed 2 times, giving up")
        })
    }

    @Test
    fun `quiet filter drops node lifecycle info`() {
        Log.setEnabledTypes()
        val node = TestBehaviorNode(
            "quiet", Blackboard(), mutableListOf(NodeStatus.SUCCESS)
        )
        assertEquals(NodeStatus.SUCCESS, node.tick())
        assertTrue(events.isEmpty())
    }
}
