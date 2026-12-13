package com.rmsftc.cmd2.frp.forking;

import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.behavior.ScheduleResult;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.scheduler.Scheduler;
import com.rmsftc.cmd2.validation.Validate;

/**
 * Schedules a command on the shared scheduler and waits until it
 * finishes. Claims no requirements. Suspending cancels the inner
 * command; resuming schedules it again. Interrupting this stream cancels
 * the inner command. If the inner command is rejected when scheduled,
 * this stream finishes immediately.
 */
public class AwaitStream extends Stream<Boolean> {
    private final Command inner;
    private boolean accepted;
    private boolean suspended;

    public AwaitStream(Command inner) {
        super("Await");
        this.inner = Validate.notNull(inner, "AwaitStream inner");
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
    public void end(EndCondition condition) {
        if (condition == EndCondition.SUSPENDED) {
            suspended = true;
            Scheduler.getInstance().cancel(inner);
        } else if (suspended) {
            suspended = false;
        } else if (condition != EndCondition.NATURALLY) {
            Scheduler.getInstance().cancel(inner);
        }
    }
}
