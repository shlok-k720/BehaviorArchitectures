package com.rmsftc.cmd2.logging;

/**
 * Which part of BehaviorArchitectures a log event came from.
 * Typed labels, so filtering is by value, not by parsing
 * caption strings. The ftc module's {@code com.rmsftc.ftc.LogType}
 * has one value per module for opt-in filtering in
 * {@code enableLogging(telemetry, types...)}.
 */
public enum LogType {
    /** cmd2 stream scheduler lifecycle events. */
    CMD2,
    /** cmd2 text-script (DSL) parse and verb-registry events. */
    DSL
}
