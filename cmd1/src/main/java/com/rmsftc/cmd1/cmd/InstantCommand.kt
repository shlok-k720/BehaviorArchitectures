package com.rmsftc.cmd1.cmd

import com.rmsftc.cmd1.EndCondition

/**
 * Runs [action] once on start and finishes immediately (WPILib v2's
 * `InstantCommand`). This is what [Commands.runOnce] and [Commands.none]
 * build on.
 */
open class InstantCommand(
    private val action: Runnable = Runnable {},
    vararg tokens: Any
) : CommandBase() {
    init {
        addRequirements(*tokens)
    }

    override fun start() {
        action.run()
    }

    override fun loop() {}

    override fun isRunning(): Boolean = false

    override fun end(endCondition: EndCondition) {}
}
