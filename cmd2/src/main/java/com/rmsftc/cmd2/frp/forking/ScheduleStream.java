package com.rmsftc.cmd2.frp.forking;

import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.scheduler.Scheduler;
import com.rmsftc.cmd2.validation.Validate;

/**
 * Schedules a command on the shared scheduler and finishes immediately.
 * The scheduled command then runs on its own; ending or suspending this
 * stream does not affect it.
 */
public class ScheduleStream extends Stream<Boolean> {
    private final Command inner;

    public ScheduleStream(Command inner) {
        super("Schedule");
        this.inner = Validate.notNull(inner, "ScheduleStream inner");
        completeWhen(v -> v);
    }

    @Override
    public void initialize() {
        super.initialize();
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
