package com.rmsftc.cmd2.logging;

/**
 * A named fault this module can raise: a problem worth counting and
 * showing as active until it clears, not just a log line. Typed, so
 * wiring and filtering are by value, not by parsing strings. The ftc
 * module maps these to its BAFault registry; standalone, set a sink
 * on {@link Faults}.
 */
public enum Fault {
    /** A command was refused by the cmd2 stream scheduler (already running, or blocked by a holder). Cleared by the next command the scheduler accepts. */
    COMMAND_REJECTED
}
