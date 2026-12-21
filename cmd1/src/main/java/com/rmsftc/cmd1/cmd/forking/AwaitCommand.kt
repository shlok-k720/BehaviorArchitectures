package com.rmsftc.cmd1.cmd.forking

import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.ScheduleResult
import com.rmsftc.cmd1.cmd.CommandBase
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.cmd1.scheduler.Scheduler

/**
 * Schedules [inner] through the scheduler and finishes when it is no
 * longer scheduled (NextFTC's `await`). Built by
 * [com.rmsftc.cmd1.cmd.Commands.await].
 *
 * Unlike [ProxyCommand], this command claims none of [inner]'s
 * requirements, and interrupting this command does **not** cancel
 * [inner] — it keeps running on the scheduler. If [inner] cannot be
 * scheduled at all, this command finishes immediately.
 */
class AwaitCommand(
    private val inner: Command,
    private val scheduler: Scheduler = Scheduler.instance
) : CommandBase() {
    private var scheduledOk = false

    override fun start() {
        val result = scheduler.schedule(inner)
        scheduledOk = result == ScheduleResult.SCHEDULED ||
            result == ScheduleResult.QUEUED ||
            result == ScheduleResult.ALREADY_RUNNING
    }

    override fun loop() {}

    override fun isRunning(): Boolean =
        (scheduledOk && scheduler.isScheduled(inner))

    override fun end(endCondition: EndCondition) {
        // Deliberately does not cancel inner, even when interrupted.
    }
}
