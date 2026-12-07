package com.rmsftc.cmd2.coroutine;

import com.rmsftc.cmd2.command.Command;

import java.util.Objects;
import java.util.function.Consumer;

public abstract class CoroutineCommand implements Command {

    private final Coroutine coroutine;
    private final Consumer<Coroutine> coroutineConsumer;
    private boolean finished;

    public CoroutineCommand(Consumer<Coroutine> coroutineConsumer) {
        this.coroutineConsumer = Objects.requireNonNull(coroutineConsumer, "coroutineConsumer");
        this.coroutine = new Coroutine();
    }

    @Override
    public boolean execute() {
        if (finished) {
            return true;
        }
        coroutineConsumer.accept(coroutine);
        finished = !coroutine.isStillRunning();
        return finished;
    }

    protected Rule rule() {
        return coroutine.rule();
    }

    @Override
    public boolean isGroup() {
        return false;
    }

}
