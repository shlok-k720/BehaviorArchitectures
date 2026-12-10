package com.rmsftc.cmd2.command;

import com.rmsftc.cmd2.behavior.BlockedBehavior;
import com.rmsftc.cmd2.behavior.ConflictBehavior;
import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.behavior.InterruptionBehavior;
import com.rmsftc.cmd2.priority.Priority;
import com.rmsftc.cmd2.requirements.Token;
import java.util.Set;

public interface Command {
    String getName();
    void initialize();
    void execute();

    boolean done();

    void end(EndCondition endCondition);

    Set<Token> getRequirements();

    Priority priority();

    BlockedBehavior getBlockedBehavior();
    ConflictBehavior getConflictBehavior();
    InterruptionBehavior getInterruptionBehavior();

    static CommandBuilder builder() {
        return new CommandBuilder();
    }

    Command NOOP = builder().build();
}
