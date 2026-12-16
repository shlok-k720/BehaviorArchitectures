package com.rmsftc.cmd1.scheduler

import com.rmsftc.cmd1.Captions

import com.rmsftc.cmd1.ScheduleResult
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.cmd1.cmd.ICommand
import com.rmsftc.utils.blackboard.Blackboard
import com.rmsftc.utils.logger.Logger
import java.util.ArrayDeque
import java.util.Queue

/**
 * The simplest scheduler: a FIFO queue that runs one command at a time, in
 * order, until it finishes. No requirement conflicts are possible (only the
 * head command runs) and no default commands or triggers. Useful for
 * strictly sequential autonomous routines; use [Scheduler] for parallel
 * work.
 *
 * Because only one command runs at a time, nothing here ever conflicts, so
 * commands are never suspended by this scheduler; the suspended set exists
 * only so [isScheduled]/[cancel]/[cancelAll] treat a command suspended
 * elsewhere consistently. [cancelAll] ends suspended commands as
 * interrupted (unlike Ivy, which drops them silently).
 */
class QueueScheduler(private val blackboard: Blackboard = Blackboard()) : IScheduler {

    private val commandQueue: Queue<ICommand> = ArrayDeque()
    private val suspended: ArrayDeque<ICommand> = ArrayDeque()

    /** The shared [Blackboard]: attached to every command this scheduler runs. */
    fun blackboard(): Blackboard = blackboard

    override fun schedule(command: ICommand): ScheduleResult {
        ComposedCommands.requireSchedulable(command)
        if (commandQueue.contains(command) || suspended.contains(command)) {
            return ScheduleResult.ALREADY_RUNNING
        }
        (command as? Command)?.attachBlackboard(blackboard)
        commandQueue.add(command)
        Logger.log(Captions.CMD_SCHEDULED, "name=${command.name}")
        return ScheduleResult.QUEUED
    }

    override fun execute() {
        if (commandQueue.isEmpty() && suspended.isNotEmpty()) {
            // Resume the oldest suspended command at the head of the queue.
            commandQueue.add(suspended.removeFirst())
        }
        val command = commandQueue.firstOrNull() ?: return
        val running = command.execute()
        if (!running && commandQueue.peek() === command) {
            commandQueue.remove()
            Logger.log(Captions.CMD_FINISHED, "name=${command.name}")
        }
    }

    override fun cancel(command: ICommand) {
        // invalidate() is a no-op on a command that never started, so this
        // is safe for queued commands too.
        val wasQueued = commandQueue.remove(command) || suspended.remove(command)
        if (wasQueued) {
            command.invalidate()
            Logger.log(Captions.CMD_CANCELLED, "name=${command.name}")
        }
    }

    override fun cancelAll() {
        commandQueue.toList().forEach { cancel(it) }
        suspended.toList().forEach { cancel(it) }
    }

    override fun isScheduled(command: ICommand): Boolean =
        commandQueue.contains(command) || suspended.contains(command)

    /** All commands currently suspended (snapshot). Always empty in
     * practice: this scheduler never suspends commands. */
    fun suspendedCommands(): List<ICommand> = suspended.toList()
}
