package com.rmsftc.cmd2.command;

import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.scheduler.Scheduler;
import com.rmsftc.cmd2.frp.Stream;

/**
 * Schedules another command directly on the scheduler and finishes when
 * it does. The proxy itself claims no requirements, which is the point:
 * it lets a composed command run inside a group without the group
 * claiming the inner command's tokens. The inner command is not marked
 * composed.
 */
public class ProxyCommand extends Stream<Boolean> {
    private final Command inner;

    public ProxyCommand(Command inner) {
        super("Proxy(" + inner.getName() + ")");
        this.inner = inner;
    }

    @Override
    public void initialize() {
        Scheduler.getInstance().schedule(inner);
    }

    @Override
    protected Boolean compute() {
        return Scheduler.getInstance().getLifecycle(inner) == CommandLifecycle.FINISHED;
    }

    @Override
    public boolean done() {
        return get();
    }

    @Override
    public void end(EndCondition endCondition) {
        if (endCondition != EndCondition.NATURALLY) {
            Scheduler.getInstance().cancel(inner);
        }
    }
}
