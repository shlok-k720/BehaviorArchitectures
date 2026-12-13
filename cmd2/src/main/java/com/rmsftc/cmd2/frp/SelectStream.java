package com.rmsftc.cmd2.frp;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.scheduler.ComposedStreams;

import java.util.Map;
import java.util.function.Supplier;

/**
 * Runs one of several commands, chosen by a key evaluated when this
 * command initializes. All candidates are composed into this command and
 * their requirements are snapshot at construction — configure candidates
 * before composing them. If the key matches no candidate, this command
 * finishes immediately.
 */
public class SelectStream<K> extends Stream<Boolean> {
    private final Supplier<K> selector;
    private final Map<K, Command> options;
    private Command chosen;
    private boolean suspended;

    public SelectStream(Supplier<K> selector, Map<K, Command> options) {
        super("Select");
        this.selector = selector;
        this.options = options;
        completeWhen(v -> v);
        for (Command option : options.values()) {
            ComposedStreams.markComposed(option, getName());
            addRequirements(option.getRequirements().toArray(new Token[0]));
        }
    }

    @Override
    public void initialize() {
        super.initialize();
        suspended = false;
        chosen = options.get(selector.get());
        if (chosen != null) {
            chosen.initialize();
        }
    }

    @Override
    public void resume() {
        super.resume();
        if (suspended) {
            suspended = false;
            if (chosen != null) chosen.resume();
        }
    }

    @Override
    protected Boolean compute() {
        if (chosen == null) return true;
        return chosen.execute();
    }

    @Override
    public void end(EndCondition endCondition) {
        if (chosen == null) return;
        if (suspended && endCondition != EndCondition.SUSPENDED) {
            suspended = false;
            return;
        }
        suspended = endCondition == EndCondition.SUSPENDED;
        chosen.end(endCondition);
    }
}
