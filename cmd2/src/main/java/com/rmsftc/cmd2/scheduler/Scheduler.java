package com.rmsftc.cmd2.scheduler;

import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.behavior.ScheduleResult;
import com.rmsftc.cmd2.command.Command;

public interface Scheduler {
    ScheduleResult schedule(Command command);

    void cancel(Command command);

    void cancelAll();

    void execute();

    CommandLifecycle getLifecycle(Command command);

    void addTrigger(com.rmsftc.cmd2.trigger.Trigger trigger);

    static Scheduler getInstance() {
        return InstanceHolder.getSchedulerInstance();
    }
}
