package com.rmsftc.cmd2.inspect;

import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.requirements.Subsystem;

/** One registered subsystem and its default command, if it has one. */
public final class SubsystemSnapshot {
    private final String name;
    private final String defaultCommand;

    public SubsystemSnapshot(String name, String defaultCommand) {
        this.name = name;
        this.defaultCommand = defaultCommand;
    }

    public static SubsystemSnapshot of(Subsystem subsystem) {
        Command fallback = subsystem.getDefaultCommand();
        return new SubsystemSnapshot(subsystem.getName(),
                fallback == null ? null : fallback.getName());
    }

    /** Subsystem name (also its requirement token name). */
    public String getName() {
        return name;
    }

    /** Name of the default command/stream, or null if none is set. */
    public String getDefaultCommand() {
        return defaultCommand;
    }

    @Override
    public String toString() {
        return name + (defaultCommand == null ? "" : " (default: " + defaultCommand + ")");
    }
}
