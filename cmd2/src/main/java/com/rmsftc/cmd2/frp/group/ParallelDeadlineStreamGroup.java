package com.rmsftc.cmd2.frp.group;

import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.validation.Validate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Runs all children at the same time. Finishes when the deadline child
 * does; the rest are interrupted.
 */
public class ParallelDeadlineStreamGroup extends ParallelStreamGroup {
    private final Command deadline;

    public ParallelDeadlineStreamGroup(Command deadline, Command... others) {
        super("Deadline", concat(deadline,
                Arrays.asList(Validate.noNulls(others, "Deadline others"))));
        this.deadline = deadline;
    }

    /** List form: {@code new ParallelDeadlineStreamGroup(deadline, others)}. */
    public ParallelDeadlineStreamGroup(Command deadline,
                                       List<? extends Command> others) {
        super("Deadline", concat(deadline, others));
        this.deadline = deadline;
    }

    private static List<Command> concat(Command first,
                                        List<? extends Command> rest) {
        Validate.notNull(first, "Deadline deadline");
        Validate.noNulls(rest, "Deadline others");
        List<Command> all = new ArrayList<>();
        all.add(first);
        all.addAll(rest);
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
