package com.rmsftc.cmd1.cmd.decorators

import com.rmsftc.cmd1.ConflictBehavior
import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.InterruptionBehavior
import com.rmsftc.cmd1.cmd.CommandBase
import com.rmsftc.cmd1.cmd.Command
import java.util.function.Consumer

/**
 * Runs [handler] after the wrapped command ends, with the reason it ended.
 * Built by [CommandBase.finallyDo] and [CommandBase.handleInterrupt].
 */
class FinallyDoCommand(
    wrapped: Command,
    private val handler: Consumer<EndCondition>
) : WrapperCommand(wrapped) {
    private var hookRan = false

    override fun execute(): Boolean {
        val running = wrapped.execute()
        if (!running && !hookRan) {
            hookRan = true
            handler.accept(EndCondition.NATURALLY)
        }
        return running
    }

    override fun invalidate() {
        if (!hookRan) {
            hookRan = true
            handler.accept(EndCondition.INTERRUPTED)
        }
        super.invalidate()
    }
}

/** Overrides the wrapped command's interruption behavior. */
class InterruptBehaviorCommand(
    wrapped: Command,
    behavior: InterruptionBehavior
) : WrapperCommand(wrapped) {
    init {
        interruptionBehavior = behavior
    }
}

/** Overrides whether the wrapped command may run while the OpMode is inactive. */
class RunsWhenDisabledCommand(
    wrapped: Command,
    ignore: Boolean
) : WrapperCommand(wrapped) {
    init {
        runsWhenDisabled = ignore
    }
}

/** Overrides the wrapped command's name. */
class NamedCommand(
    wrapped: Command,
    newName: String
) : WrapperCommand(wrapped) {
    init {
        name = newName
    }
}

/** Overrides what happens when the wrapped command needs a token held by a
 * running command at the same priority. */
class ConflictBehaviorCommand(
    wrapped: Command,
    behavior: ConflictBehavior
) : WrapperCommand(wrapped) {
    init {
        conflictBehavior = behavior
    }
}
