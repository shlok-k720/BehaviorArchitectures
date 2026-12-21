package com.rmsftc.cmd1.scheduler

import com.rmsftc.cmd1.ScheduleResult
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.cmd1.trigger.Trigger
import com.rmsftc.cmd1.inspect.SchedulerSnapshot

/**
 * Runs commands. The OpMode loop calls [execute] once per loop; commands are
 * added with [schedule] and removed with [cancel] (or run to completion).
 *
 * The shared default scheduler is [getInstance] (Java) / [instance]
 * (Kotlin); create a `new SchedulerImpl()` for tests so they do not share
 * state with the OpMode.
 */
interface Scheduler {
    /** Schedules [command], resolving requirement conflicts. Never silent:
     * the result says what happened. */
    fun schedule(command: Command): ScheduleResult

    /** Runs one tick: trigger polling, scheduled commands, queue promotion. */
    fun execute()

    /** Cancels [command] if it is running (its `end(INTERRUPTED)` runs).
     * A merely queued command is dropped without `end()` ever running. */
    fun cancel(command: Command)

    /** Cancels every running command and drops the queue. */
    fun cancelAll()

    /** Whether [command] is currently running or queued. */
    fun isScheduled(command: Command): Boolean

    /** The running command that currently holds [token], or null. */
    fun requiring(token: Any): Command? = null

    /**
     * A read-only snapshot of this scheduler right now: running, queued,
     * and suspended commands, who holds each requirement token, and which
     * requirements are in conflict. Taking a snapshot never ticks or
     * changes anything, so it is safe to call from a dashboard thread.
     * The default is an empty snapshot; [SchedulerImpl] and
     * [QueueScheduler] override it with the real state. A custom scheduler
     * can override it with
     * [com.rmsftc.cmd1.inspect.schedulerSnapshot].
     */
    fun snapshot(): SchedulerSnapshot =
        SchedulerSnapshot.empty(javaClass.simpleName)

    /** Registers [trigger] for polling on every tick. */
    fun addTrigger(trigger: Trigger) {}

    /** Registers a lifecycle-event listener. */
    fun addEventListener(listener: SchedulerEventListener) {}

    /**
     * Cancels everything and forgets scheduler state (triggers and
     * event listeners on [SchedulerImpl]), so nothing leaks into the
     * next OpMode. The default only cancels commands.
     */
    fun reset() {
        cancelAll()
    }

    companion object {
        /**
         * The default scheduler, shared by OpMode code. Reach it with
         * `Scheduler.getInstance()` (Java) or `Scheduler.instance`
         * (Kotlin) — both return this same scheduler.
         *
         * Replace it with [setInstance] (e.g. a [QueueScheduler]).
         *
         * WARNING: nothing in this library ticks the default scheduler.
         * [Trigger], `ProxyCommand`, `ScheduleCommand`, and
         * [Command.schedule] / [Command.cancel] / [Command.isScheduled]
         * all route to this instance, so a command scheduled that way
         * will never execute unless the OpMode itself ticks this same
         * instance — `Scheduler.getInstance().execute()` (Kotlin:
         * `Scheduler.instance.execute()`) once per loop. Ticking a
         * different scheduler does not run commands scheduled here.
         * Prefer an `ArchitecturalOpMode`'s scheduler (ticked by its
         * `tickAll()`) or an explicit `SchedulerImpl` you execute yourself.
         */
        /**
         * The shared scheduler. Assigning (`Scheduler.instance = mine`
         * in Kotlin, [setInstance] in Java) replaces it for everything
         * that routes here — [Command.schedule], triggers, and
         * `ArchitecturalOpMode.scheduler()` — e.g. install a
         * [QueueScheduler] for strictly sequential autos. Install
         * before building/scheduling anything; the old instance is
         * not reset for you. (JVM accessors renamed: the default
         * getInstance()/setInstance() would clash with the explicit
         * Java spellings below.)
         */
        @get:JvmName("instance")
        @set:JvmName("assignInstance")
        var instance: Scheduler = SchedulerImpl()

        /** Java spelling of assigning [instance]: `Scheduler.setInstance(new QueueScheduler())`. */
        @JvmStatic
        fun setInstance(scheduler: Scheduler) { instance = scheduler }

        /**
         * The default scheduler — the same object as [instance]. This is
         * the Java-friendly spelling: `Scheduler.getInstance()`. The
         * OpMode must tick it once per loop
         * (`Scheduler.getInstance().execute()`); see the warning on
         * [instance].
         */
        @JvmStatic
        fun getInstance(): Scheduler = instance
    }
}
