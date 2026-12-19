package com.rmsftc.dataflow.logging;

/**
 * Which part of BehaviorArchitectures a log event came from: this
 * module's typed label for FTCUtils' Logger. There is no per-module
 * Log wrapper any more — this module logs straight to
 * {@code com.rmsftc.utils.logger.Logger} under this type, e.g.
 * {@code Logger.info(LogType.DATAFLOW, caption, message)}.
 *
 * <p>Quiet by default: Logger only delivers this type's DEBUG/INFO
 * events after it is opted in ({@code Logger.enableType(LogType.DATAFLOW)},
 * or on a robot {@code manager.enableLogging(telemetry, BAType.DATAFLOW)}
 * — the ftc module's BAType mirrors these values because the modules
 * cannot depend on ftc). WARN and ERROR always pass, so a quiet
 * configuration never hides a problem. Attach a sink with
 * {@code Logger.attachSink(...)} to receive events standalone.
 */
public enum LogType implements com.rmsftc.utils.logger.LogType {
    /** Dataflow runtime events. */
    DATAFLOW;

    @Override
    public String label() {
        return name();
    }
}
