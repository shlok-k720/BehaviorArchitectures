package com.rmsftc.cmd1.cmd.decorators

import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.Status
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.utils.blackboard.Blackboard
import com.rmsftc.cmd1.cmd.ICommand
import com.rmsftc.cmd1.scheduler.ComposedCommands

/**
 * The decorator base (WPILib v2's `WrapperCommand`): runs another command
 * and adds behavior around it. The wrapped command is driven through its
 * own [ICommand.execute], so its lifecycle stays correct; the wrapper's
 * [start]/[loop]/[status]/[end] just delegate (they are never reached
 * through the wrapper's own [execute]).
 *
 * The wrapped command's requirements, priority, interruption behavior,
 * disabled behavior and name are copied at construction time.
 */
abstract class WrapperCommand(protected val wrapped: ICommand) : Command() {
    init {
        ComposedCommands.markComposed(wrapped, "WrapperCommand")
        addRequirements(*wrapped.requirements.toTypedArray())
        priority = wrapped.priority
        interruptionBehavior = wrapped.interruptionBehavior
        blockedBehavior = wrapped.blockedBehavior
        conflictBehavior = wrapped.conflictBehavior
        runsWhenDisabled = wrapped.runsWhenDisabled
        name = wrapped.name
    }

    /** Passes the scheduler's board down to the wrapped command, so it shares it. */
    override fun attachBlackboard(board: Blackboard) {
        super.attachBlackboard(board)
        (wrapped as? Command)?.attachBlackboard(board)
    }

    /** Drives the wrapped command directly, so its own lifecycle applies. */
    override fun execute(): Status = wrapped.execute()

    /** Aborts the wrapped command (a no-op if it never started). */
    override fun invalidate() {
        wrapped.invalidate()
    }

    /** Suspends the wrapped command; resuming executes it again without
     * restarting it. */
    override fun suspend() {
        wrapped.suspend()
    }

    override fun start() {
        (wrapped as? Command)?.start()
    }

    override fun loop() {
        (wrapped as? Command)?.loop()
    }

    override fun status(): Status =
        (wrapped as? Command)?.status() ?: Status.FINISHED

    override fun end(endCondition: EndCondition) {
        (wrapped as? Command)?.end(endCondition)
    }
}
