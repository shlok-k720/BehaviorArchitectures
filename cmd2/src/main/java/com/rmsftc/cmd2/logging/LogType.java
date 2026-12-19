package com.rmsftc.cmd2.logging;

/**
 * Which part of BehaviorArchitectures a log event came from: this
 * module's typed labels for FTCUtils' Logger. There is no per-module
 * Log wrapper any more — this module logs straight to
 * {@code com.rmsftc.utils.logger.Logger} under these types, e.g.
 * {@code Logger.info(LogType.CMD2, caption, message)}.
 *
 * <p>Quiet by default: Logger only delivers a type's DEBUG/INFO
 * events after it is opted in ({@code Logger.enableType(LogType.CMD2)},
 * or on a robot {@code manager.enableLogging(telemetry, BAType.CMD2)}
 * — the ftc module's BAType mirrors these values because the modules
 * cannot depend on ftc). WARN and ERROR always pass, so a quiet
 * configuration never hides a problem. Attach a sink with
 * {@code Logger.attachSink(...)} to receive events standalone.
 */
public enum LogType implements com.rmsftc.utils.logger.LogType {
    /** cmd2 stream scheduler lifecycle events. */
    CMD2,
    /** cmd2 text-script (DSL) parse and verb-registry events. */
    DSL;

    @Override
    public String label() {
        return name();
    }
}
