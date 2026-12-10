package com.rmsftc.cmd1.cmd.groups

import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.InterruptionBehavior
import com.rmsftc.cmd1.Status
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.utils.blackboard.Blackboard
import com.rmsftc.cmd1.cmd.ICommand
import com.rmsftc.cmd1.scheduler.ComposedCommands

/**
 * Runs its children in order, one at a time. When a child finishes, the
 * next one starts **in the same tick**. Ends when the last child ends.
 *
 * The group holds the union of its children's requirements for its whole
 * duration, so no other command can take a child's token mid-sequence.
 * Its interruption behavior is `CANCEL_SELF` if any child has it.
 */
class SequentialCommandGroup(vararg commands: ICommand) : Command() {
    private val children: List<ICommand> = commands.toList()
    private var currentIndex = 0

    init {
        require(commands.isNotEmpty()) { "SequentialCommandGroup needs at least one command" }
        ComposedCommands.markAllComposed(commands, "SequentialCommandGroup")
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
        currentIndex = 0
    }

    override fun loop() {
        while (currentIndex < children.size) {
            val status = children[currentIndex].execute()
            if (status.isRunning()) {
                break
            }
            currentIndex++
        }
    }

    override fun status(): Status = Status.of(currentIndex < children.size)

    override fun end(endCondition: EndCondition) {
        if (currentIndex >= children.size) {
            return
        }
        when (endCondition) {
            EndCondition.INTERRUPTED -> children[currentIndex].invalidate()
            // currentIndex is kept, so the sequence resumes mid-child.
            EndCondition.SUSPENDED -> children[currentIndex].suspend()
            EndCondition.NATURALLY -> {}
        }
    }
}
