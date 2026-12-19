package com.rmsftc.ftc;

import com.rmsftc.utils.logger.LogType;

/**
 * Which part of BehaviorArchitectures a log event came from, for
 * filtering in {@code enableLogging(telemetry, types...)}: typed
 * labels, so opting a module's logs in or out is by value, not by
 * parsing caption strings.
 *
 * <p>Every module logs straight to FTCUtils' {@code Logger} under its
 * own {@code logging.LogType} (there is no per-module Log wrapper).
 * The modules cannot depend on this ftc module, so they cannot use
 * BAType themselves; each BAType value therefore mirrors one module
 * type, available from {@link #moduleType()}, and
 * {@code wireLogging}/{@code enableLogging} enable both the BAType
 * value and its module type directly in Logger's filter.
 *
 * <p>Logging is quiet by default. {@code manager.enableLogging(telemetry)}
 * sends only WARN and ERROR events (from every type) plus untagged
 * {@code UTILITY} events to telemetry, so the driver station is not
 * flooded with lifecycle chatter. Pass the types you want to watch to
 * also get their INFO/DEBUG events:
 *
 * <pre>
 * // Java and Kotlin alike:
 * manager.enableLogging(telemetry, BAType.CMD2, BAType.GOAP);
 * </pre>
 */
public enum BAType implements LogType {
    /** cmd1 scheduler and command lifecycle events. */
    CMD1(com.rmsftc.cmd1.logging.LogType.CMD1),
    /** cmd2 stream scheduler lifecycle events. */
    CMD2(com.rmsftc.cmd2.logging.LogType.CMD2),
    /** State-machine lifecycle events. */
    FSM(com.rmsftc.fsm.logging.LogType.FSM),
    /** Behavior-tree node lifecycle events. */
    TREES(com.rmsftc.bttree.logging.LogType.TREES),
    /** Dataflow runtime events. */
    DATAFLOW(com.rmsftc.dataflow.logging.LogType.DATAFLOW),
    /** Actor system lifecycle, dead-letter, and supervision events. */
    ACTORS(com.rmsftc.actors.logging.LogType.ACTORS),
    /** GOAP agent goal, plan, and action events. */
    GOAP(com.rmsftc.goap.logging.LogType.GOAP),
    /** cmd2 text-script (DSL) parse and verb-registry events. */
    DSL(com.rmsftc.cmd2.logging.LogType.DSL),
    /** This module: manager, converter, and OpMode lifecycle events. */
    FTC(null);

    private final LogType moduleType;

    BAType(LogType moduleType) {
        this.moduleType = moduleType;
    }

    /**
     * The module {@code logging.LogType} this value mirrors — the type
     * the module's events actually carry in Logger. {@link #FTC}
     * mirrors itself.
     */
    public LogType moduleType() {
        return moduleType != null ? moduleType : this;
    }

    @Override
    public String label() {
        return name();
    }
}
