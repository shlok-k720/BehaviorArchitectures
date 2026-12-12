package com.rmsftc.cmd2.frp.group;

import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.command.Command;
import java.util.Collections;

/** Runs children one at a time, in order. Finishes when the last one does. */
public class SequentialStreamGroup extends StreamGroupBase {
    private int index = -1;

    public SequentialStreamGroup(Command... children) {
        super("Sequential", children);
    }

    @Override
    public void initialize() {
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
        if (!isChildRunning(children.get(index))) {
            // Resumed after suspend: the child was ended with SUSPENDED and
            // untracked; re-track it without re-initializing.
            resumeChildren(Collections.singletonList(children.get(index)));
        }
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
