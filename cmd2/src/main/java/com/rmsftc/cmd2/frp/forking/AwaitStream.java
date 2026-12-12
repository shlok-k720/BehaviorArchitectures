package com.rmsftc.cmd2.frp.forking;

import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.scheduler.Scheduler;

/** Schedules a command and waits until it finishes. Claims no requirements. */
public class AwaitStream extends Stream<Boolean> {
    private final Command inner;
    private boolean scheduled;

    public AwaitStream(Command inner) {
        super("Await");
        this.inner = inner;
    }

    @Override
    public void initialize() {
        scheduled = Scheduler.getInstance().schedule(inner)
                != com.rmsftc.cmd2.behavior.ScheduleResult.REJECTED;
    }

    @Override
    protected Boolean compute() {
        return !scheduled
                || Scheduler.getInstance().getLifecycle(inner) == CommandLifecycle.FINISHED;
    }

    @Override
    public boolean done() {
        return get();
    }
}
