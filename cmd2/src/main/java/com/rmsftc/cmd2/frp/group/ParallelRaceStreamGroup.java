package com.rmsftc.cmd2.frp.group;

import com.rmsftc.cmd2.command.Command;

/**
 * Runs all children at the same time. Finishes when the first child does;
 * the rest are interrupted.
 */
public class ParallelRaceStreamGroup extends ParallelStreamGroup {
    public ParallelRaceStreamGroup(Command... children) {
        super("Race", children);
    }

    @Override
    public boolean done() {
        return runningChildCount() < children.size();
    }
}
