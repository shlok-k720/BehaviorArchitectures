package com.rmsftc.cmd1.cmd.selectors

import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.InterruptionBehavior
import com.rmsftc.cmd1.cmd.CommandImpl
import com.rmsftc.utils.blackboard.Blackboard
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.cmd1.scheduler.ComposedCommands
import java.util.function.Supplier

/**
 * Runs one command from [commands], chosen by [selector] **once, when the
 * command starts**. Throws if the selector returns a key with no command.
 */
class SelectCommand<K>(
    private val commands: Map<K, Command>,
    private val selector: Supplier<K>
) : CommandImpl() {
    private var chosen: Command? = null
    private var lastRunning: Boolean = true

    init {
        require(commands.isNotEmpty()) { "SelectCommand needs at least one command" }
        ComposedCommands.markAllComposed(commands.values.toTypedArray(), "SelectCommand")
        val allRequirements = LinkedHashSet<Any>()
        var maxPriority = 0
        var anyCancelSelf = false
        var anySuspendSelf = false
        var allRunWhenDisabled = true
        for (child in commands.values) {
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
        commands.values.forEach { (it as? CommandImpl)?.attachBlackboard(board) }
    }

    override fun start() {
        val key = selector.get()
        chosen = commands[key]
            ?: throw IllegalStateException("SelectCommand: no command for key '$key'")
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
