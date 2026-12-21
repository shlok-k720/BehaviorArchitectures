package com.rmsftc.cmd1.cmd.groups

import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.InterruptionBehavior
import com.rmsftc.cmd1.cmd.CommandBase
import com.rmsftc.utils.blackboard.Blackboard
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.cmd1.scheduler.ComposedCommands

/**
 * Runs [deadline] alongside [others]. Ends only when the **deadline**
 * finishes; the others are interrupted even on a natural finish (they were
 * only ever running "until the deadline").
 */
class ParallelDeadlineGroup(
    private val deadline: Command,
    vararg others: Command
) : CommandBase() {
    private val children: List<Command> = listOf(deadline) + others.toList()
    private val finished = BooleanArray(children.size)

    init {
        ComposedCommands.markAllComposed(children.toTypedArray(), "ParallelDeadlineGroup")
        val allRequirements = LinkedHashSet<Any>()
        var maxPriority = 0
        var anyCancelSelf = false
        var anySuspendSelf = false
        var allRunWhenDisabled = true
        for (child in children) {
            allRequirements.addAll(child.requirements)
            maxPriority = maxOf(maxPriority, child.priority)
            if (child.interruptionBehavior == InterruptionBehavior.CANCEL_SELF) {
                anyCancelSelf = true
            }
            if (child.interruptionBehavior == InterruptionBehavior.SUSPEND_SELF) {
                anySuspendSelf = true
            }
            if (!child.runsWhenDisabled) {
                allRunWhenDisabled = false
            }
        }
        addRequirements(*allRequirements.toTypedArray())
        priority = maxPriority
        interruptionBehavior = when {
            anyCancelSelf -> InterruptionBehavior.CANCEL_SELF
            anySuspendSelf -> InterruptionBehavior.SUSPEND_SELF
            else -> InterruptionBehavior.CANCEL_INCOMING
        }
        runsWhenDisabled = allRunWhenDisabled
    }

    /** Passes the scheduler's board down to the children, so they share it. */
    override fun attachBlackboard(board: Blackboard) {
        super.attachBlackboard(board)
        children.forEach { (it as? CommandBase)?.attachBlackboard(board) }
    }

    override fun start() {
        finished.fill(false)
    }

    override fun loop() {
        for (i in children.indices) {
            if (!finished[i]) {
                val running = children[i].execute()
                if (!running) {
                    finished[i] = true
                }
            }
        }
    }

    override fun isRunning(): Boolean = (!finished[0])

    override fun end(endCondition: EndCondition) {
        for (i in children.indices) {
            if (!finished[i]) {
                if (endCondition == EndCondition.SUSPENDED) {
                    children[i].suspend()
                } else {
                    children[i].invalidate()
                }
            }
        }
    }
}
