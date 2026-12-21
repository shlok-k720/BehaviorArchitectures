package com.rmsftc.cmd1.cmd.forking

import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.ScheduleResult
import com.rmsftc.cmd1.cmd.CommandImpl
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.cmd1.scheduler.Scheduler

/**
 * Schedules [inner] through the scheduler and ends when it ends (WPILib
 * v2's `ProxyCommand`). Unlike a group, the inner command runs as its own
 * scheduled unit, so it can be cancelled independently and its requirements
 * are enforced by the scheduler. If the inner command cannot be scheduled
 * at all, the proxy finishes immediately.
 *
 * Suspension is not supported through a proxy: if this command is
 * suspended, the inner command is cancelled (as if interrupted) and this
 * command finishes when it resumes.
 */
class ProxyCommand(
    private val inner: Command,
    private val scheduler: Scheduler = Scheduler.instance
) : CommandImpl() {
    private var scheduledOk = false

    init {
        // The proxy claims NO requirements: the inner command claims its
        // own when scheduled. Copying them here made scheduling the inner
        // conflict with the proxy itself, interrupting the proxy.
        priority = inner.priority
        interruptionBehavior = inner.interruptionBehavior
        blockedBehavior = inner.blockedBehavior
        conflictBehavior = inner.conflictBehavior
        runsWhenDisabled = inner.runsWhenDisabled
    }

    override fun start() {
        val result = scheduler.schedule(inner)
        scheduledOk =
            result == ScheduleResult.SCHEDULED || result == ScheduleResult.QUEUED
    }

    override fun loop() {}

    override fun isRunning(): Boolean =
        (scheduledOk && scheduler.isScheduled(inner))

    override fun end(endCondition: EndCondition) {
        if (endCondition != EndCondition.NATURALLY && scheduler.isScheduled(inner)) {
            scheduler.cancel(inner)
        }
    }
}
