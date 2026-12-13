package com.rmsftc.cmd2.frp;

import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.behavior.ScheduleResult;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.scheduler.Scheduler;
import com.rmsftc.cmd2.validation.Validate;

/**
 * Schedules another command directly on the scheduler and finishes when
 * it does. The proxy itself claims no requirements, which is the point:
 * it lets a composed command run inside a group without the group
 * claiming the inner command's tokens. The inner command is not marked
 * composed.
 *
 * <p>Suspending the proxy cancels the inner command; resuming the proxy
 * schedules it again (so the inner command restarts from
 * {@code initialize}, it does not keep its state). If the inner command
 * is rejected when scheduled, the proxy finishes immediately instead of
 * waiting forever.
 */
public class ProxyStream extends Stream<Boolean> {
    private final Command inner;
    private boolean accepted;
    private boolean suspended;

    public ProxyStream(Command inner) {
        super("Proxy(" + Validate.notNull(inner, "ProxyStream inner").getName() + ")");
        this.inner = inner;
        completeWhen(v -> v);
    }

    @Override
    public void initialize() {
        super.initialize();
        suspended = false;
        accepted = Scheduler.getInstance().schedule(inner) != ScheduleResult.REJECTED;
    }

    @Override
    public void resume() {
        super.resume();
        if (suspended) {
            suspended = false;
            accepted = Scheduler.getInstance().schedule(inner) != ScheduleResult.REJECTED;
        }
    }

    @Override
    protected Boolean compute() {
        return !accepted
                || Scheduler.getInstance().getLifecycle(inner) == CommandLifecycle.FINISHED;
    }

    @Override
    public void end(EndCondition endCondition) {
        if (endCondition == EndCondition.SUSPENDED) {
            suspended = true;
            Scheduler.getInstance().cancel(inner);
        } else if (suspended) {
            // Inner was already cancelled at suspend; no second cancel.
            suspended = false;
        } else if (endCondition != EndCondition.NATURALLY) {
            Scheduler.getInstance().cancel(inner);
        }
    }
}
