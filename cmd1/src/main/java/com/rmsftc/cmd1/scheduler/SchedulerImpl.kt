package com.rmsftc.cmd1.scheduler

import com.rmsftc.utils.logger.Logger
import com.rmsftc.cmd1.logging.LogType
import com.rmsftc.cmd1.Captions

import com.rmsftc.cmd1.BlockedBehavior
import com.rmsftc.cmd1.ConflictBehavior
import com.rmsftc.cmd1.InterruptionBehavior
import com.rmsftc.cmd1.ScheduleResult
import com.rmsftc.cmd1.cmd.CommandBase
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.cmd1.trigger.Trigger
import com.rmsftc.utils.blackboard.Blackboard
import com.rmsftc.cmd1.logging.Fault
import com.rmsftc.cmd1.logging.Faults
import java.util.ArrayDeque
import java.util.function.BooleanSupplier
import com.rmsftc.utils.Clock
import com.rmsftc.cmd1.inspect.SchedulerSnapshot
import com.rmsftc.cmd1.inspect.schedulerSnapshot

/**
 * The scheduler. Runs commands in parallel, one tick per [execute] call:
 *
 * 1. Trigger polling (bindings schedule/cancel commands).
 * 2. Each running command's `execute()`; finished commands are removed.
 * 3. Queued commands are promoted when their requirements free up
 *    (priority is re-checked on every retry).
 * 4. Suspended commands resume when their requirements are free.
 *
 * Requirements are untyped tokens (Ivy-style): any object, usually a string
 * naming a mechanism or the mechanism itself. No two running commands may
 * hold the same token.
 *
 * Conflict rule (WPILib v2 + Ivy hybrid): scheduling is decided by integer
 * [Command.priority] first — a higher-priority holder blocks the incoming
 * command, a lower-priority holder is interrupted. At equal priority the
 * *running* command's [InterruptionBehavior]
 * decides: `CANCEL_SELF` (default) ends it, `CANCEL_INCOMING` rejects the
 * newcomer, and `SUSPEND_SELF` suspends it (it resumes automatically,
 * without restarting, once its requirements are free). The incoming
 * command's [ConflictBehavior] can instead reject it (`CANCEL`) or queue
 * it until its requirements are free (`QUEUE`); the default `OVERRIDE`
 * takes over as described above. A holder with `CANCEL_INCOMING` rejects
 * the newcomer regardless of its conflict behavior. A rejected command
 * with [BlockedBehavior.QUEUE] is parked and retried every tick instead
 * of dropped.
 *
 * [cancelAll] and [reset] end suspended commands as interrupted (unlike
 * Ivy, which drops them silently), so their cleanup always runs.
 *
 * @param clock nanosecond clock, injected for tests (defaults to
 *   `System.nanoTime()`). Used by triggers' debounce.
 * @param isOpModeActive whether the OpMode is active; commands that do not
 *   run when disabled are cancelled while it is false. The OpMode sets this.
 */
class SchedulerImpl @JvmOverloads constructor(
    private val clock: Clock = Clock.instance,
    private val isOpModeActive: BooleanSupplier = BooleanSupplier { true },
    private val blackboard: Blackboard = Blackboard()
) : Scheduler {

    private val running = LinkedHashSet<Command>()
    private val queued = ArrayDeque<Command>()
    private val suspended = ArrayDeque<Command>()
    /** Queued by [ConflictBehavior.QUEUE]: these wait for their
     * requirements to be fully free instead of interrupting equal-priority
     * holders on promotion. */
    private val conflictQueued = HashSet<Command>()
    private val requirements = HashMap<Any, Command>()
    private val triggers = ArrayList<Trigger>()
    private val listeners = ArrayList<SchedulerEventListener>()

    override fun schedule(command: Command): ScheduleResult {
        ComposedCommands.requireSchedulable(command)
        if (running.contains(command) || queued.contains(command) ||
            suspended.contains(command)
        ) {
            return rejected(command, ScheduleResult.ALREADY_RUNNING)
        }
        if (!isOpModeActive.asBoolean && !command.runsWhenDisabled) {
            return rejected(command, ScheduleResult.REJECTED_WHILE_DISABLED)
        }
        val holders = conflictingHolders(command)
        if (holders.isEmpty()) {
            start(command)
            return ScheduleResult.SCHEDULED
        }
        val incomingPriority = command.priority
        if (holders.any { it.priority > incomingPriority }) {
            return parkOrReject(command, ScheduleResult.BLOCKED_BY_HIGHER_PRIORITY, holders)
        }
        if (holders.any {
                it.priority == incomingPriority &&
                    it.interruptionBehavior == InterruptionBehavior.CANCEL_INCOMING
            }
        ) {
            return parkOrReject(command, ScheduleResult.REJECTED_BY_RUNNING_COMMAND, holders)
        }
        if (holders.any { it.priority == incomingPriority }) {
            when (command.conflictBehavior) {
                ConflictBehavior.CANCEL ->
                    return rejected(
                        command,
                        ScheduleResult.REJECTED_BY_RUNNING_COMMAND,
                        holders
                    )
                ConflictBehavior.QUEUE -> {
                    queued.add(command)
                    conflictQueued.add(command)
                    Logger.info(LogType.CMD1, 
                        Captions.CMD_QUEUED,
                        "name=${command.name},reason=conflict," +
                            "holders=${holders.joinToString(",") { it.name }}"
                    )
                    return ScheduleResult.QUEUED
                }
                ConflictBehavior.OVERRIDE -> {}
            }
        }
        // Every holder is lower priority, or equal priority and willing to
        // be interrupted: end them all and schedule the newcomer.
        holders.toList().forEach { interrupt(it) }
        start(command)
        return ScheduleResult.SCHEDULED
    }

    override fun execute() {
        if (!isOpModeActive.asBoolean) {
            // Cancel commands that may not run while disabled; the rest keep
            // running below.
            running.filter { !it.runsWhenDisabled }.toList().forEach { cancel(it) }
            suspended.filter { !it.runsWhenDisabled }.toList().forEach { cancel(it) }
        }
        triggers.toList().forEach { it.poll() }
        // Run a snapshot: commands may schedule/cancel others mid-tick.
        running.toList().forEach { command ->
            if (command !in running) return@forEach
            val stillRunning = try {
                command.execute()
            } catch (t: Throwable) {
                Logger.error(LogType.CMD1, 
                    Captions.CMD_ERROR,
                    "name=${command.name},error=$t"
                )
                throw t
            }
            if (!stillRunning && command in running) {
                finish(command)
            }
        }
        promoteQueued()
        resumeSuspended()
    }

    override fun cancel(command: Command) {
        if (running.remove(command)) {
            releaseRequirements(command)
            command.invalidate()
            Logger.info(LogType.CMD1, Captions.CMD_CANCELLED, "name=${command.name}")
            listeners.forEach { it.onCancelled(command) }
        } else if (suspended.remove(command)) {
            // Suspended commands end as interrupted so cleanup runs.
            command.invalidate()
            Logger.info(LogType.CMD1, Captions.CMD_CANCELLED, "name=${command.name}")
            listeners.forEach { it.onCancelled(command) }
        } else if (queued.remove(command)) {
            conflictQueued.remove(command)
            // Never started: drop it without ever calling end().
            Logger.info(LogType.CMD1, Captions.CMD_CANCELLED, "name=${command.name},queued=true")
        }
    }

    override fun cancelAll() {
        running.toList().forEach { cancel(it) }
        suspended.toList().forEach { cancel(it) }
        queued.toList().forEach { cancel(it) }
    }

    override fun isScheduled(command: Command): Boolean =
        running.contains(command) || queued.contains(command) ||
            suspended.contains(command)

    override fun requiring(token: Any): Command? = requirements[token]

    override fun addTrigger(trigger: Trigger) {
        if (!triggers.contains(trigger)) {
            triggers.add(trigger)
        }
    }

    override fun addEventListener(listener: SchedulerEventListener) {
        listeners.add(listener)
    }

    override fun reset() {
        // cancelAll first, so listeners still see the cancellations;
        // then forget triggers and listeners so neither leaks into the
        // next OpMode.
        cancelAll()
        triggers.clear()
        listeners.clear()
    }

    override fun snapshot(): SchedulerSnapshot =
        schedulerSnapshot("SchedulerImpl", running.toList(), queued.toList(), suspended.toList())

    /** The shared [Blackboard]: attached to every command this scheduler runs. */
    fun blackboard(): Blackboard = blackboard

    /** The clock this scheduler was built with (triggers use it). */
    fun clock(): Clock = clock

    /** All commands currently running (snapshot). */
    fun runningCommands(): Set<Command> = running.toSet()

    /** All commands currently parked in the queue (snapshot). */
    fun queuedCommands(): List<Command> = queued.toList()

    /** All commands currently suspended, waiting for their requirements to
     * free up (snapshot). */
    fun suspendedCommands(): List<Command> = suspended.toList()

    private fun conflictingHolders(command: Command): Set<Command> {
        val holders = LinkedHashSet<Command>()
        for (requirement in command.requirements) {
            requirements[requirement]?.let { holders.add(it) }
        }
        return holders
    }

    private fun parkOrReject(
        command: Command,
        reason: ScheduleResult,
        holders: Set<Command>
    ): ScheduleResult {
        return if (command.blockedBehavior == BlockedBehavior.QUEUE) {
            queued.add(command)
            Logger.info(LogType.CMD1, 
                Captions.CMD_QUEUED,
                "name=${command.name},reason=$reason," +
                    "holders=${holders.joinToString(",") { it.name }}"
            )
            ScheduleResult.QUEUED
        } else {
            rejected(command, reason, holders)
        }
    }

    /** Logs a refused schedule at WARN and returns [reason] unchanged. */
    private fun rejected(
        command: Command,
        reason: ScheduleResult,
        holders: Set<Command> = emptySet()
    ): ScheduleResult {
        val holderText = if (holders.isEmpty()) {
            ""
        } else {
            ",holders=${holders.joinToString(",") { it.name }}"
        }
        Logger.warn(LogType.CMD1, 
            Captions.CMD_REJECTED,
            "name=${command.name},reason=$reason$holderText"
        )
        Faults.raise(
            Fault.COMMAND_REJECTED,
            "name=${command.name},reason=$reason$holderText"
        )
        return reason
    }

    private fun start(command: Command) {
        (command as? CommandBase)?.attachBlackboard(blackboard)
        running.add(command)
        for (requirement in command.requirements) {
            requirements[requirement] = command
        }
        Faults.clear(Fault.COMMAND_REJECTED)
        Logger.info(LogType.CMD1, Captions.CMD_SCHEDULED, "name=${command.name}")
        listeners.forEach { it.onScheduled(command) }
    }

    /** Ends [command] as interrupted and frees its requirements, or
     * suspends it if it asked for [InterruptionBehavior.SUSPEND_SELF]. */
    private fun interrupt(command: Command) {
        running.remove(command)
        releaseRequirements(command)
        if (command.interruptionBehavior == InterruptionBehavior.SUSPEND_SELF) {
            command.suspend()
            suspended.add(command)
            Logger.info(LogType.CMD1, Captions.CMD_SUSPENDED, "name=${command.name}")
            listeners.forEach { it.onSuspended(command) }
        } else {
            command.invalidate()
            Logger.info(LogType.CMD1, Captions.CMD_INTERRUPTED, "name=${command.name}")
            listeners.forEach { it.onInterrupted(command) }
        }
    }

    /** Resumes suspended commands whose requirements are now free. They
     * execute again from the next tick, without restarting. */
    private fun resumeSuspended() {
        if (suspended.isEmpty()) return
        val iterator = suspended.iterator()
        while (iterator.hasNext()) {
            val command = iterator.next()
            if (!isOpModeActive.asBoolean && !command.runsWhenDisabled) {
                continue
            }
            if (conflictingHolders(command).isEmpty()) {
                iterator.remove()
                running.add(command)
                for (requirement in command.requirements) {
                    requirements[requirement] = command
                }
                Logger.info(LogType.CMD1, Captions.CMD_RESUMED, "name=${command.name}")
                listeners.forEach { it.onResumed(command) }
            }
        }
    }

    /** Removes a naturally finished [command] and frees its requirements. */
    private fun finish(command: Command) {
        running.remove(command)
        releaseRequirements(command)
        Logger.info(LogType.CMD1, Captions.CMD_FINISHED, "name=${command.name}")
        listeners.forEach { it.onFinished(command) }
    }

    private fun releaseRequirements(command: Command) {
        for (requirement in command.requirements) {
            if (requirements[requirement] === command) {
                requirements.remove(requirement)
            }
        }
    }

    /** Moves queued commands whose requirements are free (and whose priority
     * still wins) into the running set. */
    private fun promoteQueued() {
        if (queued.isEmpty()) return
        val iterator = queued.iterator()
        while (iterator.hasNext()) {
            val command = iterator.next()
            if (!isOpModeActive.asBoolean && !command.runsWhenDisabled) {
                iterator.remove()
                conflictQueued.remove(command)
                Logger.warn(LogType.CMD1, 
                    Captions.CMD_CANCELLED,
                    "name=${command.name},queued=true,reason=disabled"
                )
                continue
            }
            val holders = conflictingHolders(command)
            val blocked =
                holders.any { it.priority > command.priority } ||
                    holders.any {
                        it.priority == command.priority &&
                            it.interruptionBehavior == InterruptionBehavior.CANCEL_INCOMING
                    } ||
                    // Conflict-queued commands wait for equal-priority
                    // holders to finish instead of interrupting them.
                    (command in conflictQueued &&
                        holders.any { it.priority >= command.priority })
            if (!blocked) {
                holders.toList().forEach { interrupt(it) }
                iterator.remove()
                conflictQueued.remove(command)
                start(command)
            }
        }
    }
}
