package com.rmsftc.cmd1.cmd.selectors

import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.InterruptionBehavior
import com.rmsftc.cmd1.cmd.CommandBase
import com.rmsftc.utils.blackboard.Blackboard
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.cmd1.scheduler.ComposedCommands
import java.util.function.BooleanSupplier

/**
 * Runs the first branch whose condition is true, checked in map order
 * **once, when the command starts** (Ivy's `Branch` — genuinely more
 * useful than a two-way conditional for autonomous mode selection). If no
 * condition is true, it finishes immediately without running anything.
 */
class BranchCommand(
    branches: Map<BooleanSupplier, Command>
) : CommandBase() {
    private val branches: LinkedHashMap<BooleanSupplier, Command> = LinkedHashMap(branches)
    private var chosen: Command? = null
    private var lastRunning: Boolean = true

    init {
        require(branches.isNotEmpty()) { "BranchCommand needs at least one branch" }
        ComposedCommands.markAllComposed(branches.values.toTypedArray(), "BranchCommand")
        val allRequirements = LinkedHashSet<Any>()
        var maxPriority = 0
        var anyCancelSelf = false
        var anySuspendSelf = false
        var allRunWhenDisabled = true
        for (child in branches.values) {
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
        branches.values.forEach { (it as? CommandBase)?.attachBlackboard(board) }
    }

    override fun start() {
        chosen = branches.entries.firstOrNull { it.key.asBoolean }?.value
        lastRunning = if (chosen == null) false else true
    }

    override fun loop() {
        chosen?.let { lastRunning = it.execute() }
    }

    override fun isRunning(): Boolean = lastRunning

    override fun end(endCondition: EndCondition) {
        when (endCondition) {
            EndCondition.INTERRUPTED -> chosen?.invalidate()
            EndCondition.SUSPENDED -> chosen?.suspend()
            EndCondition.NATURALLY -> {}
        }
    }
}
