package com.rmsftc.cmd1.scheduler

import com.rmsftc.utils.logger.Logger
import com.rmsftc.cmd1.logging.LogType
import com.rmsftc.cmd1.Captions

import com.rmsftc.cmd1.ScheduleResult
import com.rmsftc.cmd1.cmd.CommandBase
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.utils.blackboard.Blackboard
import com.rmsftc.cmd1.logging.Fault
import com.rmsftc.cmd1.logging.Faults
import java.util.ArrayDeque
import java.util.Queue
import com.rmsftc.cmd1.inspect.SchedulerSnapshot
import com.rmsftc.cmd1.inspect.schedulerSnapshot

/**
 * The simplest scheduler: a FIFO queue that runs one command at a time, in
 * order, until it finishes. No requirement conflicts are possible (only the
 * head command runs) and no default commands or triggers. Useful for
 * strictly sequential autonomous routines; use [SchedulerImpl] for parallel
 * work.
 *
 * Because only one command runs at a time, nothing here ever conflicts, so
 * commands are never suspended by this scheduler; the suspended set exists
 * only so [isScheduled]/[cancel]/[cancelAll] treat a command suspended
 * elsewhere consistently. [cancelAll] ends suspended commands as
 * interrupted (unlike Ivy, which drops them silently).
 */
class QueueScheduler(private val blackboard: Blackboard = Blackboard()) : Scheduler {

    private val commandQueue: Queue<Command> = ArrayDeque()
    private val suspended: ArrayDeque<Command> = ArrayDeque()

    /** The shared [Blackboard]: attached to every command this scheduler runs. */
    fun blackboard(): Blackboard = blackboard

    override fun schedule(command: Command): ScheduleResult {
        ComposedCommands.requireSchedulable(command)
        if (commandQueue.contains(command) || suspended.contains(command)) {
            Logger.warn(LogType.CMD1, 
                Captions.CMD_REJECTED,
                "name=${command.name},reason=${ScheduleResult.ALREADY_RUNNING}"
            )
            Faults.raise(
                Fault.COMMAND_REJECTED,
                "name=${command.name},reason=${ScheduleResult.ALREADY_RUNNING}"
            )
            return ScheduleResult.ALREADY_RUNNING
        }
        (command as? CommandBase)?.attachBlackboard(blackboard)
        commandQueue.add(command)
        Faults.clear(Fault.COMMAND_REJECTED)
        Logger.info(LogType.CMD1, Captions.CMD_SCHEDULED, "name=${command.name}")
        return ScheduleResult.QUEUED
    }

    override fun execute() {
        if (commandQueue.isEmpty() && suspended.isNotEmpty()) {
            // Resume the oldest suspended command at the head of the queue.
            commandQueue.add(suspended.removeFirst())
        }
        val command = commandQueue.firstOrNull() ?: return
        val running = try {
            command.execute()
        } catch (t: Throwable) {
            Logger.error(LogType.CMD1, Captions.CMD_ERROR, "name=${command.name},error=$t")
            throw t
        }
        if (!running && commandQueue.peek() === command) {
            commandQueue.remove()
            Logger.info(LogType.CMD1, Captions.CMD_FINISHED, "name=${command.name}")
        }
    }

    override fun cancel(command: Command) {
        // invalidate() is a no-op on a command that never started, so this
        // is safe for queued commands too.
        val wasQueued = commandQueue.remove(command) || suspended.remove(command)
        if (wasQueued) {
            command.invalidate()
            Logger.info(LogType.CMD1, Captions.CMD_CANCELLED, "name=${command.name}")
        }
    }

    override fun cancelAll() {
        commandQueue.toList().forEach { cancel(it) }
        suspended.toList().forEach { cancel(it) }
    }

    override fun isScheduled(command: Command): Boolean =
        commandQueue.contains(command) || suspended.contains(command)

    /**
     * Snapshot: the head of the queue is the running command, the rest are
     * queued behind it. Only one command runs at a time here, so there are
     * never requirement conflicts.
     */
    override fun snapshot(): SchedulerSnapshot {
        val all = commandQueue.toList()
        return schedulerSnapshot(
            "QueueScheduler",
            all.take(1),
            all.drop(1),
            suspended.toList()
        )
    }

    /** All commands currently suspended (snapshot). Always empty in
     * practice: this scheduler never suspends commands. */
    fun suspendedCommands(): List<Command> = suspended.toList()
}
