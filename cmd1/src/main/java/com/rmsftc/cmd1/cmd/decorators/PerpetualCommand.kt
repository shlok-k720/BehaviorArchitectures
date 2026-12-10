package com.rmsftc.cmd1.cmd.decorators

import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.Status
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.cmd1.cmd.ICommand
import com.rmsftc.cmd1.scheduler.ComposedCommands
import com.rmsftc.utils.blackboard.Blackboard

/**
 * Runs [child] and never finishes, even after [child] would have finished
 * on its own (SolversLib's `PerpetualCommand`). Built by
 * [Command.perpetually]. Use it when a command's `loop()` should keep
 * running until something else cancels it, ignoring its finish condition.
 *
 * The child is started once and its `loop()` is called every tick, past
 * the point where it would have finished; it is never re-started and its
 * `end()` runs only when this command is interrupted. (Driving it through
 * `execute()` instead would restart it, because cmd1's lifecycle resets a
 * finished command.) A plain [ICommand] child that is not a [Command] is
 * driven through its `execute()` and the result is ignored.
 */
class PerpetualCommand(private val child: ICommand) : Command() {
    private var childStarted = false
    private var childSuspended = false

    init {
        ComposedCommands.markComposed(child, "PerpetualCommand")
        addRequirements(*child.requirements.toTypedArray())
        priority = child.priority
        interruptionBehavior = child.interruptionBehavior
        blockedBehavior = child.blockedBehavior
        conflictBehavior = child.conflictBehavior
        runsWhenDisabled = child.runsWhenDisabled
    }

    /** Passes the scheduler's board down to the child, so it shares it. */
    override fun attachBlackboard(board: Blackboard) {
        super.attachBlackboard(board)
        (child as? Command)?.attachBlackboard(board)
    }

    /** Drives the child directly; this command's own lifecycle is bypassed
     * so the child is never restarted after finishing. */
    override fun execute(): Status {
        childSuspended = false
        val command = child as? Command
        if (command != null) {
            if (!childStarted) {
                command.start()
                childStarted = true
            }
            command.loop()
        } else {
            child.execute()
        }
        return Status.RUNNING
    }

    /** Suspends the child; resuming keeps calling its `loop()` without
     * starting it again. */
    override fun suspend() {
        if (childStarted && !childSuspended) {
            childSuspended = true
            val command = child as? Command
            if (command != null) {
                command.end(EndCondition.SUSPENDED)
            } else {
                child.suspend()
            }
        }
    }

    /** Aborts the child (a no-op if it never started). */
    override fun invalidate() {
        if (!childStarted) {
            (child as? Command) ?: child.invalidate()
            return
        }
        childStarted = false
        childSuspended = false
        val command = child as? Command
        if (command != null) {
            command.end(EndCondition.INTERRUPTED)
        } else {
            child.invalidate()
        }
    }

    override fun start() {}

    override fun loop() {}

    override fun status(): Status = Status.RUNNING

    override fun end(endCondition: EndCondition) {}
}
