package com.rmsftc.actors.logging;

/**
 * Which part of BehaviorArchitectures a log event came from.
 * Typed labels, so filtering is by value, not by parsing
 * caption strings. The ftc module's {@code com.rmsftc.ftc.LogType}
 * has one value per module for opt-in filtering in
 * {@code enableLogging(telemetry, types...)}.
 */
public enum LogType {
    /** Actor system lifecycle, dead-letter, and supervision events. */
    ACTORS
}
