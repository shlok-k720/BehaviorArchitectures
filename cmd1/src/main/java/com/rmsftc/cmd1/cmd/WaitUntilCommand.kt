package com.rmsftc.cmd1.cmd

import com.rmsftc.cmd1.EndCondition
import java.util.function.BooleanSupplier

/** Finishes as soon as [condition] becomes true. */
class WaitUntilCommand(private val condition: BooleanSupplier) : CommandBase() {
    override fun start() {}

    override fun loop() {}

    override fun isRunning(): Boolean = (!condition.asBoolean)

    override fun end(endCondition: EndCondition) {}
}
