package com.rmsftc.ftc;

/**
 * A named fault BehaviorArchitectures can raise: a problem worth
 * counting and showing as active until it clears, not just a log
 * line. Typed labels, like {@link BAType}, so wiring and filtering
 * are by value, not by parsing strings.
 *
 * <p>Each standalone module raises its own {@code logging.Fault};
 * {@code manager.enableLogging(telemetry)} (or {@code wireLogging()}
 * / {@code wireFaults()}) maps them onto these values in the
 * {@link Faults} registry. Read the registry as one telemetry line:
 *
 * <pre>
 * telemetry.addData("Faults", Faults.telemetryLine());
 * // faults: GOAP_NO_PLAN x3 (active), CMD2_COMMAND_REJECTED x1
 * </pre>
 *
 * <p>Quiet by default: only transitions log (WARN on becoming
 * active, INFO on clearing), never one line per raise. The registry
 * is for the count and the active/cleared state.
 */
public enum BAFault {
    /** A cmd1 scheduler refused a command. Cleared by the next accept. */
    CMD1_COMMAND_REJECTED,
    /** The cmd2 stream scheduler refused a command. Cleared by the next accept. */
    CMD2_COMMAND_REJECTED,
    /** An actor message went to dead letters. Cleared on actor-system reset. */
    ACTOR_DEAD_LETTER,
    /** GOAP found no plan for the active goal. Cleared by a plan/goal change. */
    GOAP_NO_PLAN,
    /** A manager loop tick ran over its threshold. Cleared by an on-time loop. */
    LOOP_OVERRUN,
    /** An uncaught exception reached the crash-capture handler. */
    CRASH;

    /** Short label for this fault, as shown in the telemetry line. */
    public String label() {
        return name();
    }
}
