package com.rmsftc.cmd1.cmd.forking

import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.cmd.CommandBase
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.cmd1.scheduler.Scheduler

/**
 * Fire-and-forget: schedules [command] and finishes immediately (WPILib
 * v2's `ScheduleCommand`). The scheduled command keeps running on its own
 * after this one is gone — unlike [ProxyCommand], which stays alive until
 * the inner command ends.
 */
class ScheduleCommand(
    private val command: Command,
    private val scheduler: Scheduler = Scheduler.instance
) : CommandBase() {
    override fun start() {
        scheduler.schedule(command)
    }

    override fun loop() {}

    override fun isRunning(): Boolean = false

    override fun end(endCondition: EndCondition) {}
}
