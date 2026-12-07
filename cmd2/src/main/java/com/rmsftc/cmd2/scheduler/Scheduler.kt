package com.rmsftc.cmd2.scheduler

import com.rmsftc.cmd2.command.Command
import com.rmsftc.cmd2.scheduler.safety.ScheduleResult
import com.rmsftc.cmd2.tokens.Token

interface Scheduler {

    fun schedule(): ScheduleResult

    fun execute()

    fun cancel(command: Command)

    fun cancelAll()

    fun isScheduled(command: Command): Boolean

    fun requiring(token: Token): Command? = null

    // add trigger

    // add event listener

    fun reset() = cancelAll()

    companion object {
        @JvmStatic
        var instance: Scheduler = SchedulerImpl()
    }
}