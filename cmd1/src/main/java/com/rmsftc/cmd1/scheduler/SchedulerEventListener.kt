package com.rmsftc.cmd1.scheduler

import com.rmsftc.cmd1.cmd.Command

/**
 * Observes scheduler lifecycle events (WPILib v3's `SchedulerEvent` idea,
 * without any telemetry transport). Register with
 * [Scheduler.addEventListener]. All methods are no-ops by default.
 */
interface SchedulerEventListener {
    /** A command was accepted and started running. */
    fun onScheduled(command: Command) {}

    /** A command finished on its own. */
    fun onFinished(command: Command) {}

    /** A running command was ended because another command took its
     * requirements (a conflict loss). Explicit cancels report through
     * [onCancelled] instead. */
    fun onInterrupted(command: Command) {}

    /** A command was explicitly cancelled through [Scheduler.cancel]. */
    fun onCancelled(command: Command) {}

    /** A running command was suspended after losing a requirement conflict
     * (its interruption behavior is
     * [com.rmsftc.cmd1.InterruptionBehavior.SUSPEND_SELF]). */
    fun onSuspended(command: Command) {}

    /** A suspended command resumed because its requirements freed up. */
    fun onResumed(command: Command) {}
}
