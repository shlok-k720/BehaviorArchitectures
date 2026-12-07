package com.rmsftc.cmd2;


import com.rmsftc.cmd2.command.Command;

import java.util.ArrayDeque;

public class Scheduler {
    private ArrayDeque<Command> commands;

    private static Scheduler instance;
    public static Scheduler getInstance() {
        if (instance == null) {
            instance = new Scheduler();
        }
        return instance;
    }

    private Scheduler() {
        commands = new ArrayDeque<>();
    }
}
