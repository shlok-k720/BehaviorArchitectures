package com.rmsftc.cmd2.inspect;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One requirement token: who holds it now, and which queued or suspended
 * commands are waiting for it. A requirement with waiters is a live
 * conflict — see {@link SchedulerSnapshot#getConflicts()}.
 */
public final class RequirementSnapshot {
    private final String token;
    private final String holder;
    private final List<String> waiters;

    public RequirementSnapshot(String token, String holder, List<String> waiters) {
        this.token = token;
        this.holder = holder;
        this.waiters = Collections.unmodifiableList(new ArrayList<>(waiters));
    }

    /** Token name. */
    public String getToken() {
        return token;
    }

    /** Name of the running command holding the token, or null if nobody does. */
    public String getHolder() {
        return holder;
    }

    /** Names of queued/suspended commands that need this token. */
    public List<String> getWaiters() {
        return waiters;
    }

    /** True when somebody holds the token and somebody else is waiting for it. */
    public boolean isConflict() {
        return holder != null && !waiters.isEmpty();
    }

    @Override
    public String toString() {
        return token + ": held by " + holder
                + (waiters.isEmpty() ? "" : ", wanted by " + waiters);
    }
}
