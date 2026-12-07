package com.rmsftc.cmd2.command

class InstantCommand(private val runnable: Runnable) : Command {
    override fun execute(): Boolean {
        runnable.run()
        return true
    }
}