package com.rmsftc.cmd1.cmd.decorators

import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.Status
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.utils.blackboard.Blackboard
import com.rmsftc.cmd1.scheduler.ComposedCommands
import java.util.function.BooleanSupplier
import java.util.function.IntSupplier

/**
 * Restarts [child] from the beginning every time it finishes. Built by
 * [Command.repeatedly].
 *
 * The plain form repeats until interrupted and never finishes on its own.
 * The bounded forms finish after a set number of cycles, or once
 * [until] is true after a cycle finishes (checked before restarting, so
 * the child always runs at least once). A cycle count from an
 * [IntSupplier] is read once when this command starts; a count of zero or
 * less finishes immediately without running the child.
 */
class RepeatCommand private constructor(
    private val child: Command,
    private val fixedTimes: Int?,
    private val until: BooleanSupplier?,
    private val timesSupplier: IntSupplier?
) : Command() {
    /** Repeats [child] until interrupted. */
    constructor(child: Command) : this(child, null, null, null)

    /** Repeats [child] exactly [times] times. [times] must be > 0. */
    constructor(child: Command, times: Int) :
        this(child, requirePositiveTimes(times), null, null)

    /** Repeats [child] until [until] is true after a cycle finishes. */
    constructor(child: Command, until: BooleanSupplier) :
        this(child, null, until, null)

    /** Repeats [child] the number of times [times] returns when this
     * command starts. */
    constructor(child: Command, times: IntSupplier) :
        this(child, null, null, times)

    private var cyclesDone = 0
    private var resolvedTimes: Int? = null
    private var finished = false

    init {
        ComposedCommands.markComposed(child, "RepeatCommand")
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
        child.attachBlackboard(board)
    }

    override fun start() {
        cyclesDone = 0
        resolvedTimes = timesSupplier?.asInt ?: fixedTimes
        finished = resolvedTimes != null && resolvedTimes!! <= 0
    }

    override fun loop() {
        if (finished) {
            return
        }
        // A finished child's lifecycle has reset, so executing it again on
        // the next tick restarts it from the beginning.
        val status = child.execute()
        if (status.isRunning()) {
            return
        }
        cyclesDone++
        val times = resolvedTimes
        finished = (until?.asBoolean == true) ||
            (times != null && cyclesDone >= times)
    }

    override fun status(): Status = Status.of(!finished)

    override fun end(endCondition: EndCondition) {
        when (endCondition) {
            EndCondition.INTERRUPTED -> child.invalidate()
            // Between cycles the child has not started, so this is a no-op
            // and the next cycle starts fresh on resume.
            EndCondition.SUSPENDED -> child.suspend()
            EndCondition.NATURALLY -> {}
        }
    }

    private companion object {
        fun requirePositiveTimes(times: Int): Int {
            require(times > 0) { "times must be > 0, was $times" }
            return times
        }
    }
}
