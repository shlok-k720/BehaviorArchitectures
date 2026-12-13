package com.rmsftc.cmd2.frp;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.scheduler.ComposedStreams;
import com.rmsftc.cmd2.validation.Validate;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Runs one of several commands, chosen by a key evaluated when this
 * command initializes. All candidates are composed into this command and
 * their requirements are snapshot at construction — configure candidates
 * before composing them. If the key matches no candidate, the default
 * command runs if one was given, otherwise this command finishes
 * immediately.
 *
 * <p>Prefer {@link SelectBuilder} (via {@code Streams.selectBuilder(...)})
 * over building the options map by hand: it checks duplicate keys and
 * missing pieces when you build, not when the auto starts.
 */
public class SelectStream<K> extends Stream<Boolean> {
    private final Supplier<K> selector;
    private final Map<K, Command> options;
    private final Command defaultCommand;
    private Command chosen;
    private boolean suspended;

    public SelectStream(Supplier<K> selector, Map<K, Command> options) {
        this(selector, options, null);
    }

    /**
     * @param defaultCommand run when the selector key matches no option;
     *                       may be null, meaning "finish immediately"
     */
    public SelectStream(Supplier<K> selector, Map<K, Command> options,
                        Command defaultCommand) {
        super("Select");
        this.selector = Validate.notNull(selector, "SelectStream selector");
        Validate.notNull(options, "SelectStream options");
        this.options = new HashMap<>();
        for (Map.Entry<K, Command> entry : options.entrySet()) {
            if (entry.getKey() == null) {
                throw new IllegalArgumentException(
                        "SelectStream options has a null key; use a real key"
                                + " (an enum value or a name) for every option,"
                                + " and otherwise(...) for the fallback");
            }
            if (entry.getValue() == null) {
                throw new IllegalArgumentException(
                        "SelectStream option for key '" + entry.getKey()
                                + "' is null; pass a real command for that key"
                                + " or remove the entry");
            }
            this.options.put(entry.getKey(), entry.getValue());
        }
        this.defaultCommand = defaultCommand;
        completeWhen(v -> v);
        for (Command option : this.options.values()) {
            ComposedStreams.markComposed(option, getName());
            addRequirements(option.getRequirements().toArray(new Token[0]));
        }
        if (defaultCommand != null) {
            ComposedStreams.markComposed(defaultCommand, getName());
            addRequirements(defaultCommand.getRequirements().toArray(new Token[0]));
        }
    }

    @Override
    public void initialize() {
        super.initialize();
        suspended = false;
        chosen = options.get(selector.get());
        if (chosen == null) {
            chosen = defaultCommand;
        }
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
