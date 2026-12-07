package com.rmsftc.cmd2.command

interface Command {
    fun execute(): Boolean
    fun isGroup(): Boolean = false
}