package com.rmsftc.cmd2.coroutine;

import com.rmsftc.cmd2.command.Command;

import java.util.Objects;

public interface Rule {
    boolean isStillRunning();

    Rule YIELD = () -> true;

    Rule FINISHED = () -> false;
// TODO: THIS CALLS EXECUTE
    static Rule pauseForAnyCommandToFinish(Command... commands) {
        Command[] commandsToTick = commands.clone();
        boolean[] finished = new boolean[commandsToTick.length];
        return () -> {
            boolean anyFinished = false;
            for (int i = 0; i < commandsToTick.length; i++) {
                if (!finished[i]) {
                    finished[i] = commandsToTick[i].execute();
                }
                if (finished[i]) {
                    anyFinished = true;
                }
            }
            return !anyFinished;
        };
    }

    static Rule waitFor(double ms) {
        long startTime = System.currentTimeMillis();
        return () -> System.currentTimeMillis() - startTime < ms;
    }

    static Rule pauseForAllCommandsToFinish(Command... commands) {
        Objects.requireNonNull(commands, "commands");
        Command[] commandsToTick = commands.clone();
        for (Command command : commandsToTick) {
            Objects.requireNonNull(command, "command");
        }
        boolean[] finished = new boolean[commandsToTick.length];
        return () -> {
            boolean allFinished = true;
            for (int i = 0; i < commandsToTick.length; i++) {
                if (!finished[i]) {
                    finished[i] = commandsToTick[i].execute();
                }
                if (!finished[i]) {
                    allFinished = false;
                }
            }
            return !allFinished;
        };
    }

}
