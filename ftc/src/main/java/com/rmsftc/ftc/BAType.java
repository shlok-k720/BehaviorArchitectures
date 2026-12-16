package com.rmsftc.ftc;

import com.rmsftc.utils.logger.LogType;

/**
 * Which part of BehaviorArchitectures a log event came from, for
 * filtering: typed labels, so opting a module's logs in or out is by
 * value, not by parsing caption strings. Implements FTCUtils'
 * {@link LogType}, so these values work directly with
 * {@code Logger.enableType(BAType.CMD2)} and friends.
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
 *
 * <p>Each module also has its own {@code logging.LogType} with just its
 * own value(s) (cmd2 has {@code CMD2} and {@code DSL}), because the
 * standalone modules cannot depend on this module or on FTCUtils. The
 * wiring in {@link ArchitectureManager} translates module events to
 * these types, so on a robot this enum is the one to filter by.
 */
public enum BAType implements LogType {
    /** cmd1 scheduler and command lifecycle events. */
    CMD1,
    /** cmd2 stream scheduler lifecycle events. */
    CMD2,
    /** State-machine lifecycle events. */
    FSM,
    /** Behavior-tree node lifecycle events. */
    TREES,
    /** Dataflow runtime events. */
    DATAFLOW,
    /** Actor system lifecycle, dead-letter, and supervision events. */
    ACTORS,
    /** GOAP agent goal, plan, and action events. */
    GOAP,
    /** cmd2 text-script (DSL) parse and verb-registry events. */
    DSL,
    /** This module: manager, converter, and OpMode lifecycle events. */
    FTC;

    @Override
    public String label() {
        return name();
    }
}
