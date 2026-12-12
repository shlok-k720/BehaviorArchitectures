package com.rmsftc.cmd2.scheduler;

import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.behavior.ScheduleResult;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.requirements.Subsystem;
import com.rmsftc.cmd2.trigger.Trigger;

public interface Scheduler {
    ScheduleResult schedule(Command command);

    void cancel(Command command);

    void cancelAll();

    void execute();

    CommandLifecycle getLifecycle(Command command);

    void addTrigger(Trigger trigger);

    /**
     * Registers a subsystem so its periodic() runs and its default
     * command/stream starts on its own. Called automatically by
     * Subsystem.setDefaultCommand/setDefaultStream; subsystems are also
     * discovered from scheduled commands' requirements.
     */
    default void registerSubsystem(Subsystem subsystem) {
    }

    static Scheduler getInstance() {
        return InstanceHolder.getSchedulerInstance();
    }
}
