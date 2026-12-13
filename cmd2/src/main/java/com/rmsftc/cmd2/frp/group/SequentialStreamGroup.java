package com.rmsftc.cmd2.frp.group;

import com.rmsftc.cmd2.command.Command;

import java.util.List;

/** Runs children one at a time, in order. Finishes when the last one does. */
public class SequentialStreamGroup extends StreamGroupBase {
    private int index = -1;

    public SequentialStreamGroup(Command... children) {
        super("Sequential", children);
    }

    /** List form: {@code new SequentialStreamGroup(stepList)}. */
    public SequentialStreamGroup(List<? extends Command> children) {
        super("Sequential", children);
    }

    @Override
    public void initialize() {
        super.initialize();
        index = -1;
        advance();
    }

    private void advance() {
        index++;
        if (index < children.size()) {
            initializeChild(children.get(index));
        }
    }

    @Override
    protected Boolean compute() {
        if (index >= children.size()) return true;
        if (executeChild(children.get(index))) {
            advance();
        }
        return done();
    }

    @Override
    public boolean done() {
        return index >= children.size();
    }
}
