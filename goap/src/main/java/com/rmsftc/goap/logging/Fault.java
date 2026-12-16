package com.rmsftc.goap.logging;

/**
 * A named fault this module can raise: a problem worth counting and
 * showing as active until it clears, not just a log line. Typed, so
 * wiring and filtering are by value, not by parsing strings. The ftc
 * module maps these to its BAFault registry; standalone, set a sink
 * on {@link Faults}.
 */
public enum Fault {
    /** The planner found no plan for the active goal. Cleared by the next successful plan, goal change, or goal reached. */
    NO_PLAN
}
