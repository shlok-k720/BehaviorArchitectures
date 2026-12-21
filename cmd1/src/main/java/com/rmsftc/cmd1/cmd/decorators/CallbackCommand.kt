package com.rmsftc.cmd1.cmd.decorators

import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.cmd.CommandBase
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.cmd1.scheduler.ComposedCommands
import com.rmsftc.cmd1.scheduler.Scheduler
import com.rmsftc.utils.blackboard.Blackboard
import java.util.function.BooleanSupplier

/**
 * Runs [wrapped] and, while it runs, polls one-shot callbacks registered
 * with [when]: each callback fires at most once, on the first tick its
 * condition is true (SolversLib's `CallbackCommand`). Built by
 * [CommandBase.when].
 *
 * Unlike SolversLib, the wrapped command is driven inline by this command
 * instead of being scheduled separately: this command holds the wrapped
 * command's requirements and behaviors, and interrupting this command
 * interrupts the wrapped command. A command registered with
 * [when] is scheduled on [scheduler] when its condition fires, so it runs
 * as its own scheduled unit and must not already be composed elsewhere.
 */
class CallbackCommand(
    private val wrapped: Command,
    private val scheduler: Scheduler = Scheduler.instance
) : CommandBase() {
    private class Callback(
        val condition: BooleanSupplier,
        val action: Runnable
    ) {
        var fired = false
    }

    private val callbacks = ArrayList<Callback>()
    private var wrappedRunning: Boolean = true

    init {
        ComposedCommands.markComposed(wrapped, "CallbackCommand")
        addRequirements(*wrapped.requirements.toTypedArray())
        priority = wrapped.priority
        interruptionBehavior = wrapped.interruptionBehavior
        blockedBehavior = wrapped.blockedBehavior
        conflictBehavior = wrapped.conflictBehavior
        runsWhenDisabled = wrapped.runsWhenDisabled
        name = wrapped.name
    }

    /** Runs [action] once, on the first tick [condition] is true while the
     * wrapped command is running. Returns this command for chaining. */
    override fun `when`(condition: BooleanSupplier, action: Runnable): CallbackCommand {
        callbacks.add(Callback(condition, action))
        return this
    }

    /** Schedules [command] once, on the first tick [condition] is true
     * while the wrapped command is running. Returns this command for
     * chaining. */
    override fun `when`(condition: BooleanSupplier, command: Command): CallbackCommand =
        `when`(condition, Runnable { scheduler.schedule(command) })

    /** Passes the scheduler's board down to the wrapped command, so it shares it. */
    override fun attachBlackboard(board: Blackboard) {
        super.attachBlackboard(board)
        (wrapped as? CommandBase)?.attachBlackboard(board)
    }

    override fun start() {
        wrappedRunning = true
        callbacks.forEach { it.fired = false }
    }

    override fun loop() {
        wrappedRunning = wrapped.execute()
        for (callback in callbacks) {
            if (!callback.fired && callback.condition.asBoolean) {
                callback.fired = true
                callback.action.run()
            }
        }
    }

    override fun isRunning(): Boolean = wrappedRunning

    override fun end(endCondition: EndCondition) {
        when (endCondition) {
            EndCondition.INTERRUPTED -> wrapped.invalidate()
            EndCondition.SUSPENDED -> wrapped.suspend()
            EndCondition.NATURALLY -> {}
        }
    }
}
