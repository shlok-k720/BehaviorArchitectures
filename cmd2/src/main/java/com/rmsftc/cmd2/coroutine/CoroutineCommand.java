package com.rmsftc.cmd2.coroutine;

import com.rmsftc.cmd2.command.Command;

import java.util.function.Consumer;

public abstract class CoroutineCommand implements Command {

    private final Coroutine coroutine;
    private final Consumer<Coroutine> coroutineConsumer;

    public CoroutineCommand(Consumer<Coroutine> coroutineConsumer) {
        this.coroutineConsumer = coroutineConsumer;
        this.coroutine = new Coroutine();
    }

    @Override
    public boolean execute() {
        coroutineConsumer.accept(coroutine);
        return !coroutine.isStillRunning();
    }

    protected Coroutine.Rule rule() {
        return coroutine.rule();
    }

    
}
