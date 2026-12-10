package com.rmsftc.cmd2.scheduler;

import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.command.Command;

public interface Scheduler {
    void schedule(Command command);

    void cancel(Command command);

    void cancelAll();

    void execute();

    CommandLifecycle getLifecycle(Command command);
}
