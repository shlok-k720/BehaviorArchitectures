package com.rmsftc.cmd2.group;

import com.rmsftc.cmd2.command.Command;

/**
 * Runs all children at the same time. Finishes when the first child does;
 * the rest are interrupted.
 */
public class ParallelRaceGroup extends ParallelCommandGroup {
    public ParallelRaceGroup(Command... children) {
        super("Race", children);
    }

    @Override
    public boolean done() {
        return runningChildCount() < children.size();
    }
}
