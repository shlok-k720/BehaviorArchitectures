package com.rmsftc.cmd2.scheduler;

import com.rmsftc.cmd2.command.Command;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Registry of commands that have been consumed by a composition (a group
 * or decorator). One command instance has one owner, forever: a composed
 * command cannot be scheduled on its own or added to another composition.
 * Build a fresh instance instead, or wrap it in a proxy.
 */
public final class ComposedCommands {
    private static final Map<Command, String> COMPOSED =
            Collections.synchronizedMap(new WeakHashMap<>());

    private ComposedCommands() {
    }

    public static void markComposed(Command command, String composition) {
        String existing = COMPOSED.putIfAbsent(command, composition);
        if (existing != null) {
            throw new IllegalStateException(
                    "Command '" + command.getName() + "' is already composed in "
                            + existing + " and cannot be added to " + composition
                            + ". Build a fresh instance instead.");
        }
    }

    public static void markAllComposed(String composition, Command... commands) {
        for (Command command : commands) {
            markComposed(command, composition);
        }
    }

    public static boolean isComposed(Command command) {
        return COMPOSED.containsKey(command);
    }

    /** Throws if the command has been consumed by a composition. */
    public static void requireSchedulable(Command command) {
        String composition = COMPOSED.get(command);
        if (composition != null) {
            throw new IllegalStateException(
                    "Command '" + command.getName() + "' is composed in "
                            + composition + " and cannot be scheduled on its own. "
                            + "Build a fresh instance, or schedule the composition.");
        }
    }
}
