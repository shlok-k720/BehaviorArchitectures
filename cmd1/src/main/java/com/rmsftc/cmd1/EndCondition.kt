package com.rmsftc.cmd1


/**
 * Why a command's [cmd.CommandImpl.end] is being called. Passed to `end()` so a
 * command can tell a natural finish apart from being cancelled.
 */
enum class EndCondition {
    /** The command finished on its own (its status reported not-running). */
    NATURALLY,

    /** The command was cancelled, lost a requirement conflict, or its parent
     * group/command was interrupted. */
    INTERRUPTED,

    /** The command lost a requirement conflict but asked to be suspended
     * ([InterruptionBehavior.SUSPEND_SELF]) instead of ended. It keeps its
     * state and resumes automatically when its requirements are free,
     * without `start()` running again. */
    SUSPENDED
}
