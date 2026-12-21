package com.rmsftc.cmd1.cmd.selectors

import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.cmd.CommandImpl
import com.rmsftc.utils.blackboard.Blackboard
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.cmd1.scheduler.ComposedCommands
import java.util.function.Supplier

/**
 * Builds the real command lazily, when it starts, instead of when it is
 * constructed (WPILib v2's `DeferredCommand`, Ivy's `Lazy` — fixed: the
 * requirements must be declared **up front** in the constructor, and the
 * built command is rejected at start time if it needs more than declared,
 * so a deferred command can never run with no requirements).
 */
class DeferredCommand(
    private val supplier: Supplier<Command>,
    vararg tokens: Any
) : CommandImpl() {
    private var inner: Command? = null
    private var lastRunning: Boolean = true

    init {
        addRequirements(*tokens)
    }

    /** Passes the scheduler's board down to the built inner command, when there is one yet. */
    override fun attachBlackboard(board: Blackboard) {
        super.attachBlackboard(board)
        (inner as? CommandImpl)?.attachBlackboard(board)
    }

    override fun start() {
        val built = supplier.get()
        val undeclared = built.requirements - requirements
        if (undeclared.isNotEmpty()) {
            throw IllegalStateException(
                "DeferredCommand: deferred command '${built.name}' requires tokens " +
                    "not declared up front: $undeclared"
            )
        }
        ComposedCommands.markComposed(built, "DeferredCommand")
        (built as? CommandImpl)?.attachBlackboard(blackboard())
        inner = built
        lastRunning = true
    }

    override fun loop() {
        inner?.let { lastRunning = it.execute() }
    }

    override fun isRunning(): Boolean = lastRunning

    override fun end(endCondition: EndCondition) {
        when (endCondition) {
            EndCondition.INTERRUPTED -> inner?.invalidate()
            EndCondition.SUSPENDED -> inner?.suspend()
            EndCondition.NATURALLY -> {}
        }
    }
}
