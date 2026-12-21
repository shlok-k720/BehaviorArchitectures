package com.rmsftc.ftc;

import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import com.qualcomm.robotcore.hardware.Gamepad;
import com.rmsftc.bttree.NodeStatus;
import com.rmsftc.bttree.nodes.ReactiveSelectorNode;
import com.rmsftc.cmd1.ScheduleResult;
import com.rmsftc.cmd1.cmd.Command;
import com.rmsftc.cmd1.cmd.CommandBase;
import com.rmsftc.cmd1.scheduler.Scheduler;
import com.rmsftc.cmd1.scheduler.SchedulerImpl;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.fsm.StateMachine;
import com.rmsftc.goap.agent.GoapAgent;
import com.rmsftc.utils.blackboard.Blackboard;
import com.rmsftc.utils.ftc.dashboard.UtilDashboard;
import com.rmsftc.ftc.inspect.Inspector;
import com.rmsftc.utils.logger.FileLogSystem;
import com.rmsftc.utils.logger.LogSystem;
import com.rmsftc.utils.logger.Logger;
import java.io.File;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;
import org.firstinspires.ftc.robotcore.external.Telemetry;

/**
 * A LinearOpMode base class that runs all the architectures — behavior
 * trees, state machines, cmd1 commands, cmd2 streams, and GOAP agents —
 * with one shared blackboard and the shared schedulers
 * ({@code Scheduler.getInstance()} for cmd1, the cmd2 stream scheduler's
 * {@code getInstance()} for streams). Call the delegate methods on this
 * class directly from {@link #build()} ({@link #tree}, {@link #stateMachine},
 * {@link #commands}, {@link #schedule}, {@link #enableLogging}, ...);
 * there is no manager to hold.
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
 *         enableLogging(telemetry);
 *         tree(b -&gt; b.action("score", () -&gt; NodeStatus.SUCCESS));
 *         commands(b -&gt; b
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
 *   <li>{@link #build()} — build trees, machines, and commands with this
 *       class's delegate methods, once, after {@link #onInit} and before
 *       {@link #waitForStart()}.</li>
 *   <li>{@link #onInitLoop} — extra work repeated while waiting for start,
 *       after {@link #build}. Telemetry is updated automatically after it.
 *       Nothing ticks during init.</li>
 *   <li>{@link #onStart} — once, after {@link #waitForStart()} and before
 *       the first loop iteration.</li>
 *   <li>{@link #onLoop} — extra work once per loop, after everything
 *       ticks. Telemetry is updated automatically after it.</li>
 *   <li>{@link #onStop} — cleanup when the OpMode stops. The base class
 *       aborts every managed tree/machine and cancels every scheduled
 *       command before calling it, so overrides do not need to call
 *       {@code super.onStop()}.</li>
 * </ul>
 *
 * The shared cmd1 scheduler is not gated on OpMode state here: nothing
 * runs before start because {@code tickAll()} only runs inside the loop,
 * and everything is invalidated before {@link #onStop} when the OpMode
 * ends. Every run also starts from a clean slate: {@link #runOpMode}
 * resets the shared scheduler/runtimes and clears the blackboard before
 * {@link #onInit}, so commands, streams, triggers, and board values
 * from a previous OpMode (even one that crashed) cannot leak into this
 * one — board values do not persist across OpModes, so pass data
 * between OpModes some other way. Commands built in {@link #build} with
 * {@code commands(...)} are scheduled immediately and start running on
 * the first loop tick. Do not also tick {@code Scheduler.getInstance()}
 * (or the cmd2 scheduler, actors, or dataflow) yourself in the loop —
 * {@code tickAll()} already does, and a second tick advances everything
 * twice. For the same reason only one OpMode/manager may tick at a
 * time: a second one's {@code tickAll()} throws until the first is
 * invalidated, instead of silently double-ticking.
 *
 * <p>Logging: init/start/stop are logged at INFO and failures at ERROR
 * under {@code BAType.FTC} (see {@link BAType}); they reach telemetry
 * when {@code enableLogging(telemetry, BAType.FTC)} is called
 * in {@link #build}, and failures reach it even without the opt-in,
 * because WARN/ERROR always pass. Nothing is logged per loop. The
 * {@link Faults} registry is reset at init (counts are per run), and
 * a one-line session header is logged right after {@link #build} —
 * after any {@code enableLogging} call there has attached its sinks —
 * so telemetry/file logs start with the OpMode name, start time, and
 * opted-in types. Crash capture and file logging stay opt-in (see
 * {@code enableLogging(telemetry, true, ...)} and
 * {@code enableFileLogging(name)} in {@link #build}).
 *
 * <p>Stop and exception safety: if stop is pressed during init,
 * {@link #onStart} and {@code startAll()} never run. Whatever
 * happens — normal stop, stop during init, or an exception from any hook
 * or tick — everything is invalidated and {@link #onStop} runs exactly
 * once before {@link #runOpMode} returns or rethrows.
 */
// Only the legacy manager field / build(ArchitectureManager) form touch
// the deprecated type; the delegates forward to the runtime directly.
@SuppressWarnings("deprecation")
public abstract class ArchitecturalOpMode extends LinearOpMode {

    /**
     * The state behind this OpMode's delegate methods. The delegates
     * forward here directly — never through the deprecated manager —
     * so the deprecated type is not the implementation.
     */
    private final ArchitectureRuntime runtime = new ArchitectureRuntime();

    /**
     * Deprecated view of the same state the delegates use (for the
     * legacy {@link #build(ArchitectureManager)} form): building through
     * it and ticking through this class cannot diverge, because both
     * share one runtime. Call the delegates on this class
     * ({@link #tree}, {@link #commands}, {@link #schedule},
     * {@link #enableLogging}, ...) instead.
     */
    @Deprecated
    protected final ArchitectureManager manager = runtime.managerView();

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
     * automatically after each call. Nothing ticks during
     * init, so this is for things like showing sensor readings or a
     * configuration menu before the match. The default does nothing.
     */
    protected void onInitLoop() {
    }

    /**
     * Called once from {@link #runOpMode}, after {@link #waitForStart()}
     * and before the first loop iteration ({@code startAll()}
     * and {@link #onLoop}). The default does nothing.
     */
    protected void onStart() {
    }

    /**
     * Build the architectures (trees, machines, commands, streams,
     * agents) with this class's delegate methods — {@link #tree},
     * {@link #stateMachine}, {@link #commands}, {@link #schedule},
     * {@link #scheduleStream}, {@link #agent}, {@link #enableLogging},
     * and the gamepad-trigger accessors. Called once from
     * {@link #runOpMode}, after {@link #onInit} and before
     * {@code waitForStart()}. The default does nothing.
     */
    protected void build() {
    }

    /**
     * Deprecated form of {@link #build()} with the manager passed in.
     * Override {@link #build()} and call the delegate methods directly
     * instead. Kept so existing subclasses keep working: the default
     * calls {@link #build()}; if a subclass overrides both, this one is
     * what {@link #runOpMode} calls, so the no-arg override only runs if
     * this override calls it (or {@code super.build(manager)}).
     */
    @Deprecated
    protected void build(ArchitectureManager manager) {
        build();
    }

    /**
     * cmd1 triggers over {@code gamepad1}'s buttons and analog triggers,
     * bound to the shared cmd1 scheduler:
     * {@code gamepad1Triggers().getA().onTrue(...)}. See
     * {@link GamepadTriggers}.
     */
    protected final GamepadTriggers gamepad1Triggers() {
        return gamepadTriggers(gamepad1);
    }

    /** cmd1 triggers over {@code gamepad2}. See {@link #gamepad1Triggers()}. */
    protected final GamepadTriggers gamepad2Triggers() {
        return gamepadTriggers(gamepad2);
    }

    /**
     * cmd2 (stream) triggers over {@code gamepad1}:
     * {@code gamepad1StreamTriggers().getA().onTrue(Streams.runOnce(...))}.
     * See {@link GamepadStreamTriggers}.
     */
    protected final GamepadStreamTriggers gamepad1StreamTriggers() {
        return gamepadStreamTriggers(gamepad1);
    }

    /** cmd2 (stream) triggers over {@code gamepad2}. See {@link #gamepad1StreamTriggers()}. */
    protected final GamepadStreamTriggers gamepad2StreamTriggers() {
        return gamepadStreamTriggers(gamepad2);
    }


    // ------------------------------------------------------------------
    // Delegate methods: the full utility API, callable directly from
    // build() / onLoop() / onStop() (or on the OpMode from helper
    // classes) — no manager needed. Each forwards
    // to the runtime behind this OpMode; see the method docs here for
    // the semantics of each one.
    // ------------------------------------------------------------------

    /** The shared blackboard: trees, machines, and scheduled commands all use it. */
    public final Blackboard blackboard() {
        return runtime.blackboard();
    }

    /**
     * The shared cmd1 scheduler ({@code Scheduler.getInstance()}),
     * typed as the {@link Scheduler} interface because the installed
     * instance may be any implementation (e.g. a QueueScheduler
     * installed with {@code Scheduler.setInstance(...)}). Cast to
     * {@link SchedulerImpl} for impl-only accessors.
     */
    public final Scheduler scheduler() {
        return runtime.scheduler();
    }

    /**
     * Aborts everything and clears the built trees/machines/agents so the
     * next build starts empty. The shared scheduler is reset in place
     * and the blackboard is cleared (values and callbacks) — board
     * values do not persist across resets or OpModes.
     */
    public final void resetAndInitialize() {
        runtime.resetAndInitialize();
    }

    /** The trees built through {@link #tree}, in creation order. */
    public final List<ReactiveSelectorNode> trees() {
        return runtime.trees();
    }

    /** The state machines built through {@link #stateMachine}, in creation order. */
    public final List<StateMachine> machines() {
        return runtime.machines();
    }

    /**
     * Builds a behavior tree from the Java builder and manages it (ticked
     * by {@code tickAll()}): {@code tree(b -> b.action("score", ...))}.
     */
    public final ReactiveSelectorNode tree(Consumer<Trees.JavaBuilder> builder) {
        return runtime.tree(builder);
    }

    /** Builds a tree from the Kotlin builder (Java-facing form) and manages it. */
    public final ReactiveSelectorNode kTree(
            Consumer<Trees.KotlinSelectorBuilder> builder) {
        return runtime.kTree(builder);
    }

    /** Builds a tree from the Kotlin DSL builder and manages it. */
    public final ReactiveSelectorNode kDSLTree(
            Function1<? super Trees.KotlinSelectorBuilder, Unit> builder) {
        return runtime.kDSLTree(builder);
    }

    /**
     * Builds a state machine from the Java builder and manages it
     * (started by {@code startAll()}, updated by {@code tickAll()}):
     * {@code stateMachine(b -> b.instant("go", ...).initial("go"))}.
     * The machine uses the shared blackboard.
     */
    public final StateMachine stateMachine(
            Consumer<StateMachines.JavaBuilder> builder) {
        return runtime.stateMachine(builder);
    }

    /** Builds a state machine from the Kotlin builder (Java-facing form) and manages it. */
    public final StateMachine kStateMachine(
            Consumer<StateMachines.KotlinBuilder> builder) {
        return runtime.kStateMachine(builder);
    }

    /** Builds a state machine from the Kotlin DSL builder and manages it. */
    public final StateMachine kDSLStateMachine(
            Function1<? super StateMachines.KotlinBuilder, Unit> builder) {
        return runtime.kDSLStateMachine(builder);
    }

    /**
     * Schedules a cmd1 command on the shared scheduler (it gets the
     * shared blackboard attached). Check the result — scheduling can be
     * queued or rejected instead of scheduled.
     */
    public final ScheduleResult schedule(Command command) {
        return runtime.schedule(command);
    }

    /**
     * Builds a command with {@link CommandsBuilder} (Kotlin DSL form) and
     * schedules it on the shared scheduler. Returns the built command.
     */
    public final CommandBase commandsDsl(
            Function1<? super CommandsBuilder, Unit> builder) {
        return runtime.commandsDsl(builder);
    }

    /**
     * Builds a command with {@link CommandsBuilder} and schedules it on
     * the shared scheduler:
     * {@code commands(b -> b.runOnce(() -> intake.start(), "intake").waitMs(500))}.
     * Scheduling happens immediately; the command starts on the first
     * loop tick. Returns the built command.
     */
    public final CommandBase commands(Consumer<CommandsBuilder> builder) {
        return runtime.commands(builder);
    }

    /**
     * cmd1 triggers over any {@link Gamepad}, bound to the shared
     * scheduler. Prefer {@link #gamepad1Triggers()} /
     * {@link #gamepad2Triggers()} for the two driver pads. The same
     * instance is returned for the same gamepad object.
     */
    public final GamepadTriggers gamepadTriggers(Gamepad gamepad) {
        return runtime.gamepadTriggers(gamepad);
    }

    /** The cmd2 (stream) twin of {@link #gamepadTriggers(Gamepad)}. */
    public final GamepadStreamTriggers gamepadStreamTriggers(Gamepad gamepad) {
        return runtime.gamepadStreamTriggers(gamepad);
    }

    /** Cancels a command scheduled through {@link #schedule} / {@link #commands}. */
    public final void cancel(Command command) {
        runtime.cancel(command);
    }

    /** Cancels every scheduled cmd1 command. */
    public final void cancelAllCommands() {
        runtime.cancelAllCommands();
    }

    /**
     * Starts every built state machine from its first case. The base
     * class calls this once after {@link #onStart}; call it yourself
     * only to restart every machine.
     */
    public final void startAll() {
        runtime.startAll();
    }

    /**
     * One loop tick for everything: trees, machines, both schedulers,
     * actors, dataflow, and registered GOAP agents. The base class calls
     * this once per loop before {@link #onLoop}; call it yourself only
     * if you drive extra ticks deliberately.
     */
    public final void tickAll() {
        runtime.tickAll();
    }

    /** Ticks every built tree once; returns each result in creation order. */
    public final List<NodeStatus> tickTrees() {
        return runtime.tickTrees();
    }

    /** Updates every built state machine once. */
    public final void updateMachines() {
        runtime.updateMachines();
    }

    /** Executes the shared cmd1 scheduler once. */
    public final void executeScheduler() {
        runtime.executeScheduler();
    }

    /**
     * Aborts every tree and machine, cancels every scheduled command,
     * resets every shared runtime (cmd2 scheduler, actors, dataflow),
     * and clears the blackboard, so nothing leaks into the next OpMode.
     * The base class calls this at stop; registered agents are dropped.
     * Copy out any board values needed later before stop.
     */
    public final void invalidateAll() {
        runtime.invalidateAll();
    }

    /**
     * Like {@link #invalidateAll()}, but trees and machines return to
     * their never-started state and may be reused. Dataflow graphs and
     * streams must be rebuilt afterward; agents are dropped.
     */
    public final void resetAll() {
        runtime.resetAll();
    }

    /**
     * How long {@code tickAll()} may take before it counts as a loop
     * overrun (throttled WARN + fault). 0 disables detection; loop-time
     * stats keep updating either way.
     */
    public final void setLoopOverrunThresholdMs(long thresholdMs) {
        runtime.setLoopOverrunThresholdMs(thresholdMs);
    }

    /** The current loop-overrun threshold in ms (0 = disabled). */
    public final long loopOverrunThresholdMs() {
        return runtime.loopOverrunThresholdMs();
    }

    /** How long the most recent {@code tickAll()} took, in ms. */
    public final double lastLoopTimeMs() {
        return runtime.lastLoopTimeMs();
    }

    /** The slowest {@code tickAll()} since construction/{@link #resetLoopStats}, in ms. */
    public final double maxLoopTimeMs() {
        return runtime.maxLoopTimeMs();
    }

    /** How many {@code tickAll()} calls ran over the threshold. */
    public final long loopOverrunCount() {
        return runtime.loopOverrunCount();
    }

    /** Zeroes last/max loop time and the overrun count. */
    public final void resetLoopStats() {
        runtime.resetLoopStats();
    }

    /**
     * Schedules a cmd2 stream on the shared stream scheduler. Check the
     * result — a stream can be queued, rejected, or already running
     * instead of scheduled.
     */
    public final com.rmsftc.cmd2.behavior.ScheduleResult scheduleStream(
            Stream<Boolean> stream) {
        return runtime.scheduleStream(stream);
    }

    /** Cancels a stream scheduled with {@link #scheduleStream} (no-op if not scheduled). */
    public final void cancelStream(Stream<Boolean> stream) {
        runtime.cancelStream(stream);
    }

    /** Registers a GOAP agent to tick every loop. Returns it. */
    public final GoapAgent agent(GoapAgent agent) {
        return runtime.agent(agent);
    }

    /** Stops ticking {@code agent}. Returns true if it was registered. */
    public final boolean removeAgent(GoapAgent agent) {
        return runtime.removeAgent(agent);
    }

    /** The registered GOAP agents, in registration order. */
    public final List<GoapAgent> agents() {
        return runtime.agents();
    }

    /** Enables every module's DEBUG/INFO log events. See {@link #enableLogging}. */
    public final void wireLogging() {
        runtime.wireLogging();
    }

    /** Enables only {@code types}' DEBUG/INFO events; WARN/ERROR always pass. */
    public final void wireLogging(BAType... types) {
        runtime.wireLogging(types);
    }

    /** Routes every module's named faults into the {@link Faults} registry. */
    public final void wireFaults() {
        runtime.wireFaults();
    }

    /**
     * Attaches the telemetry log sink (replacing any previous one) and
     * returns it. Does not change type filtering; {@link #enableLogging}
     * is the one-call quiet-by-default setup.
     */
    public final LogSystem telemetryLogger(Telemetry telemetry) {
        return runtime.telemetryLogger(telemetry);
    }

    /**
     * One-call logging setup, quiet by default: only WARN/ERROR (plus
     * untagged events) reach {@code telemetry}. Call once in
     * {@link #build()}: {@code enableLogging(telemetry)}.
     */
    public final LogSystem enableLogging(Telemetry telemetry) {
        return runtime.enableLogging(telemetry);
    }

    /** {@link #enableLogging(Telemetry)} with {@code types} opted in. */
    public final LogSystem enableLogging(Telemetry telemetry, BAType... types) {
        return runtime.enableLogging(telemetry, types);
    }

    /** {@link #enableLogging(Telemetry, BAType...)} with optional crash capture. */
    public final LogSystem enableLogging(
            Telemetry telemetry, boolean crashCapture, BAType... types) {
        return runtime.enableLogging(telemetry, crashCapture, types);
    }

    /** Opts in to crash capture without touching log wiring. Idempotent. */
    public final void installCrashCapture() {
        runtime.installCrashCapture();
    }

    /** Opts in to the FTCUtils daemon thread. Pair with {@link #stopDaemons}. */
    public final void enableDaemons() {
        runtime.enableDaemons();
    }

    /** {@link #enableDaemons()} with an explicit daemon period in milliseconds. */
    public final void enableDaemons(long periodMillis) {
        runtime.enableDaemons(periodMillis);
    }

    /** Stops the FTCUtils daemon thread. No-op if not running. */
    public final void stopDaemons() {
        runtime.stopDaemons();
    }

    /** Whether the FTCUtils daemon thread is running. */
    public final boolean daemonsRunning() {
        return runtime.daemonsRunning();
    }

    /**
     * The live inspector for this OpMode: shared cmd1/cmd2 schedulers,
     * actor system, dataflow runtime, the shared blackboard, and every
     * machine/tree/agent built through this OpMode. Register blackboard
     * keys to watch and custom values on it during {@link #build()}:
     * {@code inspector().watchBlackboard("shared", blackboard(), "pose")}.
     * {@link #enableDashboard()} serves it as a read-only page.
     */
    public final Inspector inspector() {
        return runtime.inspector();
    }

    /**
     * Opts in to the FTCUtils UtilDashboard, adds the read-only live
     * inspector page (at {@code http://<robot-ip>:20373/inspector}),
     * and starts its server (default port 20373). Returns the
     * dashboard; pair with {@link #stopDashboard()}. There is no auth
     * on the dashboard.
     */
    public final UtilDashboard enableDashboard() {
        return runtime.enableDashboard();
    }

    /** Stops the shared UtilDashboard server, if it is running. */
    public final void stopDashboard() {
        runtime.stopDashboard();
    }

    /** Logs the one-line session header for {@code opModeName}; returns its text. */
    public final String logSessionHeader(String opModeName) {
        return runtime.logSessionHeader(opModeName);
    }

    /** The session-header text {@link #logSessionHeader} logs, without logging it. */
    public final String sessionHeader(String opModeName) {
        return runtime.sessionHeader(opModeName);
    }

    /** The per-OpMode log file name for a session starting now. */
    public final String sessionLogFileName(String opModeName) {
        return runtime.sessionLogFileName(opModeName);
    }

    /**
     * Attaches a per-OpMode file log under {@code /sdcard/FIRST/}.
     * Returns the sink to close at stop, or null if the file could not
     * be opened. Opt-in only.
     */
    public final FileLogSystem enableFileLogging(String opModeName) {
        return runtime.enableFileLogging(opModeName);
    }

    /** {@link #enableFileLogging(String)} into a chosen directory. */
    public final FileLogSystem enableFileLogging(String opModeName, File directory) {
        return runtime.enableFileLogging(opModeName, directory);
    }

    /**
     * Extra work once per loop, after {@code tickAll()}.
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
            // Fresh state per run: cancel/reset anything a previous
            // OpMode left on the shared schedulers/runtimes and clear
            // the blackboard, before user code sees either.
            resetAndInitialize();
            onInit();
            build(manager);
            logSessionHeader(getClass().getSimpleName());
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
                    startAll();
                    while (active.getAsBoolean()) {
                        tickAll();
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
            invalidateAll();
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
            invalidateAll();
        } finally {
            // Ask for the stop even if cleanup threw.
            requestOpModeStop();
        }
    }

}
