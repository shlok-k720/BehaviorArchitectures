package com.rmsftc.cmd2.command.group

import com.rmsftc.cmd2.command.Command

abstract class CommandGroup(protected val commands: ArrayList<Command> = arrayListOf()) : Command {
    fun addCommand(command: Command) {
        commands.add(command)
    }

    fun removeCommand(command: Command) {
        commands.remove(command)
    }

    fun clearCommands() {
        commands.clear()
    }

    override fun isGroup() = true
}