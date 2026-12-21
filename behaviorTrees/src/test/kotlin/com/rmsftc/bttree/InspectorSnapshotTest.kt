package com.rmsftc.bttree

import com.rmsftc.bttree.inspect.snapshot
import com.rmsftc.bttree.nodes.ActionNode
import com.rmsftc.bttree.nodes.SequenceNode
import com.rmsftc.utils.blackboard.Blackboard
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.util.function.Supplier

class InspectorSnapshotTest {

    private fun action(name: String, status: NodeStatus): ActionNode =
        ActionNode(name, Blackboard(), null, Supplier { status }, null)

    @Test
    fun `unticked tree snapshots with null statuses and nested children`() {
        val root = SequenceNode(
            "root", Blackboard(),
            listOf(action("first", NodeStatus.SUCCESS), action("second", NodeStatus.RUNNING))
        )
        val snap = root.snapshot()
        assertEquals("root", snap.name)
        assertEquals("SequenceNode", snap.type)
        assertNull(snap.status)
        assertEquals(listOf("first", "second"), snap.children.map { it.name })
        assertEquals(listOf("root", "first", "second"), snap.flatten().map { it.name })
    }

    @Test
    fun `ticked tree shows running path`() {
        val root = SequenceNode(
            "root", Blackboard(),
            listOf(action("first", NodeStatus.SUCCESS), action("second", NodeStatus.RUNNING))
        )
        root.tick()

        val snap = root.snapshot()
        assertEquals(NodeStatus.RUNNING, snap.status)
        assertEquals(NodeStatus.SUCCESS, snap.children[0].status)
        assertEquals(NodeStatus.RUNNING, snap.children[1].status)
        assertEquals(listOf("root", "second"), snap.runningNodes().map { it.name })
    }

    @Test
    fun `snapshot does not tick the tree`() {
        var ticks = 0
        val leaf = ActionNode("leaf", Blackboard(), null, Supplier {
            ticks++
            NodeStatus.RUNNING
        }, null)
        leaf.snapshot()
        leaf.snapshot()
        assertEquals(0, ticks)
    }
}
