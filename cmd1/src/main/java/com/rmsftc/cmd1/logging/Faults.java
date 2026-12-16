package com.rmsftc.cmd1.logging;

/**
 * Fault hook for the cmd1 module: named problems (see {@link Fault})
 * raised where they happen, cleared when the module recovers. This is
 * the counting/active-state companion to {@link Log}'s event stream:
 * a rejection is both a WARN log line and a raised fault, so a driver
 * station line can say "COMMAND_REJECTED x3 (active)" instead of the team
 * scrolling log history.
 *
 * <p>Quiet by default: nothing happens until a sink is set. On a
 * robot, {@code manager.enableLogging(telemetry)} (or
 * {@code wireLogging()} / {@code wireFaults()}) wires this into the
 * ftc module's fault registry, readable as one telemetry line via
 * {@code Faults.telemetryLine()} there. Standalone, set a sink
 * yourself:
 *
 * <pre>
 * Faults.setSink(new Faults.Sink() {
 *     public void raise(Fault fault, String detail) { ... }
 *     public void clear(Fault fault) { ... }
 * });
 * </pre>
 *
 * <p>A sink that throws never breaks the caller: sink failures are
 * swallowed, because fault reporting must not take the robot down
 * with it.
 */
public final class Faults {

    /** Receives fault raises and clears. */
    public interface Sink {
        /** {@code fault} happened again; {@code detail} says what/why. */
        void raise(Fault fault, String detail);

        /** {@code fault} recovered; it is no longer active. */
        void clear(Fault fault);
    }

    private static volatile Sink sink = null;

    private Faults() {
    }

    /** Sets the sink faults go to. Pass null to restore silence. */
    public static void setSink(Sink sink) {
        Faults.sink = sink;
    }

    /** Raises {@code fault} with a human-readable detail. */
    public static void raise(Fault fault, String detail) {
        Sink current = sink;
        if (current == null || fault == null) {
            return;
        }
        try {
            current.raise(fault, detail == null ? "" : detail);
        } catch (RuntimeException ignored) {
            // One broken sink must not break the caller.
        }
    }

    /** Clears {@code fault}: it is no longer active. */
    public static void clear(Fault fault) {
        Sink current = sink;
        if (current == null || fault == null) {
            return;
        }
        try {
            current.clear(fault);
        } catch (RuntimeException ignored) {
            // One broken sink must not break the caller.
        }
    }
}
