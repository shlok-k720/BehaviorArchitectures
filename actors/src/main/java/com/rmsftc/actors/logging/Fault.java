package com.rmsftc.actors.logging;

/**
 * A named fault this module can raise: a problem worth counting and
 * showing as active until it clears, not just a log line. Typed, so
 * wiring and filtering are by value, not by parsing strings. The ftc
 * module maps these to its BAFault registry; standalone, set a sink
 * on {@link Faults}.
 */
public enum Fault {
    /** A message went to dead letters (unknown/stopped recipient, or a handler threw). Cleared when the actor system resets. */
    DEAD_LETTER
}
