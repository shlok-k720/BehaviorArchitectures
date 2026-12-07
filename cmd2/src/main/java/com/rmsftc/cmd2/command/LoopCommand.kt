package com.rmsftc.cmd2.command

class LoopCommand(private val runnable: Runnable) : Command {
    override fun execute(): Boolean {
        runnable.run()
        return true
    }
}