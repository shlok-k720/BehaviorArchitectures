package com.rmsftc.ftc;

import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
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
 *     protected void build(ArchitectureManager manager) {
 *         manager.tree(b -&gt; b.action("score", () -&gt; NodeStatus.SUCCESS));
 *         manager.commands(b -&gt; b
 *                 .runOnce(() -&gt; intake.start(), "intake")
 *                 .waitMs(500)
 *                 .runOnce(() -&gt; shooter.fire(), "shooter"));
 *     }
 * }
 * </pre>
 *
 * The lifecycle is fixed — {@link #runOpMode} is final, so subclasses use
 * the hooks instead of overriding it:
 * <ul>
 *   <li>{@link #onInit} — hardware setup, once, before {@link #build}.</li>
 *   <li>{@link #build} — build trees, machines, and commands on the manager,
 *       once, after {@link #onInit} and before {@link #waitForStart()}.</li>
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
 */
public class ArchitecturalOpMode extends LinearOpMode {

    /** The manager this OpMode runs: one shared blackboard, one scheduler, one loop call. */
    protected final ArchitectureManager manager = new ArchitectureManager();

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
     * Build the architectures (trees, machines, commands) on {@code manager}.
     * Called once from {@link #runOpMode}, after {@link #onInit} and before
     * {@code waitForStart()}. The default does nothing.
     */
    protected void build(ArchitectureManager manager) {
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
        onInit();
        build(manager);
        runInitLoop(this::opModeInInit);
        waitForStart();
        runLoop(this::opModeIsActive);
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
     * The loop half of {@link #runOpMode}: calls {@link #onStart}, starts
     * everything, ticks until {@code active} goes false, then stops (see
     * {@link #runStop}). Split out (package-private) so unit tests can
     * drive the lifecycle without a real OpMode start.
     */
    void runLoop(BooleanSupplier active) {
        onStart();
        manager.startAll();
        while (active.getAsBoolean()) {
            manager.tickAll();
            onLoop();
            telemetry.update();
        }
        runStop();
    }

    /**
     * Stops everything: aborts every managed tree and machine, cancels
     * every scheduled command, then calls {@link #onStop}. Called at the
     * end of {@link #runLoop}.
     */
    void runStop() {
        manager.invalidateAll();
        onStop();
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
        manager.invalidateAll();
        requestOpModeStop();
    }

}
