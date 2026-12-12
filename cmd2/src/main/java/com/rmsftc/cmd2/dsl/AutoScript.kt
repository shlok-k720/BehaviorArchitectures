package com.rmsftc.cmd2.dsl

import com.rmsftc.cmd2.command.Command
import com.rmsftc.cmd2.command.CommandBase

/** Kotlin receiver-lambda form of [AutoScript]. */
fun autoScript(block: AutoScript.() -> Unit): com.rmsftc.cmd2.frp.Stream<Boolean> =
    AutoScript.script { it.block() }

/** Adds a step; streams are commands, so both work here. */
operator fun AutoScript.plusAssign(command: Command) {
    step(command)
}
