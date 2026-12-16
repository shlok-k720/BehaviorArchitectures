package com.rmsftc.ftc;

import java.util.Set;

/**
 * Where named {@link BAFault}s are counted and tracked as
 * active/cleared. {@link Faults} holds the registry in use and
 * delegates to it; the default implementation is in-memory and
 * silent.
 *
 * <p>The default implementation adapts FTCUtils' fault registry
 * ({@code Logger.faults()}: named faults, counts, active/cleared,
 * one summary line). This small local interface keeps the typed
 * {@link BAFault} surface stable and lets tests (or a team with its
 * own registry) swap the implementation via
 * {@link Faults#setRegistry(FaultRegistry)} without touching module
 * wiring or call sites.
 *
 * <p>Implementations must be safe to call from the OpMode loop and
 * from any thread a crash handler runs on, and must never throw into
 * the caller for a null/unknown fault: fault reporting must not take
 * the robot down with it.
 */
public interface FaultRegistry {

    /** {@code fault} happened again; {@code detail} says what/why. */
    void raise(BAFault fault, String detail);

    /** {@code fault} recovered; it is no longer active. Count stays. */
    void clear(BAFault fault);

    /** How many times {@code fault} has raised since the last reset. */
    long count(BAFault fault);

    /** Whether {@code fault} is currently active (raised, not cleared). */
    boolean isActive(BAFault fault);

    /** The faults currently active (a copy; empty when all clear). */
    Set<BAFault> activeFaults();

    /** Detail of the most recent raise of {@code fault}, or "" if none. */
    String lastDetail(BAFault fault);

    /**
     * One line for telemetry, e.g.
     * {@code faults: GOAP_NO_PLAN x3 (active), CMD2_COMMAND_REJECTED x1},
     * or {@code faults: none} when nothing has raised since reset.
     */
    String telemetryLine();

    /** Forgets every count, active flag, and detail. */
    void reset();
}
