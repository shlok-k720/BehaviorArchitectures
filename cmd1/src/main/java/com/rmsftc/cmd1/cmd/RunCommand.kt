package com.rmsftc.cmd1.cmd

import com.rmsftc.cmd1.EndCondition

/**
 * Runs [action] on every tick and never finishes on its own (WPILib v2's
 * `RunCommand`). End it by cancelling it, or wrap it in a group/decorator
 * that ends it (for example [CommandImpl.withTimeout] or [CommandImpl.until]).
 */
open class RunCommand(
    private val action: Runnable = Runnable {},
    vararg tokens: Any
) : CommandImpl() {
    init {
        addRequirements(*tokens)
    }

    override fun start() {}

    override fun loop() {
        action.run()
    }

    override fun isRunning(): Boolean = true

    override fun end(endCondition: EndCondition) {}
}
