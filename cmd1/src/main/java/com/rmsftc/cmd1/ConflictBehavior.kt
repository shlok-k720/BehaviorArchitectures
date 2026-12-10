package com.rmsftc.cmd1

/**
 * What happens to an *incoming* command when it needs a token held by a
 * running command at the **same** priority (Ivy's `ConflictBehavior`).
 * Conflicts with a higher-priority holder are governed by
 * [BlockedBehavior] instead, and a holder whose
 * [InterruptionBehavior] is [InterruptionBehavior.CANCEL_INCOMING] rejects
 * the incoming command regardless of this setting.
 */
enum class ConflictBehavior {
    /** The incoming command is rejected. */
    CANCEL,

    /** The incoming command takes over: the holder is interrupted (or
     * suspended, if it asked for that). This is the default, and matches
     * the behavior from before this setting existed. */
    OVERRIDE,

    /** The incoming command waits in the scheduler's queue and starts
     * automatically once its requirements are free. */
    QUEUE
}
