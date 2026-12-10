package com.rmsftc.cmd2.scheduler;

import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.command.Command;

class CommandEntry {
    final Command command;
    CommandLifecycle lifecycle;
    boolean initialized;

    public CommandEntry(Command command, CommandLifecycle lifecycle) {
        this.command = command;
        this.lifecycle = lifecycle;
        this.initialized = false;
    }
}
