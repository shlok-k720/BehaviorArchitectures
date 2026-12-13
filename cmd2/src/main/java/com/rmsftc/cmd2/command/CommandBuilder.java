package com.rmsftc.cmd2.command;

import com.rmsftc.cmd2.behavior.BlockedBehavior;
import com.rmsftc.cmd2.behavior.ConflictBehavior;
import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.behavior.InterruptionBehavior;
import com.rmsftc.cmd2.frp.StreamBuilder;
import com.rmsftc.cmd2.priority.Priority;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.validation.Validate;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Builds a plain {@link CommandBase} from lifecycle lambdas. For the FRP
 * style, use {@link StreamBuilder} instead.
 *
 * <pre>
 * CommandBase spinUp = new CommandBuilder()
 *         .named("spinup")
 *         .requiring(shooter)
 *         .onLoop(shooter::spinUp)
 *         .isDone(shooter::atSpeed)
 *         .build();
 * </pre>
 *
 * {@link #requiring} accumulates: call it as many times as you like and
 * the built command claims every token named.
 */
public class CommandBuilder {
    private String name = "CommandBuilder";
    private Runnable initialize = () -> {}, execute = () -> {};
    private BooleanSupplier isFinished = () -> true;
    private Consumer<EndCondition> end = end -> {};
    private final Set<Token> requirements = new HashSet<>();
    private Priority priority = Priority.defaultPriority();
    private InterruptionBehavior interruptionBehavior = InterruptionBehavior.CANCEL_SELF;
    private BlockedBehavior blockedBehavior = BlockedBehavior.CANCEL;
    private ConflictBehavior conflictBehavior = ConflictBehavior.OVERRIDE;

    public CommandBuilder() {}

    /** Name for the built command. */
    public CommandBuilder named(String name) {
        this.name = Validate.name(name, "CommandBuilder named name");
        return this;
    }

    /**
     * @deprecated use {@link #named(String)} — same behavior, name that
     * matches the other builders. Kept working for existing call sites.
     */
    @Deprecated
    public CommandBuilder setName(String name) {
        return named(name);
    }

    public CommandBuilder onInit(Runnable initialize) {
        this.initialize = Validate.notNull(initialize, "CommandBuilder onInit initialize");
        return this;
    }

    public CommandBuilder onLoop(Runnable execute) {
        this.execute = Validate.notNull(execute, "CommandBuilder onLoop execute");
        return this;
    }

    public CommandBuilder onStop(Consumer<EndCondition> end) {
        this.end = Validate.notNull(end, "CommandBuilder onStop end");
        return this;
    }

    public CommandBuilder isDone(BooleanSupplier isFinished) {
        this.isFinished = Validate.notNull(isFinished, "CommandBuilder isDone isFinished");
        return this;
    }

    /**
     * Tokens the built command claims. <b>Accumulates</b> across calls
     * (it used to replace, silently dropping earlier tokens):
     * {@code .requiring(arm).requiring(drive)} claims both.
     */
    public CommandBuilder requiring(Token... requirements) {
        for (Token token : Validate.noNulls(requirements, "CommandBuilder requiring tokens")) {
            this.requirements.add(token);
        }
        return this;
    }

    /** Collection form of {@link #requiring(Token...)}. Accumulates. */
    public CommandBuilder requiring(Collection<? extends Token> requirements) {
        Validate.noNulls(requirements, "CommandBuilder requiring tokens");
        this.requirements.addAll(requirements);
        return this;
    }

    public CommandBuilder priority(int priority) {
        this.priority = new Priority(priority);
        return this;
    }

    public CommandBuilder interruptionBehavior(InterruptionBehavior behavior) {
        this.interruptionBehavior = Validate.notNull(
                behavior, "CommandBuilder interruptionBehavior behavior");
        return this;
    }

    public CommandBuilder blockedBehavior(BlockedBehavior behavior) {
        this.blockedBehavior = Validate.notNull(
                behavior, "CommandBuilder blockedBehavior behavior");
        return this;
    }

    public CommandBuilder conflictBehavior(ConflictBehavior behavior) {
        this.conflictBehavior = Validate.notNull(
                behavior, "CommandBuilder conflictBehavior behavior");
        return this;
    }

    public CommandBase<?> build() {
        BuiltCommand command = new BuiltCommand(name, initialize, execute,
                isFinished, end);
        command.addRequirements(requirements.toArray(new Token[0]));
        command.withPriority(priority.getValue());
        command.withInterruptionBehavior(interruptionBehavior);
        command.withConflictBehavior(conflictBehavior);
        command.withBlockedBehavior(blockedBehavior);
        return command;
    }

    private static final class BuiltCommand extends CommandBase<BuiltCommand> {
        private final Runnable initialize;
        private final Runnable execute;
        private final BooleanSupplier isFinished;
        private final Consumer<EndCondition> end;

        BuiltCommand(String name, Runnable initialize, Runnable execute,
                     BooleanSupplier isFinished, Consumer<EndCondition> end) {
            super(name);
            this.initialize = initialize;
            this.execute = execute;
            this.isFinished = isFinished;
            this.end = end;
        }

        @Override
        public void initialize() {
            initialize.run();
        }

        @Override
        protected void loop() {
            execute.run();
        }

        @Override
        public boolean done() {
            return isFinished.getAsBoolean();
        }

        @Override
        public void end(EndCondition condition) {
            end.accept(condition);
        }
    }
}
