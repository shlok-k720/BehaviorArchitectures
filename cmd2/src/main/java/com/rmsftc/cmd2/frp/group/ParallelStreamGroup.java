package com.rmsftc.cmd2.frp.group;

import com.rmsftc.cmd2.command.Command;

import java.util.List;

/** Runs all children at the same time. Finishes when every child has. */
public class ParallelStreamGroup extends StreamGroupBase {

    public ParallelStreamGroup(Command... children) {
        super("Parallel", children);
    }

    /** List form: {@code new ParallelStreamGroup(stepList)}. */
    public ParallelStreamGroup(List<? extends Command> children) {
        super("Parallel", children);
    }

    protected ParallelStreamGroup(String name, Command... children) {
        super(name, children);
    }

    protected ParallelStreamGroup(String name, List<? extends Command> children) {
        super(name, children);
    }

    @Override
    public void initialize() {
        super.initialize();
        for (Command child : children) {
            initializeChild(child);
        }
    }

    @Override
    protected Boolean compute() {
        for (Command child : snapshotRunningChildren()) {
            executeChild(child);
        }
        return done();
    }

    @Override
    public boolean done() {
        return runningChildCount() == 0 && suspendedChildCount() == 0;
    }
}
