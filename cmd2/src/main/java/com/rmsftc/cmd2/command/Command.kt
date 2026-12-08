package com.rmsftc.cmd2.command


interface Command {
    fun name(): String

    fun initialize()

    fun execute()

    fun isFinished()

    fun end()

    fun invalidate() = end()

}