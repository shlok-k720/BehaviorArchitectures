package com.rmsftc.cmd1.cmd.groups

import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.InterruptionBehavior
import com.rmsftc.cmd1.Status
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.utils.blackboard.Blackboard
import com.rmsftc.cmd1.cmd.ICommand
import com.rmsftc.cmd1.scheduler.ComposedCommands

/**
 * Runs all its children at the same time, one tick each per loop. Ends when
 * the **last** child ends.
 *
 * Two children may not require the same token (the constructor throws);
 * they would fight over one mechanism for the group's whole duration.
 */
class ParallelCommandGroup(vararg commands: ICommand) : Command() {
    private val children: List<ICommand> = commands.toList()
    private val finished = BooleanArray(commands.size)

    init {
        require(commands.isNotEmpty()) { "ParallelCommandGroup needs at least one command" }
        ComposedCommands.markAllComposed(commands, "ParallelCommandGroup")
        val seen = HashMap<Any, ICommand>()
        for (child in commands) {
            for (requirement in child.requirements) {
                val previous = seen.putIfAbsent(requirement, child)
                if (previous != null) {
                    throw IllegalArgumentException(
                        "ParallelCommandGroup: '${previous.name}' and '${child.name}' " +
                            "both require '$requirement'"
                    )
                }
            }
        }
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
        children.forEach { (it as? Command)?.attachBlackboard(board) }
    }

    override fun start() {
        finished.fill(false)
    }

    override fun loop() {
        for (i in children.indices) {
            if (!finished[i]) {
                val status = children[i].execute()
                if (!status.isRunning()) {
                    finished[i] = true
                }
            }
        }
    }

    override fun status(): Status = Status.of(finished.any { !it })

    override fun end(endCondition: EndCondition) {
        for (i in children.indices) {
            if (!finished[i]) {
                when (endCondition) {
                    EndCondition.INTERRUPTED -> children[i].invalidate()
                    EndCondition.SUSPENDED -> children[i].suspend()
                    EndCondition.NATURALLY -> {}
                }
            }
        }
    }
}
