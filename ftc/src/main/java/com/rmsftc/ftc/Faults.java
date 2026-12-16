package com.rmsftc.ftc;

import com.rmsftc.utils.logger.Logger;

import java.util.EnumSet;
import java.util.Set;

/**
 * The fault registry BehaviorArchitectures raises into: named
 * {@link BAFault}s with counts and active/cleared state, readable as
 * one telemetry line. Scheduler rejections (cmd1/cmd2), actor dead
 * letters, and GOAP no-plan raise here once logging is wired
 * ({@code manager.enableLogging(telemetry)}, {@code wireLogging()},
 * or {@code wireFaults()} alone); loop overruns and captured crashes
 * raise here too.
 *
 * <pre>
 * // Java and Kotlin alike, once per loop or on the driver station:
 * telemetry.addData("Faults", Faults.telemetryLine());
 * </pre>
 *
 * <p>Quiet by default: only fault transitions log (WARN when a fault
 * becomes active, INFO when it clears — FTCUtils' registry behavior),
 * never one line per raise, and nothing is shown until you ask for
 * the line. {@link ArchitecturalOpMode} resets the registry at
 * OpMode init, so counts are per-OpMode-run; standalone manager use
 * should call {@link #reset()} at the same point. Note the default
 * registry is FTCUtils' shared {@code Logger.faults()}, so reset
 * also forgets faults your own code raised there.
 *
 * <p>Storage is FTCUtils' fault registry behind the small
 * {@link FaultRegistry} interface, so tests (or a team registry) can
 * swap it via {@link #setRegistry} without touching call sites. The
 * same faults are visible in FTCUtils' own summary line,
 * {@code Logger.faults().summary()}.
 */
public final class Faults {

    private static final FaultRegistry DEFAULT = new FtcFaultRegistryAdapter();
    private static volatile FaultRegistry registry = DEFAULT;

    private Faults() {
    }

    /** The registry currently in use. */
    public static FaultRegistry registry() {
        return registry;
    }

    /**
     * Swaps the registry (the FTCUtils adapter point; also for
     * tests). Pass null to restore the default in-memory registry.
     * The swapped-out registry keeps its counts; the new one starts
     * with whatever it already holds.
     */
    public static void setRegistry(FaultRegistry registry) {
        Faults.registry = registry != null ? registry : DEFAULT;
    }

    /** Raises {@code fault} with a human-readable detail. */
    public static void raise(BAFault fault, String detail) {
        if (fault != null) {
            registry.raise(fault, detail == null ? "" : detail);
        }
    }

    /** Clears {@code fault}: no longer active. Its count stays. */
    public static void clear(BAFault fault) {
        if (fault != null) {
            registry.clear(fault);
        }
    }

    /** How many times {@code fault} has raised since the last reset. */
    public static long count(BAFault fault) {
        return fault == null ? 0 : registry.count(fault);
    }

    /** Whether {@code fault} is currently active. */
    public static boolean isActive(BAFault fault) {
        return fault != null && registry.isActive(fault);
    }

    /** The faults currently active (a copy). */
    public static Set<BAFault> activeFaults() {
        return registry.activeFaults();
    }

    /** Detail of the most recent raise of {@code fault}, or "". */
    public static String lastDetail(BAFault fault) {
        return fault == null ? "" : registry.lastDetail(fault);
    }

    /**
     * One telemetry line: {@code faults: none}, or each raised fault
     * as {@code NAME xCount} plus {@code (active)} while active, in
     * {@link BAFault} declaration order.
     */
    public static String telemetryLine() {
        return registry.telemetryLine();
    }

    /** Forgets every count, active flag, and detail. */
    public static void reset() {
        registry.reset();
    }

    /**
     * Default registry: an adapter over FTCUtils' shared fault
     * registry ({@code Logger.faults()}), keyed by
     * {@link BAFault#label()}. Counts, active/cleared, details, and
     * transition logging are FTCUtils'; this class only translates
     * the typed {@link BAFault} to the registry's named fault and
     * renders the BA telemetry line.
     */
    static final class FtcFaultRegistryAdapter implements FaultRegistry {

        private static com.rmsftc.utils.logger.FaultRegistry registry() {
            return Logger.faults();
        }

        @Override
        public void raise(BAFault fault, String detail) {
            if (fault != null) {
                registry().raise(fault.label(),
                        detail == null ? "" : detail);
            }
        }

        @Override
        public void clear(BAFault fault) {
            if (fault != null) {
                registry().clear(fault.label());
            }
        }

        @Override
        public long count(BAFault fault) {
            return fault == null ? 0L : registry().count(fault.label());
        }

        @Override
        public boolean isActive(BAFault fault) {
            return fault != null && registry().isActive(fault.label());
        }

        @Override
        public Set<BAFault> activeFaults() {
            Set<BAFault> active = EnumSet.noneOf(BAFault.class);
            for (BAFault fault : BAFault.values()) {
                if (registry().isActive(fault.label())) {
                    active.add(fault);
                }
            }
            return active;
        }

        @Override
        public String lastDetail(BAFault fault) {
            if (fault == null) {
                return "";
            }
            com.rmsftc.utils.logger.FaultRegistry.Fault snapshot =
                    registry().getFault(fault.label());
            return snapshot == null || snapshot.getDetail() == null
                    ? "" : snapshot.getDetail();
        }

        @Override
        public String telemetryLine() {
            StringBuilder line = new StringBuilder("faults:");
            boolean any = false;
            for (BAFault fault : BAFault.values()) {
                long count = registry().count(fault.label());
                if (count == 0) {
                    continue;
                }
                any = true;
                line.append(' ').append(fault.label())
                        .append(" x").append(count);
                if (registry().isActive(fault.label())) {
                    line.append(" (active)");
                }
                line.append(',');
            }
            if (!any) {
                return "faults: none";
            }
            line.setLength(line.length() - 1);
            return line.toString();
        }

        @Override
        public void reset() {
            registry().reset();
        }
    }
}
