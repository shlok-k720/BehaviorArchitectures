package com.rmsftc.cmd2.behavior;

/**
 * Where a command stands with the scheduler. {@link #UNKNOWN} and
 * {@link #FINISHED} are different: unknown means the scheduler has no
 * record of the command (never accepted, rejected, or forgotten by a
 * reset), finished means it was scheduled and has since ended.
 */
public enum CommandLifecycle {
    /** Accepted and waiting for its requirements to free up. */
    QUEUED,
    /** Actively ticking. */
    RUNNING,
    /** Paused by a conflicting command; will resume when free. */
    SUSPENDED,
    /** Was scheduled and has ended (naturally, interrupted, or cancelled). */
    FINISHED,
    /** The scheduler has no record of this command. */
    UNKNOWN
}
