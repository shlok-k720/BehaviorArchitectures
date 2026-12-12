package com.rmsftc.cmd2.frp.forking;

import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.scheduler.Scheduler;

/** Schedules a command on the scheduler and finishes immediately. */
public class ScheduleStream extends Stream<Boolean> {
    private final Command inner;

    public ScheduleStream(Command inner) {
        super("Schedule");
        this.inner = inner;
    }

    @Override
    public void initialize() {
        Scheduler.getInstance().schedule(inner);
    }

    @Override
    protected Boolean compute() {
        return true;
    }

    @Override
    public boolean done() {
        return true;
    }
}
