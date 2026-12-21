package com.rmsftc.cmd2.scheduler;

import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.behavior.ScheduleResult;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.requirements.Subsystem;
import com.rmsftc.cmd2.trigger.Trigger;
import com.rmsftc.cmd2.inspect.SchedulerSnapshot;

public interface Scheduler {
    /**
     * Schedules a command, resolving conflicts with running commands that
     * share a requirement. The outcome is decided from the whole conflict
     * set before anything is cancelled, suspended, or queued:
     *
     * <ul>
     *   <li>any holder with {@code CANCEL_INCOMING} interruption behavior
     *       rejects the incoming command;</li>
     *   <li>otherwise, if any holder outranks the incoming command, its
     *       blocked behavior decides (queue or reject);</li>
     *   <li>otherwise its conflict behavior decides: override (holders
     *       cancel or suspend themselves), cancel (reject), or queue.</li>
     * </ul>
     */
    ScheduleResult schedule(Command command);

    void cancel(Command command);

    void cancelAll();

    /**
     * Stops everything and forgets all scheduler state: scheduled
     * commands, triggers, registered subsystems, and finished-command
     * history. Call between OpModes so nothing leaks into the next one.
     * The default only cancels commands; {@link StreamScheduler} clears
     * the rest too.
     */
    default void reset() {
        cancelAll();
    }

    void execute();

    /**
     * The command's lifecycle. {@link CommandLifecycle#UNKNOWN} means the
     * scheduler has no record of it (never accepted, or forgotten by
     * {@link #reset}); {@link CommandLifecycle#FINISHED} means it was
     * scheduled and has ended. The two are not interchangeable.
     */
    CommandLifecycle getLifecycle(Command command);

    /**
     * A read-only snapshot of this scheduler right now: running, queued,
     * and suspended commands (with stream values), who holds each
     * requirement token, and which requirements are in conflict. Taking a
     * snapshot never ticks or changes anything, so it is safe to call from
     * a dashboard thread. The default is an empty snapshot;
     * {@link StreamScheduler} overrides it with the real state. A custom
     * scheduler can override it with
     * {@link SchedulerSnapshot#of}.
     */
    default SchedulerSnapshot snapshot() {
        return SchedulerSnapshot.empty(getClass().getSimpleName());
    }

    void addTrigger(Trigger trigger);

    /**
     * Registers a subsystem so its periodic() runs and its default
     * command/stream starts on its own. Called automatically by
     * Subsystem.setDefaultCommand/setDefaultStream; subsystems are also
     * discovered from accepted commands' requirements.
     */
    default void registerSubsystem(Subsystem subsystem) {
    }

    static Scheduler getInstance() {
        return InstanceHolder.getSchedulerInstance();
    }

    /** Replaces the shared scheduler (install before scheduling anything). */
    static void setInstance(Scheduler scheduler) {
        if (scheduler == null) throw new NullPointerException("scheduler");
        InstanceHolder.setSchedulerInstance(scheduler);
    }
}
