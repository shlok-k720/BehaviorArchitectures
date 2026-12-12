package com.rmsftc.cmd2.frp.group;

import com.rmsftc.cmd2.command.Command;

import java.util.ArrayList;
import java.util.List;
import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.behavior.EndCondition;

/** Runs all children at the same time. Finishes when every child has. */
public class ParallelStreamGroup extends StreamGroupBase {
    private final List<Command> suspendedChildren = new ArrayList<>();

    public ParallelStreamGroup(Command... children) {
        super("Parallel", children);
    }

    protected ParallelStreamGroup(String name, Command... children) {
        super(name, children);
    }

    @Override
    public void initialize() {
        suspendedChildren.clear();
        for (Command child : children) {
            initializeChild(child);
        }
    }

    @Override
    protected Boolean compute() {
        if (!suspendedChildren.isEmpty()) {
            resumeChildren(new ArrayList<>(suspendedChildren));
            suspendedChildren.clear();
        }
        for (Command child : snapshotRunningChildren()) {
            executeChild(child);
        }
        return done();
    }

    @Override
    public boolean done() {
        return runningChildCount() == 0 && suspendedChildren.isEmpty();
    }

    @Override
    public void end(EndCondition endCondition) {
        if (endCondition == EndCondition.SUSPENDED) {
            suspendedChildren.clear();
            suspendedChildren.addAll(snapshotRunningChildren());
        }
        super.end(endCondition);
    }
}
