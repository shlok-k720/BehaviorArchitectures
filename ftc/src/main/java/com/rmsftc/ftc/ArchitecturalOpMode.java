package com.rmsftc.ftc;

import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import com.rmsftc.utils.logger.Logger;
import java.util.function.BooleanSupplier;

/**
 * A LinearOpMode base class that runs all three architectures through one
 * {@link ArchitectureManager}: behavior trees, state machines, and commands.
 *
 * <pre>
 * &#64;Autonomous
 * public class MyAuto extends ArchitecturalOpMode {
 *     &#64;Override
 *     protected void onInit() {
 *         // hardware setup: motors, servos, sensors
 *     }
 *
 *     &#64;Override
 *     protected void build() {
 *         manager.tree(b -&gt; b.action("score", () -&gt; NodeStatus.SUCCESS));
 *         manager.commands(b -&gt; b
 *                 .runOnce(() -&gt; intake.start(), "intake")
 *                 .waitMs(500)
 *                 .runOnce(() -&gt; shooter.fire(), "shooter"));
 *         gamepad1Triggers().getA()
 *                 .onTrue(Commands.runOnce(() -&gt; intake.start(), "intake"));
 *     }
 * }
 * </pre>
 *
 * The lifecycle is fixed — {@link #runOpMode} is final, so subclasses use
 * the hooks instead of overriding it:
 * <ul>
 *   <li>{@link #onInit} — hardware setup, once, before {@link #build}.</li>
 *   <li>{@link #build()} — build trees, machines, and commands on
 *       {@link #manager}, once, after {@link #onInit} and before
 *       {@link #waitForStart()}. ({@link #build(ArchitectureManager)} is
 *       the same hook with the manager passed in; override either one.)</li>
 *   <li>{@link #onInitLoop} — extra work repeated while waiting for start,
 *       after {@link #build}. Telemetry is updated automatically after it.
 *       Nothing on the manager ticks during init.</li>
 *   <li>{@link #onStart} — once, after {@link #waitForStart()} and before
 *       the first loop iteration.</li>
 *   <li>{@link #onLoop} — extra work once per loop, after the manager ticks
 *       everything. Telemetry is updated automatically after it.</li>
 *   <li>{@link #onStop} — cleanup when the OpMode stops. The base class
 *       aborts every managed tree/machine and cancels every scheduled
 *       command before calling it, so overrides do not need to call
 *       {@code super.onStop()}.</li>
 * </ul>
 *
 * The manager's scheduler is not gated on OpMode state here: nothing runs
 * before start because {@code tickAll()} only runs inside the loop, and
 * everything is invalidated before {@link #onStop} when the OpMode ends.
 * Commands built in {@link #build} with {@code manager.commands(...)} are
 * scheduled immediately and start running on the first loop tick.
 *
 * <p>Logging: init/start/stop are logged at INFO and failures at ERROR
 * under {@code BAType.FTC} (see {@link BAType}); they reach telemetry
 * when {@code manager.enableLogging(telemetry, BAType.FTC)} is called
 * in {@link #build}, and failures reach it even without the opt-in,
 * because WARN/ERROR always pass. Nothing is logged per loop. The
 * {@link Faults} registry is reset at init (counts are per run), and
 * a one-line session header is logged right after {@link #build} —
 * after any {@code enableLogging} call there has attached its sinks —
 * so telemetry/file logs start with the OpMode name, start time, and
 * opted-in types. Crash capture and file logging stay opt-in (see
 * {@code manager.enableLogging(telemetry, true, ...)} and
 * {@code manager.enableFileLogging(name)} in {@link #build}).
 *
 * <p>Stop and exception safety: if stop is pressed during init,
 * {@link #onStart} and {@code manager.startAll()} never run. Whatever
 * happens — normal stop, stop during init, or an exception from any hook
 * or tick — everything is invalidated and {@link #onStop} runs exactly
 * once before {@link #runOpMode} returns or rethrows.
 */
public abstract class ArchitecturalOpMode extends LinearOpMode {

    /** The manager this OpMode runs: one shared blackboard, one scheduler, one loop call. */
    protected final ArchitectureManager manager = new ArchitectureManager();

    /** True once {@link #runStop} has run for this run, so onStop fires once. */
    private boolean stopRan;

    public ArchitecturalOpMode() {

    }

    /**
     * Hardware setup. Called once from {@link #runOpMode}, before
     * {@link #build}. Override to set up motors, servos, sensors, and
     * anything else the architectures need — the default does nothing.
     */
    protected void onInit() {
    }

    /**
     * Extra work repeated while the OpMode is in init, waiting for start.
     * Called from {@link #runOpMode} after {@link #build}, in a
     * {@code while (opModeInInit())} loop. Telemetry is updated
     * automatically after each call. Nothing on the manager ticks during
     * init, so this is for things like showing sensor readings or a
     * configuration menu before the match. The default does nothing.
     */
    protected void onInitLoop() {
    }

    /**
     * Called once from {@link #runOpMode}, after {@link #waitForStart()}
     * and before the first loop iteration ({@link ArchitectureManager#startAll}
     * and {@link #onLoop}). The default does nothing.
     */
    protected void onStart() {
    }

    /**
     * Build the architectures (trees, machines, commands) on
     * {@link #manager}. Called once from {@link #runOpMode}, after
     * {@link #onInit} and before {@code waitForStart()}. The default does
     * nothing; override this or {@link #build(ArchitectureManager)}.
     */
    protected void build() {
    }

    /**
     * The same build hook with the manager passed in, for code that
     * prefers the parameter over the {@link #manager} field. The default
     * calls {@link #build()}; if a subclass overrides both, this one is
     * what {@link #runOpMode} calls, so the no-arg override only runs if
     * this override calls it (or {@code super.build(manager)}).
     */
    protected void build(ArchitectureManager manager) {
        build();
    }

    /**
     * cmd1 triggers over {@code gamepad1}'s buttons and analog triggers,
     * bound to {@link #manager}'s scheduler:
     * {@code gamepad1Triggers().getA().onTrue(...)}. See
     * {@link GamepadTriggers}.
     */
    protected final GamepadTriggers gamepad1Triggers() {
        return manager.gamepadTriggers(gamepad1);
    }

    /** cmd1 triggers over {@code gamepad2}. See {@link #gamepad1Triggers()}. */
    protected final GamepadTriggers gamepad2Triggers() {
        return manager.gamepadTriggers(gamepad2);
    }

    /**
     * cmd2 (stream) triggers over {@code gamepad1}:
     * {@code gamepad1StreamTriggers().getA().onTrue(Streams.runOnce(...))}.
     * See {@link GamepadStreamTriggers}.
     */
    protected final GamepadStreamTriggers gamepad1StreamTriggers() {
        return manager.gamepadStreamTriggers(gamepad1);
    }

    /** cmd2 (stream) triggers over {@code gamepad2}. See {@link #gamepad1StreamTriggers()}. */
    protected final GamepadStreamTriggers gamepad2StreamTriggers() {
        return manager.gamepadStreamTriggers(gamepad2);
    }

    /**
     * Extra work once per loop, after {@link ArchitectureManager#tickAll}.
     * The default does nothing. Telemetry is updated automatically after
     * this returns.
     */
    protected void onLoop() {
    }

    @Override
    public final void runOpMode() {
        stopRan = false;
        Faults.reset();
        Logger.info(BAType.FTC, "com.rmsftc.ftc: OpMode Init",
                getClass().getSimpleName() + " init");
        Throwable failure = null;
        try {
            onInit();
            build(manager);
            manager.logSessionHeader(getClass().getSimpleName());
            runInitLoop(this::opModeInInit);
            waitForStart();
            runLoop(this::opModeIsActive);
        } catch (Throwable t) {
            failure = t;
        }
        // runLoop already stopped on the normal/exception path; this
        // covers onInit/build/init-loop throwing before runLoop ran.
        // runStop is idempotent per run, so onStop still fires once.
        try {
            runStop();
        } catch (Throwable t) {
            if (failure == null) {
                failure = t;
            } else {
                failure.addSuppressed(t);
            }
        }
        if (failure != null) {
            Logger.error(BAType.FTC, "com.rmsftc.ftc: OpMode Error",
                    getClass().getSimpleName() + " failed: " + failure);
        }
        if (failure instanceof RuntimeException) {
            throw (RuntimeException) failure;
        }
        if (failure instanceof Error) {
            throw (Error) failure;
        }
        if (failure != null) {
            throw new RuntimeException(failure);
        }
    }

    /**
     * The init half of {@link #runOpMode}: calls {@link #onInitLoop} and
     * updates telemetry until {@code inInit} goes false (start or stop
     * pressed). Split out (package-private) so unit tests can drive it
     * without a real OpMode.
     */
    void runInitLoop(BooleanSupplier inInit) {
        while (inInit.getAsBoolean()) {
            onInitLoop();
            telemetry.update();
        }
    }

    /**
     * The loop half of {@link #runOpMode}: if {@code active} is already
     * false (stop was pressed during init), {@link #onStart} and
     * {@code startAll()} are skipped entirely. Otherwise calls
     * {@link #onStart}, starts everything, and ticks until {@code active}
     * goes false. Either way — and even if a hook or tick throws — it
     * stops via {@link #runStop} before returning or rethrowing.
     * {@code active} must be a repeatable state query (like
     * {@code opModeIsActive()}), not a counter. Split out
     * (package-private) so unit tests can drive the lifecycle without a
     * real OpMode start.
     */
    void runLoop(BooleanSupplier active) {
        Throwable failure = null;
        try {
            if (!active.getAsBoolean()) {
                Logger.warn(BAType.FTC, "com.rmsftc.ftc: OpMode Stopped",
                        getClass().getSimpleName()
                                + " stopped during init; start skipped");
            }
            if (active.getAsBoolean()) {
                Logger.info(BAType.FTC, "com.rmsftc.ftc: OpMode Start",
                        getClass().getSimpleName() + " started");
                onStart();
                // Stop may have been pressed inside onStart: do not
                // start machines (or tick) for a dead OpMode.
                if (active.getAsBoolean()) {
                    manager.startAll();
                    while (active.getAsBoolean()) {
                        manager.tickAll();
                        onLoop();
                        telemetry.update();
                    }
                }
            }
        } catch (Throwable t) {
            failure = t;
        }
        try {
            runStop();
        } catch (Throwable t) {
            if (failure == null) {
                failure = t;
            } else {
                failure.addSuppressed(t);
            }
        }
        if (failure instanceof RuntimeException) {
            throw (RuntimeException) failure;
        }
        if (failure instanceof Error) {
            throw (Error) failure;
        }
        if (failure != null) {
            throw new RuntimeException(failure);
        }
    }

    /**
     * Stops everything: aborts every managed tree and machine, cancels
     * every scheduled command, then calls {@link #onStop} — even if
     * invalidating throws. Idempotent per run: a second call does
     * nothing, so {@link #onStop} fires exactly once.
     */
    void runStop() {
        if (stopRan) {
            return;
        }
        stopRan = true;
        Logger.info(BAType.FTC, "com.rmsftc.ftc: OpMode Stopped",
                getClass().getSimpleName() + " stopping");
        Throwable failure = null;
        try {
            manager.invalidateAll();
        } catch (Throwable t) {
            failure = t;
        }
        try {
            onStop();
        } catch (Throwable t) {
            if (failure == null) {
                failure = t;
            } else {
                failure.addSuppressed(t);
            }
        }
        if (failure instanceof RuntimeException) {
            throw (RuntimeException) failure;
        }
        if (failure instanceof Error) {
            throw (Error) failure;
        }
        if (failure != null) {
            throw new RuntimeException(failure);
        }
    }

    /**
     * Cleanup when the OpMode stops. Called once, after the base class has
     * already aborted every managed tree/machine and cancelled every
     * scheduled command — overrides do not need to call
     * {@code super.onStop()}. The default does nothing.
     */
    protected void onStop() {
    }

    /**
     * Aborts everything managed here and asks the framework to stop the
     * OpMode. Call it to end the run early (for example from a command or
     * a case that detects a fault).
     */
    public void interrupt() {
        Logger.warn(BAType.FTC, "com.rmsftc.ftc: OpMode Interrupted",
                getClass().getSimpleName() + " interrupt() called");
        try {
            manager.invalidateAll();
        } finally {
            // Ask for the stop even if cleanup threw.
            requestOpModeStop();
        }
    }

}
