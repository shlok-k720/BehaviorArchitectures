package com.rmsftc.cmd1.cmd.decorators

import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.InterruptionBehavior
import com.rmsftc.cmd1.Status
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.cmd1.cmd.ICommand
import com.rmsftc.cmd1.scheduler.ComposedCommands
import com.rmsftc.utils.blackboard.Blackboard
import java.util.function.BooleanSupplier

/**
 * Runs [command], checks [successCondition] when it finishes, and if it
 * failed runs [retryCommand] again, up to [maxRetries] extra attempts
 * (Marrow's / SolversLib's `RetryCommand`). Total attempts are
 * `1 + maxRetries`; running out of retries finishes normally, it does not
 * throw or interrupt. Built by [Command.retryUntil] and
 * [Command.retryWith].
 *
 * The two-argument form retries the same command instance. Either way the
 * children are consumed by this composition and cannot be scheduled on
 * their own afterwards.
 */
class RetryCommand(
    private val command: ICommand,
    private val retryCommand: ICommand,
    private val successCondition: BooleanSupplier,
    private val maxRetries: Int
) : Command() {
    /** Retries [command] itself when it fails. */
    constructor(
        command: ICommand,
        successCondition: BooleanSupplier,
        maxRetries: Int
    ) : this(command, command, successCondition, maxRetries)

    private var current: ICommand = command
    private var currentRunning = false
    private var attemptsDone = 0
    private var finished = false

    init {
        require(maxRetries >= 0) { "maxRetries must be >= 0, was $maxRetries" }
        ComposedCommands.markComposed(command, "RetryCommand")
        if (retryCommand !== command) {
            ComposedCommands.markComposed(retryCommand, "RetryCommand")
        }
        val allRequirements = LinkedHashSet<Any>()
        allRequirements.addAll(command.requirements)
        allRequirements.addAll(retryCommand.requirements)
        addRequirements(*allRequirements.toTypedArray())
        priority = maxOf(command.priority, retryCommand.priority)
        interruptionBehavior = when {
            command.interruptionBehavior == InterruptionBehavior.CANCEL_SELF ||
                retryCommand.interruptionBehavior == InterruptionBehavior.CANCEL_SELF ->
                InterruptionBehavior.CANCEL_SELF
            command.interruptionBehavior == InterruptionBehavior.SUSPEND_SELF ||
                retryCommand.interruptionBehavior == InterruptionBehavior.SUSPEND_SELF ->
                InterruptionBehavior.SUSPEND_SELF
            else -> InterruptionBehavior.CANCEL_INCOMING
        }
        blockedBehavior = command.blockedBehavior
        conflictBehavior = command.conflictBehavior
        runsWhenDisabled = command.runsWhenDisabled && retryCommand.runsWhenDisabled
    }

    /** Passes the scheduler's board down to both children, so they share it. */
    override fun attachBlackboard(board: Blackboard) {
        super.attachBlackboard(board)
        (command as? Command)?.attachBlackboard(board)
        if (retryCommand !== command) {
            (retryCommand as? Command)?.attachBlackboard(board)
        }
    }

    override fun start() {
        current = command
        currentRunning = false
        attemptsDone = 0
        finished = false
    }

    override fun loop() {
        if (finished) {
            return
        }
        val status = current.execute()
        if (status.isRunning()) {
            currentRunning = true
            return
        }
        // The attempt finished (its end() already ran inside execute()).
        currentRunning = false
        attemptsDone++
        finished = successCondition.asBoolean || attemptsDone > maxRetries
        if (!finished) {
            // The retry starts on the next tick.
            current = retryCommand
        }
    }

    override fun status(): Status = Status.of(!finished)

    override fun end(endCondition: EndCondition) {
        // Only abort the current child if it is mid-attempt. Forwarding to a
        // child that already finished would end it twice.
        if (!currentRunning) {
            return
        }
        when (endCondition) {
            EndCondition.INTERRUPTED -> {
                current.invalidate()
                currentRunning = false
            }
            // Keep currentRunning set: on resume the same attempt continues.
            EndCondition.SUSPENDED -> current.suspend()
            EndCondition.NATURALLY -> {}
        }
    }
}
