package com.rmsftc.cmd2.subsystem

import com.rmsftc.cmd2.command.Command
import com.rmsftc.cmd2.scheduler.Scheduler
import com.rmsftc.cmd2.token.Token

interface Subsystem: Token {
    override fun getName(): String = javaClass.simpleName

    fun setDefaultCommand(command: Command) {

    }

    fun runningScheduler(): Scheduler = Scheduler.getInstance()

}