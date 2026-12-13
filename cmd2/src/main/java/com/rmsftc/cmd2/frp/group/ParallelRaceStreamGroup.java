package com.rmsftc.cmd2.frp.group;

import com.rmsftc.cmd2.command.Command;

import java.util.List;

/**
 * Runs all children at the same time. Finishes when the first child does;
 * the rest are interrupted. An empty race finishes immediately.
 */
public class ParallelRaceStreamGroup extends ParallelStreamGroup {
    public ParallelRaceStreamGroup(Command... children) {
        super("Race", children);
    }

    /** List form: {@code new ParallelRaceStreamGroup(stepList)}. */
    public ParallelRaceStreamGroup(List<? extends Command> children) {
        super("Race", children);
    }

    @Override
    public boolean done() {
        return children.isEmpty()
                || (suspendedChildCount() == 0
                        && runningChildCount() < children.size());
    }
}
