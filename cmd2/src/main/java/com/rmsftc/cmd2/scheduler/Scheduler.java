package com.rmsftc.cmd2.scheduler;

import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.token.Token;
import com.rmsftc.cmd2.trigger.Trigger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;

public class Scheduler {

    private final LinkedHashSet<Command> running = new LinkedHashSet<>();
    private final ArrayDeque<Command> queued = new ArrayDeque<>();
    private final HashMap<Token, Command> requirements = new HashMap<>();
    private final ArrayList<Trigger> triggers = new ArrayList<>();
    private final ArrayList<SchedulerEventListener> listeners = new ArrayList<>();


    private static Scheduler instance;
    public static Scheduler getInstance() {
        if (instance == null) {
            instance = new Scheduler();
        }
        return instance;
    }

}
