package com.rmsftc.actors.inspect;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One actor at one moment: mailbox depth, stashed messages, processed and
 * failure counts, supervision, and children. Part of an
 * {@link ActorSystemSnapshot}; also available directly with
 * {@code actor.snapshot()}. Plain copy: reading it never ticks or
 * messages the actor.
 *
 * <p>Message contents are deliberately not shown — only counts. A mailbox
 * can hold anything, and printing it from a dashboard thread while the
 * OpMode loop mutates it would be both racy and a privacy leak in logs.
 */
public final class ActorSnapshot {
    private final String name;
    private final String type;
    private final boolean stopped;
    private final int pendingMessages;
    private final int stashedMessages;
    private final long messagesProcessed;
    private final long failures;
    private final String mailboxType;
    private final String supervisionStrategy;
    private final int behaviorDepth;
    private final int timerCount;
    private final List<String> children;
    private final boolean supervisor;
    private final List<String> supervisedChildren;
    private final int restarts;
    private final boolean autoRestart;

    public ActorSnapshot(String name, String type, boolean stopped,
                         int pendingMessages, int stashedMessages,
                         long messagesProcessed, long failures,
                         String mailboxType, String supervisionStrategy,
                         int behaviorDepth, int timerCount, List<String> children,
                         boolean supervisor, List<String> supervisedChildren,
                         int restarts, boolean autoRestart) {
        this.name = name;
        this.type = type;
        this.stopped = stopped;
        this.pendingMessages = pendingMessages;
        this.stashedMessages = stashedMessages;
        this.messagesProcessed = messagesProcessed;
        this.failures = failures;
        this.mailboxType = mailboxType;
        this.supervisionStrategy = supervisionStrategy;
        this.behaviorDepth = behaviorDepth;
        this.timerCount = timerCount;
        this.children = Collections.unmodifiableList(new ArrayList<>(children));
        this.supervisor = supervisor;
        this.supervisedChildren =
                Collections.unmodifiableList(new ArrayList<>(supervisedChildren));
        this.restarts = restarts;
        this.autoRestart = autoRestart;
    }

    public String getName() {
        return name;
    }

    /** Simple class name, e.g. {@code Supervisor}. */
    public String getType() {
        return type;
    }

    public boolean isStopped() {
        return stopped;
    }

    /** Messages waiting in the mailbox. */
    public int getPendingMessages() {
        return pendingMessages;
    }

    /** Messages put aside with {@code stash()}. */
    public int getStashedMessages() {
        return stashedMessages;
    }

    /** Messages handled since spawn (restarts do not reset this). */
    public long getMessagesProcessed() {
        return messagesProcessed;
    }

    /** Handler failures since spawn. */
    public long getFailures() {
        return failures;
    }

    /** Mailbox implementation, e.g. {@code FifoMailbox} or {@code PriorityMailbox}. */
    public String getMailboxType() {
        return mailboxType;
    }

    /** What a throwing handler does, e.g. {@code RESUME} or {@code RESTART}. */
    public String getSupervisionStrategy() {
        return supervisionStrategy;
    }

    /** Stacked behaviors from {@code become}/{@code becomeStacked}; 0 = default handler. */
    public int getBehaviorDepth() {
        return behaviorDepth;
    }

    /** Live timers scheduled with {@code scheduleOnce}/{@code schedulePeriodic}. */
    public int getTimerCount() {
        return timerCount;
    }

    /** Names of child actors spawned with {@code spawnChild}. */
    public List<String> getChildren() {
        return children;
    }

    /** True when this actor is a {@code Supervisor}. */
    public boolean isSupervisor() {
        return supervisor;
    }

    /** Supervised child names; empty unless {@link #isSupervisor()}. */
    public List<String> getSupervisedChildren() {
        return supervisedChildren;
    }

    /** Child restarts this supervisor has done; -1 unless {@link #isSupervisor()}. */
    public int getRestarts() {
        return restarts;
    }

    /** Whether this supervisor restarts failed children on its own. */
    public boolean isAutoRestart() {
        return autoRestart;
    }

    @Override
    public String toString() {
        return name + " pending=" + pendingMessages + " stashed=" + stashedMessages
                + " processed=" + messagesProcessed + " failures=" + failures
                + (stopped ? " STOPPED" : "");
    }
}
