package com.rmsftc.cmd1.cmd.groups

import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.InterruptionBehavior
import com.rmsftc.cmd1.cmd.CommandImpl
import com.rmsftc.utils.blackboard.Blackboard
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.cmd1.scheduler.ComposedCommands

/**
 * Runs all its children at the same time. Ends when the **first** child
 * ends; the losers are interrupted (`end(INTERRUPTED)`). This is what
 * [CommandImpl.withTimeout], [CommandImpl.until] and [CommandImpl.onlyWhile] build on.
 */
class ParallelRaceGroup(vararg commands: Command) : CommandImpl() {
    private val children: List<Command> = commands.toList()
    private val finished = BooleanArray(commands.size)

    init {
        require(commands.isNotEmpty()) { "ParallelRaceGroup needs at least one command" }
        ComposedCommands.markAllComposed(commands, "ParallelRaceGroup")
        val allRequirements = LinkedHashSet<Any>()
        var maxPriority = 0
        var anyCancelSelf = false
        var anySuspendSelf = false
        var allRunWhenDisabled = true
        for (child in commands) {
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
        children.forEach { (it as? CommandImpl)?.attachBlackboard(board) }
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

    override fun isRunning(): Boolean = (finished.none { it })

    override fun end(endCondition: EndCondition) {
        // However the race ends, every child that is still running is
        // interrupted — the losers on a natural finish, all of them on a
        // cancel.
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
