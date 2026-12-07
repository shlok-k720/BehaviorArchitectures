package com.rmsftc.cmd2.scheduler;

import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.scheduler.safety.ScheduleResult;

public class SchedulerImpl implements Scheduler {
    @Override
    public ScheduleResult schedule() {
        return null;
    }

    @Override
    public void execute() {
        
    }

    @Override
    public void cancel(Command command) {

    }

    @Override
    public void cancelAll() {

    }

    @Override
    public boolean isScheduled(Command command) {
        return false;
    }
}
