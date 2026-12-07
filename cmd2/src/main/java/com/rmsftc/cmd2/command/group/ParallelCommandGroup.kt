package com.rmsftc.cmd2.command.group

import com.rmsftc.cmd2.command.Command


class ParallelCommandGroup(commands: ArrayList<Command>) : CommandGroup(commands) {
    override fun execute(): Boolean {
        var allFinished = true
        for (command in commands) {
            if (!command.execute()) {
                allFinished = false
            }
        }
        return allFinished
    }
}