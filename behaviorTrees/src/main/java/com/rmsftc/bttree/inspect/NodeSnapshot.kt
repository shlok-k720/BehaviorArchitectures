package com.rmsftc.bttree.inspect

import com.rmsftc.bttree.BehaviorNode
import com.rmsftc.bttree.NodeStatus
import java.util.Collections
import java.util.IdentityHashMap

/**
 * One behavior-tree node at one moment, with its children nested inside.
 * Get one with `root.snapshot()` ([BehaviorNode.snapshot]). Plain copy:
 * reading it never ticks the tree. A node that has never ticked (or was
 * reset) has a null [status].
 *
 * ```kotlin
 * fun show(node: NodeSnapshot, depth: Int = 0) {
 *     println("  ".repeat(depth) + "${node.name}: ${node.status}")
 *     node.children.forEach { show(it, depth + 1) }
 * }
 * show(tree.snapshot())
 * ```
 */
data class NodeSnapshot(
    /** The node's name. */
    val name: String,
    /** Simple class name, e.g. `SequenceNode` or `ActionNode`. */
    val type: String,
    /** Last tick result, or null if the node has not ticked since it was built/reset. */
    val status: NodeStatus?,
    /** Child snapshots, in tree order. Empty for leaf nodes. */
    val children: List<NodeSnapshot>
) {
    /** This node and every descendant, depth-first (parent before children). */
    fun flatten(): List<NodeSnapshot> =
        listOf(this) + children.flatMap { it.flatten() }

    /** Nodes currently RUNNING, depth-first — the tree's active path(s). */
    fun runningNodes(): List<NodeSnapshot> =
        flatten().filter { it.status == NodeStatus.RUNNING }
}

/**
 * Snapshot of this node and its whole subtree. Safe to call from a
 * dashboard thread: it only reads names, statuses, and child lists.
 * A node reachable twice (shared subtree, or a cycle by mistake) is
 * expanded once; later occurrences appear as a leaf marked
 * `<already shown>` instead of recursing forever.
 */
fun BehaviorNode.snapshot(): NodeSnapshot {
    val seen = Collections.newSetFromMap(IdentityHashMap<BehaviorNode, Boolean>())
    fun build(node: BehaviorNode): NodeSnapshot {
        if (!seen.add(node)) {
            return NodeSnapshot(node.name, node.javaClass.simpleName, node.status,
                listOf(NodeSnapshot("<already shown>", node.javaClass.simpleName, node.status, emptyList())))
        }
        return NodeSnapshot(
            node.name,
            node.javaClass.simpleName,
            node.status,
            node.children().map { build(it) }
        )
    }
    return build(this)
}
