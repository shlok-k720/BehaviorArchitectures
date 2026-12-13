package com.rmsftc.cmd2.scheduler;

import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.command.Command;

class StreamEntry {
    final Command command;
    CommandLifecycle lifecycle;
    boolean initialized;
    /** Promoted from SUSPENDED this tick; resume() is owed before execute(). */
    boolean resuming;

    StreamEntry(Command command, CommandLifecycle lifecycle) {
        this.command = command;
        this.lifecycle = lifecycle;
        this.initialized = false;
        this.resuming = false;
    }
}
