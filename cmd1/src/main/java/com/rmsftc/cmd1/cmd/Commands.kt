package com.rmsftc.cmd1.cmd

import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.cmd.forking.AwaitCommand
import com.rmsftc.cmd1.cmd.forking.ProxyCommand
import com.rmsftc.cmd1.cmd.groups.ParallelCommandGroup
import com.rmsftc.cmd1.cmd.groups.ParallelDeadlineGroup
import com.rmsftc.cmd1.cmd.groups.ParallelRaceGroup
import com.rmsftc.cmd1.cmd.groups.SequentialCommandGroup
import com.rmsftc.cmd1.cmd.selectors.BranchCommand
import com.rmsftc.cmd1.cmd.selectors.ConditionalCommand
import com.rmsftc.cmd1.cmd.selectors.DeferredCommand
import com.rmsftc.cmd1.cmd.selectors.MatchCommand
import com.rmsftc.cmd1.cmd.selectors.SelectCommand
import com.rmsftc.cmd1.scheduler.Scheduler
import java.util.EnumMap
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import java.util.function.Supplier

/**
 * Static factories for building commands from lambdas (WPILib v2's
 * `Commands`). These are the usual way to make commands; subclass [CommandImpl]
 * only when a factory cannot express what you need.
 *
 * Every factory that takes tokens declares them as the returned
 * command's requirements, so the scheduler enforces them.
 */
object Commands {
    /** A command that finishes immediately and does nothing. */
    @JvmStatic
    fun none(): CommandImpl = InstantCommand()

    /** A command that does nothing and never finishes, holding [requirements]. */
    @JvmStatic
    fun idle(vararg tokens: Any): CommandImpl =
        RunCommand(Runnable {}, *tokens)

    /** Runs [action] once, then finishes. */
    @JvmStatic
    fun runOnce(action: Runnable, vararg tokens: Any): CommandImpl =
        InstantCommand(action, *tokens)

    /** Runs [action] on every tick, forever. */
    @JvmStatic
    fun run(action: Runnable, vararg tokens: Any): CommandImpl =
        RunCommand(action, *tokens)

    /** Runs [start] once on start and [end] once on end, never finishing alone. */
    @JvmStatic
    fun startEnd(start: Runnable, end: Runnable, vararg tokens: Any): CommandImpl =
        StartEndCommand(start, end, *tokens)

    /** Runs [run] on every tick and [end] once on end, never finishing alone. */
    @JvmStatic
    fun runEnd(run: Runnable, end: Runnable, vararg tokens: Any): CommandImpl =
        FunctionalCommand(
            onLoop = run,
            statusSupplier = Supplier { true },
            onEnd = Consumer { _: EndCondition -> end.run() },
            tokens = tokens
        )

    /** Runs [start] once on start, then [run] on every tick, never finishing alone. */
    @JvmStatic
    fun startRun(start: Runnable, run: Runnable, vararg tokens: Any): CommandImpl =
        FunctionalCommand(
            onStart = start,
            onLoop = run,
            statusSupplier = Supplier { true },
            tokens = tokens
        )

    /** Prints [message] once, then finishes. */
    @JvmStatic
    fun print(message: String): CommandImpl = PrintCommand(message)

    /** Finishes after [millis] milliseconds. */
    @JvmStatic
    fun waitMs(millis: Long): CommandImpl = WaitCommand(millis)

    /** Finishes as soon as [condition] becomes true. */
    @JvmStatic
    fun waitUntil(condition: BooleanSupplier): CommandImpl = WaitUntilCommand(condition)

    /**
     * A command that never finishes on its own and holds no requirements;
     * [callback] runs when it ends. Since it never finishes naturally, in
     * practice that means when it is interrupted or cancelled (Ivy's
     * `onInterrupt`).
     */
    @JvmStatic
    fun onInterrupt(callback: Runnable): CommandImpl =
        FunctionalCommand(
            statusSupplier = Supplier { true },
            onEnd = Consumer { _: EndCondition -> callback.run() }
        )

    /**
     * Schedules [command] on the default scheduler and finishes when it is
     * no longer scheduled. Claims none of [command]'s requirements, and
     * interrupting the returned command does not cancel [command].
     */
    @JvmStatic
    fun await(command: Command): CommandImpl = AwaitCommand(command)

    /** Like [await], but on [scheduler] instead of the default scheduler. */
    @JvmStatic
    fun await(command: Command, scheduler: Scheduler): CommandImpl =
        AwaitCommand(command, scheduler)

    /** Runs [onTrue] or [onFalse], chosen once at start. */
    @JvmStatic
    fun either(onTrue: Command, onFalse: Command, selector: BooleanSupplier): CommandImpl =
        ConditionalCommand(onTrue, onFalse, selector)

    /** Runs the command mapped to the key [selector] returns, chosen once at start. */
    @JvmStatic
    fun <K> select(commands: Map<K, Command>, selector: Supplier<K>): CommandImpl =
        SelectCommand(commands, selector)

    /** Runs the first branch whose condition is true, checked in map order once at start. */
    @JvmStatic
    fun branch(branches: Map<BooleanSupplier, Command>): CommandImpl =
        BranchCommand(branches)

    /** Runs the command mapped to the enum value [selector] returns, chosen once at start. */
    @JvmStatic
    fun <T : Enum<T>> match(commands: EnumMap<T, Command>, selector: Supplier<T>): CommandImpl =
        MatchCommand(commands, selector)

    /** Runs the command mapped to the enum value [selector] returns, chosen once at start. */
    @JvmStatic
    fun <T : Enum<T>> match(
        keyType: Class<T>,
        commands: Map<T, Command>,
        selector: Supplier<T>
    ): CommandImpl {
        val enumMap = EnumMap<T, Command>(keyType)
        enumMap.putAll(commands)
        return MatchCommand(enumMap, selector)
    }

    /**
     * Builds the command lazily at start time. The requirements must be
     * declared up front; the built command is rejected if it needs more.
     */
    @JvmStatic
    fun defer(supplier: Supplier<Command>, vararg tokens: Any): CommandImpl =
        DeferredCommand(supplier, *tokens)

    /** Like [defer], but the built command is scheduled through the scheduler. */
    @JvmStatic
    fun deferredProxy(supplier: Supplier<Command>, vararg tokens: Any): CommandImpl =
        ProxyCommand(DeferredCommand(supplier, *tokens))

    /** Runs [commands] in order, one at a time. */
    @JvmStatic
    fun sequence(vararg commands: Command): CommandImpl = SequentialCommandGroup(*commands)

    /** Runs [commands] in order, then starts over, until interrupted. */
    @JvmStatic
    fun repeatingSequence(vararg commands: Command): CommandImpl =
        SequentialCommandGroup(*commands).repeatedly()

    /** Runs [commands] at the same time; finishes when all finish. */
    @JvmStatic
    fun parallel(vararg commands: Command): CommandImpl = ParallelCommandGroup(*commands)

    /** Runs [commands] at the same time; finishes when the first finishes. */
    @JvmStatic
    fun race(vararg commands: Command): CommandImpl = ParallelRaceGroup(*commands)

    /** Runs [deadline] alongside [others]; finishes when [deadline] finishes. */
    @JvmStatic
    fun deadline(deadline: Command, vararg others: Command): CommandImpl =
        ParallelDeadlineGroup(deadline, *others)
}
