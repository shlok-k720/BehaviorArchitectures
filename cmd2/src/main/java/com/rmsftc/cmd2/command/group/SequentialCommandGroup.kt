package com.rmsftc.cmd2.command.group

import com.rmsftc.cmd2.command.Command

class SequentialCommandGroup(commands: ArrayList<Command>) : CommandGroup(commands) {
    private var idx = 0
    override fun execute(): Boolean {
        if (commands[idx].execute()) {
            idx++
        }
        return true
    }
}