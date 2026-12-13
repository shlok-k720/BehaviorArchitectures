package com.rmsftc.cmd2.frp.group;

import com.rmsftc.cmd2.command.Command;

/**
 * Runs all children at the same time. Finishes when the deadline child
 * does; the rest are interrupted.
 */
public class ParallelDeadlineStreamGroup extends ParallelStreamGroup {
    private final Command deadline;

    public ParallelDeadlineStreamGroup(Command deadline, Command... others) {
        super("Deadline", concat(deadline, others));
        this.deadline = deadline;
    }

    private static Command[] concat(Command first, Command[] rest) {
        Command[] all = new Command[rest.length + 1];
        all[0] = first;
        System.arraycopy(rest, 0, all, 1, rest.length);
        return all;
    }

    @Override
    public boolean done() {
        return suspendedChildCount() == 0
                && ((!isChildRunning(deadline)
                        && runningChildCount() < children.size())
                        || runningChildCount() == 0);
    }
}
