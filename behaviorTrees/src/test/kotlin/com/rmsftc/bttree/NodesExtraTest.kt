package com.rmsftc.bttree

import com.rmsftc.bttree.nodes.ActionNode
import com.rmsftc.bttree.nodes.ConditionNode
import com.rmsftc.bttree.nodes.FallbackNode
import com.rmsftc.bttree.nodes.InverterNode
import com.rmsftc.bttree.nodes.ParallelNode
import com.rmsftc.bttree.nodes.ParallelPolicy
import com.rmsftc.bttree.nodes.ReactiveSelectorNode
import com.rmsftc.bttree.nodes.RepeatNode
import com.rmsftc.bttree.nodes.RetryNode
import com.rmsftc.bttree.nodes.SequenceNode
import com.rmsftc.bttree.nodes.SucceederNode
import com.rmsftc.bttree.nodes.TimeoutNode
import com.rmsftc.utils.Clock
import com.rmsftc.utils.blackboard.Blackboard
import com.rmsftc.utils.math.units.NumericalValue
import com.rmsftc.utils.math.units.basic.TimeUnit
import java.util.function.BooleanSupplier
import java.util.function.Supplier
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Every node type's edges: empty composites, reuse, reset, invalidate,
 * children(), and the ParallelPolicy table. */
class NodesExtraTest {

    private val board = Blackboard()

    private fun node(
        name: String,
        vararg results: NodeStatus
    ): TestBehaviorNode =
        TestBehaviorNode(name, board, results.toMutableList())

    // ---- BehaviorNode base ----

    @Test
    fun `status is null before the first tick and set after`() {
        val leaf = node("leaf", NodeStatus.RUNNING, NodeStatus.SUCCESS)
        assertNull(leaf.status)
        assertEquals(NodeStatus.RUNNING, leaf.tick())
        assertEquals(NodeStatus.RUNNING, leaf.status)
        assertEquals(NodeStatus.SUCCESS, leaf.tick())
        assertEquals(NodeStatus.SUCCESS, leaf.status)
    }

    @Test
    fun `invalidate before any tick does nothing`() {
        val leaf = node("leaf", NodeStatus.SUCCESS)
        leaf.invalidate()
        assertEquals(0, leaf.ends)
        assertNull(leaf.status)
        assertEquals(NodeStatus.SUCCESS, leaf.tick())
    }

    @Test
    fun `invalidate after finishing does not end the node twice`() {
        val leaf = node("leaf", NodeStatus.SUCCESS)
        assertEquals(NodeStatus.SUCCESS, leaf.tick())
        leaf.invalidate()
        assertEquals(1, leaf.ends)
        assertEquals(NodeStatus.SUCCESS, leaf.status)
    }

    @Test
    fun `reset returns a finished node to never-ticked`() {
        val leaf = node("leaf", NodeStatus.SUCCESS, NodeStatus.FAILURE)
        assertEquals(NodeStatus.SUCCESS, leaf.tick())
        leaf.reset()
        assertNull(leaf.status)
        assertEquals(NodeStatus.FAILURE, leaf.tick())
        assertEquals(2, leaf.starts)
    }

    @Test
    fun `toTreeString shows NONE before ticking`() {
        val leaf = node("leaf", NodeStatus.SUCCESS)
        val text = leaf.toTreeString()
        assertTrue(text.contains("leaf"))
        assertTrue(text.contains("NONE"))
    }

    @Test
    fun `node status values are complete`() {
        assertEquals(
            listOf(
                NodeStatus.SUCCESS,
                NodeStatus.FAILURE,
                NodeStatus.RUNNING
            ),
            NodeStatus.values().toList()
        )
    }

    @Test
    fun `captions are distinct and namespaced`() {
        val captions = listOf(
            Captions.NODE_STARTED,
            Captions.NODE_TICKED,
            Captions.NODE_FINISHED,
            Captions.NODE_INVALIDATED,
            Captions.NODE_RESET
        )
        assertEquals(captions.size, captions.toSet().size)
        assertTrue(captions.all { it.startsWith("com.rmsftc.bttree: ") })
    }

    // ---- Leaves ----

    @Test
    fun `action node with null start and end still ticks`() {
        val action = ActionNode(
            "action", board, null, Supplier { NodeStatus.SUCCESS }, null
        )
        assertEquals(NodeStatus.SUCCESS, action.tick())
        assertTrue(action.children().isEmpty())
    }

    @Test
    fun `action node start and end run once around a running action`() {
        val events = ArrayList<String>()
        var result = NodeStatus.RUNNING
        val action = ActionNode(
            "action",
            board,
            { events.add("start") },
            Supplier { result },
            { events.add("end") }
        )
        assertEquals(NodeStatus.RUNNING, action.tick())
        assertEquals(NodeStatus.RUNNING, action.tick())
        result = NodeStatus.SUCCESS
        assertEquals(NodeStatus.SUCCESS, action.tick())
        assertEquals(listOf("start", "end"), events)
    }

    @Test
    fun `action node invalidate runs its end`() {
        var ends = 0
        val action = ActionNode(
            "action",
            board,
            null,
            Supplier { NodeStatus.RUNNING },
            { ends++ }
        )
        assertEquals(NodeStatus.RUNNING, action.tick())
        action.invalidate()
        assertEquals(1, ends)
        assertEquals(NodeStatus.FAILURE, action.status)
    }

    @Test
    fun `condition node re-evaluates on every tick`() {
        var ready = false
        val condition = ConditionNode(
            "condition", board, BooleanSupplier { ready }
        )
        assertEquals(NodeStatus.FAILURE, condition.tick())
        ready = true
        assertEquals(NodeStatus.SUCCESS, condition.tick())
        ready = false
        assertEquals(NodeStatus.FAILURE, condition.tick())
        assertTrue(condition.children().isEmpty())
    }

    // ---- Decorators ----

    @Test
    fun `inverter exposes its child and reset resets it`() {
        val child = node("child", NodeStatus.RUNNING, NodeStatus.SUCCESS)
        val inverter = InverterNode("inverter", board, child)
        assertEquals(listOf(child), inverter.children())
        assertEquals(NodeStatus.RUNNING, inverter.tick())
        inverter.reset()
        assertNull(inverter.status)
        assertNull(child.status)
        assertEquals(1, child.ends)
    }

    @Test
    fun `succeeder exposes its child and passes running through`() {
        val child = node("child", NodeStatus.RUNNING, NodeStatus.FAILURE)
        val succeeder = SucceederNode("succeeder", board, child)
        assertEquals(listOf(child), succeeder.children())
        assertEquals(NodeStatus.RUNNING, succeeder.tick())
        assertEquals(NodeStatus.SUCCESS, succeeder.tick())
    }

    @Test
    fun `succeeder invalidate aborts a running child`() {
        val child = node("child", NodeStatus.RUNNING)
        val succeeder = SucceederNode("succeeder", board, child)
        assertEquals(NodeStatus.RUNNING, succeeder.tick())
        succeeder.invalidate()
        assertEquals(1, child.ends)
        assertEquals(NodeStatus.FAILURE, child.status)
    }

    @Test
    fun `repeat with target one succeeds on the first success`() {
        val child = node("child", NodeStatus.SUCCESS)
        val repeat = RepeatNode("repeat", board, 1, child)
        assertEquals(listOf(child), repeat.children())
        assertEquals(NodeStatus.SUCCESS, repeat.tick())
        assertEquals(1, child.ticks)
    }

    @Test
    fun `repeat counts successes across running ticks`() {
        val child = node(
            "child",
            NodeStatus.RUNNING, NodeStatus.SUCCESS,
            NodeStatus.RUNNING, NodeStatus.SUCCESS
        )
        val repeat = RepeatNode("repeat", board, 2, child)
        assertEquals(NodeStatus.RUNNING, repeat.tick())
        assertEquals(NodeStatus.RUNNING, repeat.tick())
        assertEquals(NodeStatus.SUCCESS, repeat.tick())
    }

    @Test
    fun `repeat failure after some successes fails at once`() {
        val child = node(
            "child", NodeStatus.SUCCESS, NodeStatus.FAILURE
        )
        val repeat = RepeatNode("repeat", board, 3, child)
        assertEquals(NodeStatus.FAILURE, repeat.tick())
        assertEquals(2, child.ticks)
    }

    @Test
    fun `repeat reset clears the success count`() {
        val child = node(
            "child",
            NodeStatus.SUCCESS, NodeStatus.RUNNING,
            NodeStatus.SUCCESS, NodeStatus.SUCCESS
        )
        val repeat = RepeatNode("repeat", board, 2, child)
        assertEquals(NodeStatus.RUNNING, repeat.tick())
        repeat.reset()
        assertEquals(NodeStatus.SUCCESS, repeat.tick())
        assertEquals(4, child.ticks)
    }

    @Test
    fun `retry with one attempt fails on the first failure`() {
        val child = node("child", NodeStatus.FAILURE)
        val retry = RetryNode("retry", board, 1, child)
        assertEquals(listOf(child), retry.children())
        assertEquals(NodeStatus.FAILURE, retry.tick())
        assertEquals(1, child.ticks)
    }

    @Test
    fun `retry succeeds after a running attempt fails`() {
        val child = node(
            "child",
            NodeStatus.RUNNING, NodeStatus.FAILURE, NodeStatus.SUCCESS
        )
        val retry = RetryNode("retry", board, 2, child)
        assertEquals(NodeStatus.RUNNING, retry.tick())
        assertEquals(NodeStatus.SUCCESS, retry.tick())
    }

    @Test
    fun `retry reset clears the attempt count`() {
        val child = node(
            "child",
            NodeStatus.FAILURE, NodeStatus.RUNNING,
            NodeStatus.FAILURE, NodeStatus.SUCCESS
        )
        val retry = RetryNode("retry", board, 2, child)
        assertEquals(NodeStatus.RUNNING, retry.tick())
        retry.reset()
        assertEquals(NodeStatus.SUCCESS, retry.tick())
    }

    @Test
    fun `timeout with zero duration fails without ticking the child`() {
        val child = node("child", NodeStatus.SUCCESS)
        val timeout = TimeoutNode("timeout", board, 0, child)
        assertEquals(listOf(child), timeout.children())
        assertEquals(NodeStatus.FAILURE, timeout.tick())
        assertEquals(0, child.ticks)
    }

    @Test
    fun `timeout passes a child failure through before the deadline`() {
        var nanos = 0L
        val clock = Clock {
            NumericalValue(nanos.toDouble(), TimeUnit.NANOSECOND)
        }
        val child = node("child", NodeStatus.FAILURE)
        val timeout = TimeoutNode("timeout", board, 100, child, clock)
        assertEquals(NodeStatus.FAILURE, timeout.tick())
    }

    @Test
    fun `timeout reset resets the child`() {
        val child = node("child", NodeStatus.RUNNING, NodeStatus.SUCCESS)
        val timeout = TimeoutNode("timeout", board, 10_000, child)
        assertEquals(NodeStatus.RUNNING, timeout.tick())
        timeout.reset()
        assertNull(timeout.status)
        assertNull(child.status)
        assertEquals(NodeStatus.SUCCESS, timeout.tick())
    }

    // ---- Composites ----

    @Test
    fun `empty sequence succeeds and empty fallback and selector fail`() {
        assertEquals(
            NodeStatus.SUCCESS,
            SequenceNode("seq", board, emptyList()).tick()
        )
        assertEquals(
            NodeStatus.FAILURE,
            FallbackNode("fallback", board, emptyList()).tick()
        )
        assertEquals(
            NodeStatus.FAILURE,
            ReactiveSelectorNode("reactive", board, emptyList()).tick()
        )
    }

    @Test
    fun `sequence runs all succeeding children in one tick`() {
        val a = node("a", NodeStatus.SUCCESS)
        val b = node("b", NodeStatus.SUCCESS)
        val sequence = SequenceNode("seq", board, listOf(a, b))
        assertEquals(listOf(a, b), sequence.children())
        assertEquals(NodeStatus.SUCCESS, sequence.tick())
        assertEquals(1, a.ticks)
        assertEquals(1, b.ticks)
    }

    @Test
    fun `sequence failure stops later children`() {
        val a = node("a", NodeStatus.FAILURE)
        val b = node("b", NodeStatus.SUCCESS)
        val sequence = SequenceNode("seq", board, listOf(a, b))
        assertEquals(NodeStatus.FAILURE, sequence.tick())
        assertEquals(0, b.ticks)
    }

    @Test
    fun `sequence restarts from the first child when reused`() {
        val a = node("a", NodeStatus.SUCCESS, NodeStatus.SUCCESS)
        val b = node("b", NodeStatus.SUCCESS, NodeStatus.SUCCESS)
        val sequence = SequenceNode("seq", board, listOf(a, b))
        assertEquals(NodeStatus.SUCCESS, sequence.tick())
        assertEquals(NodeStatus.SUCCESS, sequence.tick())
        assertEquals(2, a.ticks)
        assertEquals(2, b.ticks)
    }

    @Test
    fun `fallback success stops later children`() {
        val a = node("a", NodeStatus.SUCCESS)
        val b = node("b", NodeStatus.SUCCESS)
        val fallback = FallbackNode("fallback", board, listOf(a, b))
        assertEquals(listOf(a, b), fallback.children())
        assertEquals(NodeStatus.SUCCESS, fallback.tick())
        assertEquals(0, b.ticks)
    }

    @Test
    fun `fallback resumes the running child without retrying earlier ones`() {
        val a = node("a", NodeStatus.FAILURE)
        val b = node("b", NodeStatus.RUNNING, NodeStatus.SUCCESS)
        val fallback = FallbackNode("fallback", board, listOf(a, b))
        assertEquals(NodeStatus.RUNNING, fallback.tick())
        assertEquals(NodeStatus.SUCCESS, fallback.tick())
        assertEquals(1, a.ticks)
        assertEquals(2, b.ticks)
    }

    @Test
    fun `fallback restarts from the first child when reused`() {
        val a = node("a", NodeStatus.FAILURE, NodeStatus.SUCCESS)
        val b = node("b", NodeStatus.SUCCESS)
        val fallback = FallbackNode("fallback", board, listOf(a, b))
        assertEquals(NodeStatus.SUCCESS, fallback.tick())
        assertEquals(NodeStatus.SUCCESS, fallback.tick())
        assertEquals(2, a.ticks)
        assertEquals(1, b.ticks)
    }

    @Test
    fun `reactive selector succeeds on the first success and stops`() {
        val a = node("a", NodeStatus.FAILURE)
        val b = node("b", NodeStatus.SUCCESS)
        val c = node("c", NodeStatus.SUCCESS)
        val reactive = ReactiveSelectorNode(
            "reactive", board, listOf(a, b, c)
        )
        assertEquals(listOf(a, b, c), reactive.children())
        assertEquals(NodeStatus.SUCCESS, reactive.tick())
        assertEquals(0, c.ticks)
    }

    @Test
    fun `reactive selector invalidate aborts the running child`() {
        val a = node("a", NodeStatus.FAILURE, NodeStatus.FAILURE)
        val b = node("b", NodeStatus.RUNNING)
        val reactive = ReactiveSelectorNode("reactive", board, listOf(a, b))
        assertEquals(NodeStatus.RUNNING, reactive.tick())
        reactive.invalidate()
        assertEquals(1, b.ends)
        assertEquals(NodeStatus.FAILURE, b.status)
    }

    @Test
    fun `reactive selector reset resets every child`() {
        val a = node("a", NodeStatus.RUNNING)
        val b = node("b", NodeStatus.SUCCESS)
        val reactive = ReactiveSelectorNode("reactive", board, listOf(a, b))
        assertEquals(NodeStatus.RUNNING, reactive.tick())
        reactive.reset()
        assertNull(reactive.status)
        assertNull(a.status)
        assertNull(b.status)
    }

    @Test
    fun `parallel exposes children and ticks them all each tick`() {
        val a = node("a", NodeStatus.RUNNING, NodeStatus.SUCCESS)
        val b = node("b", NodeStatus.RUNNING, NodeStatus.SUCCESS)
        val parallel = ParallelNode(
            "parallel", board, ParallelPolicy.JOIN, listOf(a, b)
        )
        assertEquals(listOf(a, b), parallel.children())
        assertEquals(NodeStatus.RUNNING, parallel.tick())
        assertEquals(NodeStatus.SUCCESS, parallel.tick())
        assertEquals(2, a.ticks)
        assertEquals(2, b.ticks)
    }

    @Test
    fun `parallel with no children follows its policy`() {
        assertEquals(
            NodeStatus.SUCCESS,
            ParallelNode(
                "p", board, ParallelPolicy.JOIN, emptyList()
            ).tick()
        )
        assertEquals(
            NodeStatus.FAILURE,
            ParallelNode(
                "p", board, ParallelPolicy.ANY_SUCCESS, emptyList()
            ).tick()
        )
        assertEquals(
            NodeStatus.FAILURE,
            ParallelNode(
                "p", board, ParallelPolicy.atLeast(1), emptyList()
            ).tick()
        )
    }

    @Test
    fun `parallel can run again after finishing`() {
        val a = node("a", NodeStatus.SUCCESS, NodeStatus.FAILURE)
        val parallel = ParallelNode(
            "parallel", board, ParallelPolicy.SUCCESS, listOf(a)
        )
        assertEquals(NodeStatus.SUCCESS, parallel.tick())
        assertEquals(NodeStatus.FAILURE, parallel.tick())
        assertEquals(2, a.ticks)
    }

    // ---- ParallelPolicy table ----

    @Test
    fun `join policy waits for running and otherwise succeeds`() {
        val join = ParallelPolicy.JOIN
        assertEquals(
            NodeStatus.RUNNING,
            join.status(listOf(NodeStatus.SUCCESS, NodeStatus.RUNNING))
        )
        assertEquals(
            NodeStatus.SUCCESS,
            join.status(listOf(NodeStatus.FAILURE, NodeStatus.FAILURE))
        )
        assertEquals(NodeStatus.SUCCESS, join.status(emptyList()))
    }

    @Test
    fun `success policy fails if any child failed`() {
        val policy = ParallelPolicy.SUCCESS
        assertEquals(
            NodeStatus.SUCCESS,
            policy.status(listOf(NodeStatus.SUCCESS, NodeStatus.SUCCESS))
        )
        assertEquals(
            NodeStatus.FAILURE,
            policy.status(listOf(NodeStatus.SUCCESS, NodeStatus.FAILURE))
        )
        assertEquals(
            NodeStatus.RUNNING,
            policy.status(listOf(NodeStatus.FAILURE, NodeStatus.RUNNING))
        )
    }

    @Test
    fun `failure policy fails only when every child failed`() {
        val policy = ParallelPolicy.FAILURE
        assertEquals(
            NodeStatus.FAILURE,
            policy.status(listOf(NodeStatus.FAILURE, NodeStatus.FAILURE))
        )
        assertEquals(
            NodeStatus.SUCCESS,
            policy.status(listOf(NodeStatus.FAILURE, NodeStatus.SUCCESS))
        )
        assertEquals(
            NodeStatus.RUNNING,
            policy.status(listOf(NodeStatus.FAILURE, NodeStatus.RUNNING))
        )
    }

    @Test
    fun `any success policy needs one success`() {
        val policy = ParallelPolicy.ANY_SUCCESS
        assertEquals(
            NodeStatus.SUCCESS,
            policy.status(listOf(NodeStatus.FAILURE, NodeStatus.SUCCESS))
        )
        assertEquals(
            NodeStatus.FAILURE,
            policy.status(listOf(NodeStatus.FAILURE, NodeStatus.FAILURE))
        )
        assertEquals(NodeStatus.FAILURE, policy.status(emptyList()))
    }

    @Test
    fun `at least policy counts successes`() {
        val policy = ParallelPolicy.atLeast(2)
        assertEquals(
            NodeStatus.SUCCESS,
            policy.status(
                listOf(
                    NodeStatus.SUCCESS,
                    NodeStatus.FAILURE,
                    NodeStatus.SUCCESS
                )
            )
        )
        assertEquals(
            NodeStatus.FAILURE,
            policy.status(
                listOf(
                    NodeStatus.SUCCESS,
                    NodeStatus.FAILURE,
                    NodeStatus.FAILURE
                )
            )
        )
        assertEquals(
            NodeStatus.RUNNING,
            policy.status(
                listOf(
                    NodeStatus.SUCCESS,
                    NodeStatus.SUCCESS,
                    NodeStatus.RUNNING
                )
            )
        )
    }

    @Test
    fun `at least rejects zero and negative thresholds`() {
        assertThrows(IllegalArgumentException::class.java) {
            ParallelPolicy.atLeast(0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ParallelPolicy.atLeast(-3)
        }
    }

    @Test
    fun `a custom parallel policy can be used`() {
        val alwaysSuccess = ParallelPolicy { NodeStatus.SUCCESS }
        val child = node("child", NodeStatus.RUNNING)
        val parallel = ParallelNode(
            "parallel", board, alwaysSuccess, listOf(child)
        )
        assertEquals(NodeStatus.SUCCESS, parallel.tick())
    }
}
