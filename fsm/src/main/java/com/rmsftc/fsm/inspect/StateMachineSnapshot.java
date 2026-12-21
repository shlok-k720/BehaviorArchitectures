package com.rmsftc.fsm.inspect;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A state machine at one moment: whether it is running, which state is
 * current, every case in order, and any transition already requested but
 * not yet applied. Get one with {@code machine.snapshot()}
 * ({@link com.rmsftc.fsm.StateMachine#snapshot()}). Plain copy: reading it
 * never ticks or changes the machine.
 */
public final class StateMachineSnapshot {

    /** One case in the machine, in machine order. */
    public static final class CaseSnapshot {
        private final String state;
        private final String type;
        private final boolean current;

        public CaseSnapshot(String state, String type, boolean current) {
            this.state = state;
            this.type = type;
            this.current = current;
        }

        /** The case's state name. */
        public String getState() {
            return state;
        }

        /** Simple class name of the case object. */
        public String getType() {
            return type;
        }

        /** True for the case the machine is in right now. */
        public boolean isCurrent() {
            return current;
        }

        @Override
        public String toString() {
            return (current ? "* " : "  ") + state + " [" + type + "]";
        }
    }

    private final boolean running;
    private final boolean finished;
    private final String currentState;
    private final int currentIndex;
    private final String pendingState;
    private final boolean pendingAdvance;
    private final List<CaseSnapshot> cases;

    public StateMachineSnapshot(boolean running, boolean finished, String currentState,
                                int currentIndex, String pendingState, boolean pendingAdvance,
                                List<CaseSnapshot> cases) {
        this.running = running;
        this.finished = finished;
        this.currentState = currentState;
        this.currentIndex = currentIndex;
        this.pendingState = pendingState;
        this.pendingAdvance = pendingAdvance;
        this.cases = Collections.unmodifiableList(new ArrayList<>(cases));
    }

    /** True between {@code start()} and {@code stop()}/finish. */
    public boolean isRunning() {
        return running;
    }

    /** True when the machine is not running (never started, stopped, or ran past its last case) — same meaning as {@code StateMachine.isFinished()}. */
    public boolean isFinished() {
        return finished;
    }

    /** Current state name, or null when the machine is not running. */
    public String getCurrentState() {
        return currentState;
    }

    /** Index of the current case in {@link #getCases()}, or -1 when not running. */
    public int getCurrentIndex() {
        return currentIndex;
    }

    /**
     * State a transition was already requested to (applied on the next
     * {@code update()}), or null when no named transition is pending.
     */
    public String getPendingState() {
        return pendingState;
    }

    /** True when "advance to the next case" was requested but not yet applied. */
    public boolean isPendingAdvance() {
        return pendingAdvance;
    }

    /** Every case, in machine order; the current one has {@code isCurrent()}. */
    public List<CaseSnapshot> getCases() {
        return cases;
    }

    @Override
    public String toString() {
        return "StateMachine[running=" + running + ", current=" + currentState
                + ", cases=" + cases + "]";
    }
}
