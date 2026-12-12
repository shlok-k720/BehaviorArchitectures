package com.rmsftc.cmd2.frp;

import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.scheduler.ComposedCommands;

import java.util.Map;
import java.util.function.Supplier;
import com.rmsftc.cmd2.requirements.Token;

/**
 * Runs one of several commands, chosen by a key evaluated when this
 * command initializes. All candidates are composed into this command.
 */
public class SelectStream<K> extends Stream<Boolean> {
    private final Supplier<K> selector;
    private final Map<K, Command> options;
    private Command chosen;

    public SelectStream(Supplier<K> selector, Map<K, Command> options) {
        super("Select");
        this.selector = selector;
        this.options = options;
        for (Command option : options.values()) {
            ComposedCommands.markComposed(option, getName());
            addRequirements(option.getRequirements()
                    .toArray(new Token[0]));
        }
    }

    @Override
    public void initialize() {
        chosen = options.get(selector.get());
        if (chosen != null) {
            chosen.initialize();
        }
    }

    @Override
    protected Boolean compute() {
        if (chosen == null) return true;
        return chosen.execute() || chosen.done();
    }

    @Override
    public boolean done() {
        return get();
    }

    @Override
    public void end(EndCondition endCondition) {
        if (chosen != null) {
            chosen.end(endCondition);
        }
    }
}
