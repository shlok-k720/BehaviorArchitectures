package com.rmsftc.cmd2.scheduler;

import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.command.Command;

class StreamEntry {
    final Command command;
    CommandLifecycle lifecycle;
    boolean initialized;

    public StreamEntry(Command command, CommandLifecycle lifecycle) {
        this.command = command;
        this.lifecycle = lifecycle;
        this.initialized = false;
    }
}
