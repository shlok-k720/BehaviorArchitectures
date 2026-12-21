package com.rmsftc.cmd1.cmd.selectors

import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.InterruptionBehavior
import com.rmsftc.cmd1.cmd.CommandBase
import com.rmsftc.utils.blackboard.Blackboard
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.cmd1.scheduler.ComposedCommands
import java.util.function.BooleanSupplier

/**
 * Runs [onTrue] or [onFalse], chosen **once, when the command starts**.
 * A later change of [condition] does not switch branches mid-run — use
 * [CommandBase.until]/[CommandBase.onlyWhile] or a [BranchCommand] for that.
 */
class ConditionalCommand(
    private val onTrue: Command,
    private val onFalse: Command,
    private val condition: BooleanSupplier
) : CommandBase() {
    private var chosen: Command? = null
    private var lastRunning: Boolean = true

    init {
        ComposedCommands.markAllComposed(arrayOf(onTrue, onFalse), "ConditionalCommand")
        val allRequirements = onTrue.requirements + onFalse.requirements
        addRequirements(*allRequirements.toTypedArray())
        priority = maxOf(onTrue.priority, onFalse.priority)
        interruptionBehavior = when {
            onTrue.interruptionBehavior == InterruptionBehavior.CANCEL_SELF ||
                onFalse.interruptionBehavior == InterruptionBehavior.CANCEL_SELF ->
                InterruptionBehavior.CANCEL_SELF
            onTrue.interruptionBehavior == InterruptionBehavior.SUSPEND_SELF ||
                onFalse.interruptionBehavior == InterruptionBehavior.SUSPEND_SELF ->
                InterruptionBehavior.SUSPEND_SELF
            else -> InterruptionBehavior.CANCEL_INCOMING
        }
        runsWhenDisabled = onTrue.runsWhenDisabled && onFalse.runsWhenDisabled
    }

    /** Passes the scheduler's board down to the children, so they share it. */
    override fun attachBlackboard(board: Blackboard) {
        super.attachBlackboard(board)
        listOf(onTrue, onFalse).forEach { (it as? CommandBase)?.attachBlackboard(board) }
    }

    override fun start() {
        chosen = if (condition.asBoolean) onTrue else onFalse
        lastRunning = true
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
