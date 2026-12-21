package com.rmsftc.cmd1.cmd

import com.rmsftc.cmd1.EndCondition

/**
 * Runs [onStart] once when it starts and [onEnd] once when it ends, and
 * never finishes on its own (WPILib v2's `StartEndCommand`). The classic use
 * is "spin the flywheel until cancelled": `startEnd({ flywheel.on() },
 * { flywheel.off() }, flywheel)`.
 */
class StartEndCommand(
    private val onStart: Runnable,
    private val onEnd: Runnable,
    vararg tokens: Any
) : CommandImpl() {
    init {
        addRequirements(*tokens)
    }

    override fun start() {
        onStart.run()
    }

    override fun loop() {}

    override fun isRunning(): Boolean = true

    override fun end(endCondition: EndCondition) {
        onEnd.run()
    }
}
