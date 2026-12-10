package com.rmsftc.cmd2.command;

import com.rmsftc.cmd2.behavior.BlockedBehavior;
import com.rmsftc.cmd2.behavior.ConflictBehavior;
import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.behavior.InterruptionBehavior;
import com.rmsftc.cmd2.priority.Priority;
import com.rmsftc.cmd2.requirements.Token;

import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public class CommandBuilder {
    private String name = "CommandBuilder";
    private Runnable initialize = () -> {}, execute = () -> {};
    private BooleanSupplier isFinished = () -> true;
    private Consumer<EndCondition> end = end -> {};
    private Set<Token> requirements = new HashSet<>();
    private Priority priority = Priority.defaultPriority();
    private InterruptionBehavior interruptionBehavior = InterruptionBehavior.CANCEL_SELF;
    private BlockedBehavior blockedBehavior = BlockedBehavior.CANCEL;
    private ConflictBehavior conflictBehavior = ConflictBehavior.OVERRIDE;

    public CommandBuilder() {}

    public CommandBuilder setName(String name) {
        this.name = name;
        return this;
    }

    public CommandBuilder onInit(Runnable initialize) {
        this.initialize = initialize;
        return this;
    }

    public CommandBuilder onLoop(Runnable execute) {
        this.execute =execute;
        return this;
    }

    public CommandBuilder onStop(Consumer<EndCondition> end) {
        this.end = end;
        return this;
    }

    public CommandBuilder isDone(BooleanSupplier isFinished) {
        this.isFinished = isFinished;
        return this;
    }

    public CommandBuilder requiring(Set<Token> requirements) {
        this.requirements = requirements;
        return this;
    }

    public CommandBuilder priority(int priority) {
        this.priority = new Priority(priority);
        return this;
    }

    public CommandBuilder interruptionBehavior(InterruptionBehavior behavior) {
        this.interruptionBehavior = behavior;
        return this;
    }

    public CommandBuilder blockedBehavior(BlockedBehavior behavior) {
        this.blockedBehavior = behavior;
        return this;
    }

    public CommandBuilder conflictBehavior(ConflictBehavior behavior) {
        this.conflictBehavior = behavior;
        return this;
    }

    public Command build() {
        String name = this.name;
        Runnable initialize = this.initialize;
        Runnable execute = this.execute;
        BooleanSupplier isFinished = this.isFinished;
        Consumer<EndCondition> end = this.end;
        Set<Token> requirements = this.requirements;
        Priority priority = this.priority;
        BlockedBehavior blockedBehavior = this.blockedBehavior;
        ConflictBehavior conflictBehavior = this.conflictBehavior;
        InterruptionBehavior interruptionBehavior = this.interruptionBehavior;
        return new Command() {
            @Override
            public String getName() {
                return name;
            }

            @Override
            public void initialize() {
                initialize.run();
            }

            @Override
            public void execute() {
                execute.run();
            }

            @Override
            public boolean done() {
                return isFinished.getAsBoolean();
            }

            @Override
            public void end(EndCondition endCondition) {
               end.accept(endCondition);
            }

            @Override
            public Set<Token> getRequirements() {
                return requirements;
            }

            @Override
            public Priority priority() {
                return priority;
            }

            @Override
            public BlockedBehavior getBlockedBehavior() {
                return blockedBehavior;
            }

            @Override
            public ConflictBehavior getConflictBehavior() {
                return conflictBehavior;
            }

            @Override
            public InterruptionBehavior getInterruptionBehavior() {
                return interruptionBehavior;
            }
        };
    }
}
