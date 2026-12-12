package com.rmsftc.ftc;

import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.scheduler.Scheduler;
import com.rmsftc.goap.core.GoapAction;

import java.util.function.Supplier;

/**
 * GOAP actions whose work is a cmd2 stream/command: perform schedules it,
 * doneWhen watches the scheduler, abort cancels it.
 */
public final class GoapStreamActions {
    private GoapStreamActions() {
    }

    public static GoapAction.Builder streamAction(String name,
                                                  Supplier<Stream<Boolean>> stream) {
        Command[] running = new Command[1];
        return GoapAction.named(name)
                .perform(() -> {
                    running[0] = stream.get();
                    Scheduler.getInstance().schedule(running[0]);
                })
                .doneWhen(() -> running[0] == null
                        || Scheduler.getInstance().getLifecycle(running[0])
                        == com.rmsftc.cmd2.behavior.CommandLifecycle.FINISHED)
                .onEnd(finished -> {
                    if (!finished && running[0] != null) {
                        Scheduler.getInstance().cancel(running[0]);
                    }
                });
    }
}
