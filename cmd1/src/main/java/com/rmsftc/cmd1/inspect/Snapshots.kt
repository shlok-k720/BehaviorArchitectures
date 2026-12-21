package com.rmsftc.cmd1.inspect

import com.rmsftc.cmd1.BlockedBehavior
import com.rmsftc.cmd1.ConflictBehavior
import com.rmsftc.cmd1.InterruptionBehavior
import com.rmsftc.cmd1.cmd.Command

/**
 * Read-only snapshots of cmd1 scheduler state, for dashboards, telemetry,
 * and tests. A snapshot is a plain copy taken at one moment: reading it
 * never ticks, schedules, or cancels anything, and later scheduler changes
 * do not change a snapshot you already hold.
 *
 * Get one with `scheduler.snapshot()` ([com.rmsftc.cmd1.scheduler.Scheduler.snapshot]).
 * The dashboard page in the ftc module renders these; you can also read
 * them yourself:
 *
 * ```kotlin
 * val snap = Scheduler.instance.snapshot()
 * snap.running.forEach { println("${it.name} holds ${it.requirements}") }
 * snap.conflicts.forEach { println("${it.token}: held by ${it.holder}, wanted by ${it.waiters}") }
 * ```
 *
 * Java: `SchedulerSnapshot snap = Scheduler.getInstance().snapshot();`
 * then `snap.getRunning()`, `snap.getConflicts()`, and so on.
 */

/** Where a command stands with the scheduler when the snapshot was taken. */
enum class CommandState {
    /** Actively ticking. */
    RUNNING,

    /** Accepted and waiting for its requirements to free up. */
    QUEUED,

    /** Paused by a conflicting command; resumes when its requirements free up. */
    SUSPENDED
}

/** One command, as the scheduler saw it at snapshot time. */
data class CommandSnapshot(
    /** The command's [Command.name]. */
    val name: String,
    /** Simple class name of the command object, e.g. `SequentialCommandGroup`. */
    val type: String,
    /** Running, queued, or suspended. */
    val state: CommandState,
    /** Scheduling priority; higher wins conflicts. */
    val priority: Int,
    /** Requirement tokens, as text (tokens are untyped objects). */
    val requirements: List<String>,
    /** What happens to this command when a same-priority command wants its token. */
    val interruptionBehavior: InterruptionBehavior,
    /** What happens to this command when it wants a token held at the same priority. */
    val conflictBehavior: ConflictBehavior,
    /** What happens to this command when it cannot be scheduled right now. */
    val blockedBehavior: BlockedBehavior,
    /** Whether this command may run while the OpMode is inactive. */
    val runsWhenDisabled: Boolean
)

/**
 * One requirement token: who holds it now, and which queued or suspended
 * commands are waiting for it. A requirement with waiters is a live
 * conflict — see [SchedulerSnapshot.conflicts].
 */
data class RequirementSnapshot(
    /** The token, as text. */
    val token: String,
    /** Name of the running command holding the token, or null if nobody does. */
    val holder: String?,
    /** Names of queued/suspended commands that need this token. */
    val waiters: List<String>
) {
    /** True when somebody holds the token and somebody else is waiting for it. */
    val isConflict: Boolean get() = holder != null && waiters.isNotEmpty()
}

/** The whole cmd1 scheduler at one moment. */
data class SchedulerSnapshot(
    /** Which scheduler this came from, e.g. `SchedulerImpl` or `QueueScheduler`. */
    val schedulerType: String,
    /** Commands ticking now, in the order the scheduler runs them. */
    val running: List<CommandSnapshot>,
    /** Commands waiting for their requirements, in queue order. */
    val queued: List<CommandSnapshot>,
    /** Commands paused by a conflict, oldest first. */
    val suspended: List<CommandSnapshot>,
    /** Every token held or waited on, sorted by token text. */
    val requirements: List<RequirementSnapshot>
) {
    /** Requirements somebody holds while somebody else waits for them. */
    val conflicts: List<RequirementSnapshot> get() = requirements.filter { it.isConflict }

    /** Running + queued + suspended, in that order. */
    val all: List<CommandSnapshot> get() = running + queued + suspended

    companion object {
        /** An empty snapshot (no commands) for a scheduler of the given type. */
        @JvmStatic
        fun empty(schedulerType: String): SchedulerSnapshot =
            SchedulerSnapshot(schedulerType, emptyList(), emptyList(), emptyList(), emptyList())
    }
}

/** Snapshot of this one command in the given [state]. */
fun Command.snapshot(state: CommandState): CommandSnapshot = CommandSnapshot(
    name = safeText { name },
    type = javaClass.simpleName,
    state = state,
    priority = priority,
    requirements = requirements.map { tokenText(it) }.sorted(),
    interruptionBehavior = interruptionBehavior,
    conflictBehavior = conflictBehavior,
    blockedBehavior = blockedBehavior,
    runsWhenDisabled = runsWhenDisabled
)

/**
 * Builds a [SchedulerSnapshot] from the three command lists. This is what
 * the built-in schedulers' `snapshot()` calls; custom [com.rmsftc.cmd1.scheduler.Scheduler]
 * implementations can call it too instead of assembling snapshots by hand.
 */
fun schedulerSnapshot(
    schedulerType: String,
    running: Collection<Command>,
    queued: Collection<Command>,
    suspended: Collection<Command>
): SchedulerSnapshot {
    val runningSnap = running.map { it.snapshot(CommandState.RUNNING) }
    val queuedSnap = queued.map { it.snapshot(CommandState.QUEUED) }
    val suspendedSnap = suspended.map { it.snapshot(CommandState.SUSPENDED) }

    val holders = LinkedHashMap<String, String>()
    for (command in runningSnap) {
        for (token in command.requirements) holders[token] = command.name
    }
    val waiters = LinkedHashMap<String, MutableList<String>>()
    for (command in queuedSnap + suspendedSnap) {
        for (token in command.requirements) {
            waiters.getOrPut(token) { ArrayList() }.add(command.name)
        }
    }
    val tokens = (holders.keys + waiters.keys).sorted()
    val requirements = tokens.map { token ->
        RequirementSnapshot(token, holders[token], waiters[token]?.toList() ?: emptyList())
    }
    return SchedulerSnapshot(schedulerType, runningSnap, queuedSnap, suspendedSnap, requirements)
}

/** Token as display text; a token whose toString() throws still gets a label. */
internal fun tokenText(token: Any): String = safeText { token.toString() }

/** Runs [block], turning a throw into a readable placeholder instead of failing the snapshot. */
internal inline fun safeText(block: () -> String): String =
    try {
        block()
    } catch (t: Throwable) {
        "<error: ${t.javaClass.simpleName}>"
    }
