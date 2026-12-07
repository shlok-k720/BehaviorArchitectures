package com.rmsftc.cmd2.tokens;

import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.command.InstantCommand;
import com.rmsftc.cmd2.command.LoopCommand;
import com.rmsftc.cmd2.command.group.ParallelCommandGroup;
import com.rmsftc.cmd2.command.group.SequentialCommandGroup;
import com.rmsftc.cmd2.coroutine.Coroutine;
import com.rmsftc.cmd2.coroutine.CoroutineCommand;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.function.Consumer;

public abstract class Mechanism implements Token {
    private Command defaultCommand = instant(() -> {});

    public Command getDefaultCommand() {
        return defaultCommand;
    }

    public abstract String getName();
    public void setDefaultCommand(Command command) {
        this.defaultCommand = command;
    }
    public Command run(Consumer<Coroutine> coroutine) {
        return new CoroutineCommand(coroutine) {};
    }
    public Command instant(Runnable runnable) {
        return new InstantCommand(runnable);
    }
    public Command loop(Runnable runnable) {
        return new LoopCommand(runnable);
    }
    public Command sequential(Command... commands) {
        return new SequentialCommandGroup(new ArrayList<>(Arrays.asList(commands)));
    }

    public Command parallel(Command... commands) {
        return new ParallelCommandGroup(new ArrayList<>(Arrays.asList(commands)));
    }
}
