package com.rmsftc.ftc

import com.rmsftc.bttree.BehaviorNode
import com.rmsftc.bttree.NodeStatus
import com.rmsftc.bttree.nodes.ActionNode
import com.rmsftc.bttree.nodes.ConditionNode
import com.rmsftc.bttree.nodes.FallbackNode
import com.rmsftc.bttree.nodes.InverterNode
import com.rmsftc.bttree.nodes.ParallelNode
import com.rmsftc.bttree.nodes.ParallelPolicy
import com.rmsftc.bttree.nodes.ReactiveSelectorNode
import com.rmsftc.bttree.nodes.RepeatNode
import com.rmsftc.bttree.nodes.RetryNode
import com.rmsftc.bttree.nodes.SequenceNode
import com.rmsftc.bttree.nodes.SucceederNode
import com.rmsftc.bttree.nodes.TimeoutNode
import com.rmsftc.cmd1.BlockedBehavior
import com.rmsftc.cmd1.ConflictBehavior
import com.rmsftc.cmd1.InterruptionBehavior
import com.rmsftc.cmd1.ScheduleResult
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.cmd1.cmd.CommandBase
import com.rmsftc.cmd1.cmd.Commands
import com.rmsftc.cmd1.cmd.groups.ParallelCommandGroup
import com.rmsftc.cmd1.cmd.groups.ParallelDeadlineGroup
import com.rmsftc.cmd1.cmd.groups.ParallelRaceGroup
import com.rmsftc.cmd1.cmd.groups.SequentialCommandGroup
import com.rmsftc.cmd1.scheduler.Scheduler
import com.rmsftc.cmd1.scheduler.QueueScheduler
import com.rmsftc.cmd1.scheduler.SchedulerImpl
import com.rmsftc.fsm.Case
import com.rmsftc.fsm.CaseBuilder
import com.rmsftc.fsm.State
import com.rmsftc.fsm.StateMachine
import com.rmsftc.fsm.cases.InstantCase
import com.rmsftc.fsm.cases.PrintCase
import com.rmsftc.fsm.cases.RunCase
import com.rmsftc.fsm.cases.StartEndCase
import com.rmsftc.fsm.cases.WaitCase
import com.rmsftc.fsm.cases.WaitUntilCase
import com.rmsftc.actors.core.Actors
import com.rmsftc.cmd2.behavior.ScheduleResult as StreamScheduleResult
import com.rmsftc.cmd2.frp.Stream
import com.rmsftc.cmd2.scheduler.Scheduler as StreamScheduler
import com.rmsftc.dataflow.Dataflow
import com.rmsftc.goap.agent.GoapAgent
import com.rmsftc.utils.blackboard.Blackboard
import com.rmsftc.utils.logger.LogSystem
import com.rmsftc.utils.logger.Logger
import com.rmsftc.utils.ftc.telemetry.LogSinks
import com.rmsftc.utils.ftc.daemons.Daemons
import com.rmsftc.utils.ftc.dashboard.UtilDashboard
import com.rmsftc.ftc.inspect.Inspector
import com.rmsftc.ftc.inspect.InspectorPage
import com.rmsftc.actors.core.ActorSystem
import com.rmsftc.dataflow.DataflowRuntime
import com.rmsftc.actors.logging.Faults as ActorsFaults
import com.rmsftc.cmd1.logging.Faults as Cmd1Faults
import com.rmsftc.cmd2.logging.Faults as Cmd2Faults
import com.rmsftc.goap.logging.Faults as GoapFaults
import com.rmsftc.utils.logger.FileLogSystem
import com.rmsftc.utils.logger.LogSession
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.qualcomm.robotcore.hardware.Gamepad
import com.rmsftc.utils.Clock
import org.firstinspires.ftc.robotcore.external.Telemetry
import java.util.IdentityHashMap
import java.util.function.BiConsumer
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import java.util.function.Supplier

/** Eager name check shared by the builders in this file: blank names fail at build time, naming the step. */
internal fun requireBuilderName(kind: String, name: String): String {
    require(name.isNotBlank()) { "$kind name must not be blank" }
    return name
}

/** Eager duration check shared by the builders in this file. */
internal fun requireWaitMs(kind: String, millis: Long) {
    require(millis >= 0) { "$kind waitMs duration must be >= 0 ms, was $millis" }
}

/**
 * The shared state behind [ArchitecturalOpMode] and the deprecated
 * [ArchitectureManager] wrapper: behavior trees, state machines, and
 * commands, with one shared [Blackboard], one [Scheduler], and one loop
 * call ([tickAll] ticks every tree, updates every machine, and executes
 * the scheduler). Internal: OpMode code extends [ArchitecturalOpMode]
 * and calls its delegate methods; the deprecated manager is only a
 * compatibility wrapper over this same runtime, so both entry points
 * always share one state.
 *
 * Scheduler sharing: a runtime never creates its own scheduler — it
 * always uses the shared [Scheduler.instance] (the same one
 * `Command.schedule()` / triggers route to, and the cmd1 twin of the
 * cmd2 stream scheduler's `getInstance()`), and adopts that scheduler's
 * blackboard() as the shared board, so trees, machines, and scheduled
 * commands still all see one board. To run on a different scheduler
 * (a [QueueScheduler], or a [SchedulerImpl] with a custom clock /
 * active supplier), install it with `Scheduler.setInstance(...)`
 * before building anything. The cmd2 stream scheduler, actors, and
 * dataflow are shared the same way, so only one runtime may tick at
 * a time: the first
 * [tickAll] (or [executeScheduler]) claims the shared runtimes and a
 * second runtime ticking before the first is invalidated/reset throws
 * instead of silently advancing everything twice.
 *
 * Isolation between runs: [invalidateAll], [resetAll], and
 * [resetAndInitialize] clear the blackboard() (values and callbacks) and
 * release the tick claim, so no board values, commands, streams, or
 * triggers leak into the next OpMode. [ArchitecturalOpMode] resets at
 * the start of every run as well. Board values therefore do NOT persist
 * across OpModes or resets — copy anything needed later out before stop.
 *
 * Trees start themselves on their first tick, but state machines do not:
 * call [startAll] once (in the OpMode's `start()`) before [tickAll] starts
 * updating them. Calling [startAll] again restarts every machine from its
 * first case.
 *
 * The builders for trees, state machines, and commands live in this file
 * too: trees and state machines are grouped under [Trees] and
 * [StateMachines], commands under [CommandsBuilder]. To convert one
 * architecture into another (a machine as a command, a command as a
 * case, ...), see [ArchitectureConverter].
 *
 * @param clock nanosecond clock for loop timing and trigger debounce;
 *   null (the default) means the system clock. It does not change the
 *   scheduler: install a custom one with `Scheduler.setInstance(...)`.
 */
internal class ArchitectureRuntime @JvmOverloads constructor(
    clock: Clock? = null
) {

    private val effectiveClock: Clock = clock ?: Clock.instance

    /** Board for a custom scheduler that carries none of its own
     * (neither [SchedulerImpl] nor [QueueScheduler]). */
    private val fallbackBlackboard = Blackboard()
    private val trees = mutableListOf<ReactiveSelectorNode>()
    private val machines = mutableListOf<StateMachine>()
    private val agents = mutableListOf<GoapAgent>()
    private val gamepadTriggerCache = IdentityHashMap<Gamepad, GamepadTriggers>()
    private val gamepadStreamTriggerCache = IdentityHashMap<Gamepad, GamepadStreamTriggers>()

    // Loop-time tracking for tickAll overrun logging. Threshold 0
    // disables overrun detection (stats still update).
    private var loopOverrunThresholdMsValue: Long = DEFAULT_LOOP_OVERRUN_THRESHOLD_MS
    private var lastLoopTimeMsValue: Double = 0.0
    private var maxLoopTimeMsValue: Double = 0.0
    private var loopOverrunCountValue: Long = 0
    private var lastOverrunLogNanos: Long = Long.MIN_VALUE

    /** True while [tickAll]/[executeScheduler] is on the stack: a nested
     * call from a tree action, case, or command would advance everything
     * a second time inside one loop, so it fails fast instead. */
    private var ticking: Boolean = false

    /**
     * The shared blackboard(): the installed scheduler's board
     * ([SchedulerImpl]/[QueueScheduler] carry one), so trees, machines,
     * and scheduled commands all see one board.
     */
    fun blackboard(): Blackboard = when (val s = Scheduler.instance) {
        is SchedulerImpl -> s.blackboard()
        is QueueScheduler -> s.blackboard()
        else -> fallbackBlackboard
    }

    /**
     * The scheduler commands run on: always the shared
     * [Scheduler.instance], typed as the [Scheduler] interface because
     * the installed instance may be any implementation (install a
     * [QueueScheduler] with `Scheduler.setInstance(...)`). Cast to
     * [SchedulerImpl] for impl-only accessors.
     */
    fun scheduler(): Scheduler = Scheduler.instance

    /**
     * Aborts everything managed here and clears the trees, machines, and
     * agents, so the next build starts from an empty set. The blackboard()
     * is cleared too (values and callbacks): board values written before
     * this call are gone afterward, shared scheduler or not — copy out
     * anything that must survive before calling.
     *
     * The shared instance is reset in place: [Scheduler.reset] cancels
     * every running/queued/suspended command and drops its triggers,
     * and the instance — and its board — keep their identity, just
     * emptied. Trees, machines, and commands created before this call
     * should not be ticked afterward.
     *
     * Triggers and scheduler event listeners registered on the scheduler
     * are dropped — re-register them after this call if they are still
     * needed. The shared-runtime tick claim (see [tickAll]) is released.
     */
    fun resetAndInitialize() {
        Logger.info(BAType.FTC,
            "com.rmsftc.ftc: Manager Reset",
            "resetAndInitialize: ${trees.size} tree(s), " +
                "${machines.size} machine(s), ${agents.size} agent(s) dropped"
        )
        // invalidateAll() already resets the scheduler (shared instance
        // included), cmd2, actors, and dataflow.
        invalidateAll()
        trees.clear()
        machines.clear()
        agents.clear()
        gamepadTriggerCache.clear()
        gamepadStreamTriggerCache.clear()
        resetLoopStats()
    }

    /** The trees built through this manager, in creation order. */
    fun trees(): List<ReactiveSelectorNode> = trees.toList()

    /** The state machines built through this manager, in creation order. */
    fun machines(): List<StateMachine> = machines.toList()

    /**
     * Builds a tree from the Java builder and manages it. This is the
     * overload Java lambdas bind to: `tree(b -> b.action(...))` in an [ArchitecturalOpMode].
     */
    fun tree(builderConsumer: Consumer<Trees.JavaBuilder>): ReactiveSelectorNode {
        return Trees.JavaBuilder.rootTree(
            blackboard(),
            builderConsumer
        ).also(trees::add)
    }

    /** Builds a tree from the Kotlin builder (Java-facing overload) and manages it. */
    @JvmName("kTree")
    fun tree(builderConsumer: Consumer<Trees.KotlinSelectorBuilder>): ReactiveSelectorNode {
        return Trees.KotlinBuilder.rootTree(
            blackboard(),
            builderConsumer
        ).also(trees::add)
    }

    /** Builds a tree from the Kotlin DSL and manages it. */
    @JvmName("kDSLTree")
    fun tree(builder: Trees.KotlinSelectorBuilder.() -> Unit): ReactiveSelectorNode {
        return Trees.KotlinBuilder.rootTree(
            blackboard(),
            builder
        ).also(trees::add)
    }

    /**
     * Builds a state machine from the Java builder and manages it; this is
     * the overload Java lambdas bind to (`stateMachine(b -> ...)` in an [ArchitecturalOpMode]). The
     * machine uses this runtime's shared blackboard(), even if the block
     * sets its own (the runtime's board is applied after the block runs).
     */
    fun stateMachine(block: Consumer<StateMachines.JavaBuilder>): StateMachine {
        return StateMachines.JavaBuilder.stateMachine(
            Consumer { b ->
                block.accept(b)
                b.blackboard(blackboard())
            }
        ).also(machines::add)
    }

    /**
     * Builds a state machine from the Kotlin builder (Java-facing overload)
     * and manages it. The machine uses this runtime's shared blackboard(),
     * even if the block sets its own.
     */
    @JvmName("kStateMachine")
    fun stateMachine(block: Consumer<StateMachines.KotlinBuilder>): StateMachine {
        val builder = StateMachines.KotlinBuilder()
        block.accept(builder)
        builder.blackboard(blackboard())
        return builder.build().also(machines::add)
    }

    /**
     * Builds a state machine from the Kotlin DSL and manages it. The
     * machine uses this runtime's shared blackboard(), even if the block
     * sets its own.
     */
    @JvmName("kDSLStateMachine")
    fun stateMachine(init: StateMachines.KotlinBuilder.() -> Unit): StateMachine {
        val builder = StateMachines.KotlinBuilder()
        builder.init()
        builder.blackboard(blackboard())
        return builder.build().also(machines::add)
    }

    /** Schedules a command on this runtime's scheduler (it gets the shared blackboard()). */
    fun schedule(command: Command): ScheduleResult = scheduler().schedule(command)

    /**
     * Builds a command with [CommandsBuilder] (Kotlin DSL) and schedules it
     * on this runtime's scheduler (it gets the shared blackboard()). Returns
     * the built command.
     *
     * ```
     * val auto = commands { // in ArchitecturalOpMode.build()
     *     runOnce({ intake.start() }, "intake")
     *     waitMs(500)
     *     runOnce({ shooter.fire() }, "shooter")
     * }
     * ```
     *
     * Scheduling happens immediately: if the installed scheduler's
     * active supplier is currently false, it rejects the command
     * while disabled — check
     * `scheduler().isScheduled(cmd)` in that case, or build with
     * [CommandsBuilder] directly and [schedule] it later.
     */
    @JvmName("commandsDsl")
    fun commands(init: CommandsBuilder.() -> Unit): CommandBase {
        val cmd = CommandsBuilder().apply(init).build()
        scheduler().schedule(cmd)
        return cmd
    }

    /** Builds a command with [CommandsBuilder] (Java-facing overload) and schedules it. See [commands]. */
    fun commands(block: Consumer<CommandsBuilder>): CommandBase {
        val builder = CommandsBuilder()
        block.accept(builder)
        val cmd = builder.build()
        scheduler().schedule(cmd)
        return cmd
    }

    /**
     * cmd1 triggers over [gamepad]'s buttons and analog triggers, bound to
     * this runtime's scheduler (so [tickAll] polls them):
     *
     * ```
     * // Java
     * gamepadTriggers(gamepad1).getA()
     *         .onTrue(Commands.runOnce(() -> intake.start(), "intake"));
     * gamepadTriggers(gamepad1).leftTrigger(0.5)
     *         .whileTrue(Commands.run(() -> shooter.spin(), "shooter"));
     * ```
     *
     * The same [GamepadTriggers] instance is returned for the same
     * [Gamepad] object, so bindings accumulate on one trigger per button.
     * In an [ArchitecturalOpMode], `gamepad1Triggers()` is the shortcut.
     * Bindings die with this runtime: [invalidateAll], [resetAll], and
     * [resetAndInitialize] drop them, and the next call builds fresh ones.
     */
    fun gamepadTriggers(gamepad: Gamepad): GamepadTriggers =
        gamepadTriggerCache.getOrPut(gamepad) {
            GamepadTriggers(gamepad, scheduler(), effectiveClock)
        }

    /**
     * The cmd2 (stream) twin of [gamepadTriggers]: same buttons, but each
     * accessor returns a cmd2 trigger that schedules streams on the shared
     * stream scheduler (polled by [tickAll]):
     *
     * ```
     * gamepadStreamTriggers(gamepad1).getA()
     *         .onTrue(Streams.runOnce(() -> intake.start()));
     * ```
     *
     * Same caching and lifetime as [gamepadTriggers]. In an
     * [ArchitecturalOpMode], `gamepad1StreamTriggers()` is the shortcut.
     */
    fun gamepadStreamTriggers(gamepad: Gamepad): GamepadStreamTriggers =
        gamepadStreamTriggerCache.getOrPut(gamepad) {
            GamepadStreamTriggers(gamepad)
        }

    /** Cancels a command scheduled through this manager. */
    fun cancel(command: Command) {
        scheduler().cancel(command)
    }

    /** Cancels every command scheduled through this manager. */
    fun cancelAllCommands() {
        scheduler().cancelAll()
    }

    /**
     * Starts every managed state machine from its first case. Call once,
     * in the OpMode's `start()` — machines do not start themselves the way
     * trees do on their first tick. Calling it again restarts every
     * machine from its first case (including finished ones).
     */
    fun startAll() {
        Logger.info(BAType.FTC, 
            "com.rmsftc.ftc: Manager Start",
            "startAll: starting ${machines.size} state machine(s)"
        )
        machines.forEach { it.start() }
    }

    /**
     * One loop tick for everything managed here: ticks every tree, updates
     * every machine, executes both schedulers (cmd1 and cmd2 streams),
     * ticks actors and the shared dataflow graph, and ticks every
     * registered GOAP agent. Call once per OpMode loop.
     *
     * This is the one place those shared runtimes are ticked: do not also
     * schedule [ArchitectureConverter.tickActors] / `fromNode` / `runNode`
     * streams, or call `Actors.tick()` / `Dataflow.tick()` yourself, in
     * the same OpMode — actors and dataflow would advance twice per loop.
     * Those converter streams are for OpModes that drive everything
     * through the stream scheduler instead of [tickAll].
     *
     * Loop time is measured every tick (see [lastLoopTimeMs]); a tick
     * over [loopOverrunThresholdMs] logs a throttled WARN under
     * [BAType.FTC] and raises [BAFault.LOOP_OVERRUN].
     */
    fun tickAll() {
        claimSharedRuntimes("tickAll")
        checkNotTicking("tickAll")
        ticking = true
        val startNanos = effectiveClock.nowNanos()
        try {
            trees.forEach { it.tick() }
            machines.forEach { it.update() }
            scheduler().execute()
            StreamScheduler.getInstance().execute()
            Actors.tick()
            Dataflow.tick()
            agents.forEach { it.tick() }
        } finally {
            ticking = false
            recordLoopTime(effectiveClock.nowNanos() - startNanos)
        }
    }

    /** Fails fast on a nested tick (see [ticking]). */
    private fun checkNotTicking(caller: String) {
        if (ticking) {
            throw IllegalStateException(
                "$caller() called from inside tickAll()/executeScheduler() " +
                    "(a tree action, case, or command ticking again): " +
                    "everything would advance twice in one loop. Tick " +
                    "once per loop, from the OpMode loop only."
            )
        }
    }

    /**
     * Loop-time bookkeeping for [tickAll]: updates last/max loop
     * time, and when a tick runs over [loopOverrunThresholdMs],
     * raises [BAFault.LOOP_OVERRUN] and logs a WARN under
     * [BAType.FTC] (caption `com.rmsftc.ftc: Loop Overrun`), throttled
     * to at most one line per second so a slow loop cannot flood
     * telemetry with its own warnings. The next on-time loop clears
     * the fault; the count keeps every overrun. Runs even when the
     * tick threw, so a crashing tick's time is still recorded.
     */
    private fun recordLoopTime(elapsedNanos: Long) {
        val elapsedMs = elapsedNanos / 1_000_000.0
        lastLoopTimeMsValue = elapsedMs
        if (elapsedMs > maxLoopTimeMsValue) {
            maxLoopTimeMsValue = elapsedMs
        }
        val threshold = loopOverrunThresholdMsValue
        if (threshold <= 0) {
            return
        }
        if (elapsedMs > threshold) {
            loopOverrunCountValue++
            Faults.raise(
                BAFault.LOOP_OVERRUN,
                "loop ${formatMs(elapsedMs)} ms over ${threshold} ms threshold"
            )
            val nowNanos = effectiveClock.nowNanos()
            if (lastOverrunLogNanos == Long.MIN_VALUE ||
                nowNanos - lastOverrunLogNanos >= OVERRUN_LOG_INTERVAL_NANOS
            ) {
                lastOverrunLogNanos = nowNanos
                Logger.warn(BAType.FTC, 
                    "com.rmsftc.ftc: Loop Overrun",
                    "tickAll took ${formatMs(elapsedMs)} ms " +
                        "(threshold ${threshold} ms, " +
                        "overruns $loopOverrunCountValue, " +
                        "max ${formatMs(maxLoopTimeMsValue)} ms)"
                )
            }
        } else {
            Faults.clear(BAFault.LOOP_OVERRUN)
        }
    }

    private fun formatMs(ms: Double): String =
        String.format(Locale.US, "%.1f", ms)

    /**
     * How long [tickAll] may take before it counts as a loop
     * overrun (WARN log, throttled to 1/second, plus the
     * [BAFault.LOOP_OVERRUN] fault). Default
     * [DEFAULT_LOOP_OVERRUN_THRESHOLD_MS] ms. Set 0 to disable
     * overrun detection; [lastLoopTimeMs]/[maxLoopTimeMs] keep
     * updating either way. Negative values are rejected.
     */
    fun setLoopOverrunThresholdMs(thresholdMs: Long) {
        require(thresholdMs >= 0) {
            "loop overrun threshold must be 0 (disabled) or more, " +
                "got $thresholdMs"
        }
        loopOverrunThresholdMsValue = thresholdMs
    }

    /** The current loop-overrun threshold in ms (0 = disabled). */
    fun loopOverrunThresholdMs(): Long = loopOverrunThresholdMsValue

    /** How long the most recent [tickAll] took, in ms (0 before the first). */
    fun lastLoopTimeMs(): Double = lastLoopTimeMsValue

    /** The slowest [tickAll] since construction/[resetLoopStats], in ms. */
    fun maxLoopTimeMs(): Double = maxLoopTimeMsValue

    /** How many [tickAll] calls ran over the threshold. */
    fun loopOverrunCount(): Long = loopOverrunCountValue

    /** Zeroes last/max loop time and the overrun count. */
    fun resetLoopStats() {
        lastLoopTimeMsValue = 0.0
        maxLoopTimeMsValue = 0.0
        loopOverrunCountValue = 0
        lastOverrunLogNanos = Long.MIN_VALUE
    }

    /**
     * Schedules a cmd2 stream on the shared stream scheduler and returns
     * the result: check it — a stream can be [StreamScheduleResult.QUEUED],
     * [StreamScheduleResult.REJECTED] (a conflicting stream that cannot be
     * interrupted), or [StreamScheduleResult.ALREADY_RUNNING] instead of
     * [StreamScheduleResult.SCHEDULED]. (This is cmd2's ScheduleResult;
     * [schedule] returns cmd1's.)
     */
    fun scheduleStream(stream: Stream<Boolean>): StreamScheduleResult =
        StreamScheduler.getInstance().schedule(stream)

    /** Cancels a stream scheduled with [scheduleStream] (no-op if not scheduled). */
    fun cancelStream(stream: Stream<Boolean>) {
        StreamScheduler.getInstance().cancel(stream)
    }

    /**
     * Registers a GOAP agent to tick every loop. Returns it. Registering
     * the same agent twice is a no-op (it would otherwise tick twice).
     */
    fun agent(agent: GoapAgent): GoapAgent {
        if (agent !in agents) {
            agents.add(agent)
        } else {
            Logger.warn(BAType.FTC, 
                "com.rmsftc.ftc: Duplicate Agent",
                "agent already registered; registering it again is a no-op"
            )
        }
        return agent
    }

    /**
     * Stops ticking [agent] (it is not stopped or reset — tick it yourself
     * or drop it). Returns true if it was registered.
     */
    fun removeAgent(agent: GoapAgent): Boolean = agents.remove(agent)

    fun agents(): List<GoapAgent> = agents.toList()

    /** Ticks every managed tree once and returns each result in creation order. */
    fun tickTrees(): List<NodeStatus> = trees.map { it.tick() }

    /** Updates every managed state machine once. */
    fun updateMachines() {
        machines.forEach { it.update() }
    }

    /**
     * Executes this runtime's scheduler once. Claims the shared runtimes
     * like [tickAll] does, so two runtimes cannot double-tick the shared
     * cmd1 scheduler through this path either.
     */
    fun executeScheduler() {
        claimSharedRuntimes("executeScheduler")
        checkNotTicking("executeScheduler")
        ticking = true
        try {
            scheduler().execute()
        } finally {
            ticking = false
        }
    }

    /**
     * Claims the shared runtimes (cmd1 shared scheduler, cmd2 stream
     * scheduler, actors, dataflow) for this runtime. The claim is held
     * until [invalidateAll], [resetAll], or [resetAndInitialize] releases
     * it. A different runtime ticking while the claim is held would
     * advance every shared runtime a second time per loop, so it fails
     * fast instead. Teardown through any runtime releases the claim, so
     * the next OpMode (or test) can tick even if the previous owner never
     * cleaned up after itself.
     */
    private fun claimSharedRuntimes(caller: String) {
        synchronized(ArchitectureRuntime::class.java) {
            val owner = activeTicker
            if (owner != null && owner !== this) {
                throw IllegalStateException(
                    "$caller() called on a second ArchitectureRuntime/" +
                        "ArchitecturalOpMode while another one is already " +
                        "ticking the shared schedulers/actors/dataflow: " +
                        "everything would advance twice per loop. Tick " +
                        "only one OpMode/manager, and invalidateAll() " +
                        "the old one before ticking a new one."
                )
            }
            activeTicker = this
        }
    }

    /** Releases the shared-runtime tick claim, whoever holds it. */
    private fun releaseSharedRuntimes() {
        synchronized(ArchitectureRuntime::class.java) {
            activeTicker = null
        }
    }

    /**
     * Aborts every managed tree and machine, cancels every scheduled
     * command, and resets every shared runtime (cmd2 stream scheduler,
     * actors, dataflow) so no subscriptions, triggers, or stateful nodes
     * leak into the next OpMode. Registered agents are dropped and the
     * blackboard() is cleared (values and callbacks — copy out anything
     * needed later before calling). Every step runs even if an earlier
     * one throws; the first exception is rethrown afterward. Dataflow
     * graphs and streams built before this call are dead afterward —
     * rebuild them for the next run. Releases the [tickAll] claim.
     */
    fun invalidateAll() {
        Logger.info(BAType.FTC, 
            "com.rmsftc.ftc: Manager Invalidate",
            "invalidateAll: ${trees.size} tree(s), ${machines.size} " +
                "machine(s), ${agents.size} agent(s)"
        )
        runAllCleanup(
            "trees" to { trees.forEach { it.invalidate() } },
            "machines" to { machines.forEach { it.stop() } },
            "cmd1 scheduler" to { scheduler().reset() },
            "cmd2 scheduler" to { StreamScheduler.getInstance().reset() },
            "actors" to { Actors.reset() },
            "dataflow" to { Dataflow.reset() },
            "agents" to { agents.clear() },
            "gamepad triggers" to { gamepadTriggerCache.clear() },
            "gamepad stream triggers" to { gamepadStreamTriggerCache.clear() },
            // Last: trees/machines/commands may still read the board
            // while stopping. Clears values and callbacks so nothing
            // stale leaks into the next OpMode.
            "blackboard()" to { blackboard().clearAll() },
            "tick claim" to { releaseSharedRuntimes() }
        )
    }

    /**
     * Returns every managed tree and machine to its never-started state,
     * cancels every command, and resets every shared runtime (see
     * [invalidateAll] — dataflow graphs and streams must be rebuilt
     * afterward; trees and machines may be reused). Registered agents
     * are dropped and the blackboard() is cleared. Every step runs even
     * if an earlier one throws. Releases the [tickAll] claim.
     */
    fun resetAll() {
        Logger.info(BAType.FTC, 
            "com.rmsftc.ftc: Manager Reset",
            "resetAll: ${trees.size} tree(s), ${machines.size} " +
                "machine(s), ${agents.size} agent(s) dropped"
        )
        runAllCleanup(
            "trees" to { trees.forEach { it.reset() } },
            "machines" to { machines.forEach { it.reset() } },
            "cmd1 scheduler" to { scheduler().reset() },
            "cmd2 scheduler" to { StreamScheduler.getInstance().reset() },
            "actors" to { Actors.reset() },
            "dataflow" to { Dataflow.reset() },
            "agents" to { agents.clear() },
            "gamepad triggers" to { gamepadTriggerCache.clear() },
            "gamepad stream triggers" to { gamepadStreamTriggerCache.clear() },
            "blackboard()" to { blackboard().clearAll() },
            "tick claim" to { releaseSharedRuntimes() }
        )
    }

    /**
     * Runs every cleanup step, logging each failure, then rethrows the
     * first one, if any. Failures past the first would otherwise be
     * swallowed, so each is logged at ERROR with its step name.
     */
    private fun runAllCleanup(vararg steps: Pair<String, () -> Unit>) {
        var failure: Throwable? = null
        for ((name, step) in steps) {
            try {
                step()
            } catch (t: Throwable) {
                Logger.error(BAType.FTC, 
                    "com.rmsftc.ftc: Cleanup Error",
                    "cleanup step '$name' threw: $t"
                )
                if (failure == null) {
                    failure = t
                }
            }
        }
        failure?.let { throw it }
    }

    /**
     * Enables every module's DEBUG/INFO events in FTCUtils' Logger:
     * every module already logs straight to Logger under its own
     * `logging.LogType` (no per-module Log wrapper, no sink wiring),
     * so this only opts every [BAType] — and the module type it
     * mirrors — in. Call once, e.g. in build(). For quiet-by-default
     * telemetry, use [enableLogging] instead; to enable only some
     * types' info events, use [wireLogging] with types.
     */
    fun wireLogging() {
        wireLogging(*BAType.values())
    }

    /**
     * [wireLogging] with type filtering: only [types]' DEBUG/INFO
     * events reach Logger's sinks; WARN and ERROR from every type
     * always pass, so a quiet configuration never hides a problem.
     * `wireLogging(BAType.CMD2, BAType.GOAP)` enables just those two
     * modules' info events. The filtering itself is FTCUtils Logger's
     * type filter, so it applies to every attached log system (not
     * just telemetry). Each [BAType] enables its mirrored module
     * type directly (see [BAType.moduleType]); only [BAType] values
     * and their module types are touched, so types you enabled
     * yourself stay enabled.
     */
    fun wireLogging(vararg types: BAType) {
        val enabled = types.toSet()
        for (type in BAType.values()) {
            Logger.setTypeEnabled(type, type in enabled)
            Logger.setTypeEnabled(type.moduleType(), type in enabled)
        }
        wireFaults()
    }

    /**
     * Routes every module's named faults into the [Faults] registry:
     * cmd1/cmd2 scheduler rejections, actor dead letters, and GOAP
     * no-plan raise their [BAFault] (counted, active until the module
     * recovers). [wireLogging] and [enableLogging] call this for you;
     * call it alone to get fault counts without touching log wiring.
     * Quiet: only fault transitions log — read
     * `Faults.telemetryLine()` for the one-line summary.
     */
    fun wireFaults() {
        Cmd1Faults.setSink(object : com.rmsftc.cmd1.logging.Faults.Sink {
            override fun raise(
                fault: com.rmsftc.cmd1.logging.Fault, detail: String
            ) = Faults.raise(BAFault.CMD1_COMMAND_REJECTED, detail)

            override fun clear(fault: com.rmsftc.cmd1.logging.Fault) =
                Faults.clear(BAFault.CMD1_COMMAND_REJECTED)
        })
        Cmd2Faults.setSink(object : com.rmsftc.cmd2.logging.Faults.Sink {
            override fun raise(
                fault: com.rmsftc.cmd2.logging.Fault, detail: String
            ) = Faults.raise(BAFault.CMD2_COMMAND_REJECTED, detail)

            override fun clear(fault: com.rmsftc.cmd2.logging.Fault) =
                Faults.clear(BAFault.CMD2_COMMAND_REJECTED)
        })
        ActorsFaults.setSink(object : com.rmsftc.actors.logging.Faults.Sink {
            override fun raise(
                fault: com.rmsftc.actors.logging.Fault, detail: String
            ) = Faults.raise(BAFault.ACTOR_DEAD_LETTER, detail)

            override fun clear(fault: com.rmsftc.actors.logging.Fault) =
                Faults.clear(BAFault.ACTOR_DEAD_LETTER)
        })
        GoapFaults.setSink(object : com.rmsftc.goap.logging.Faults.Sink {
            override fun raise(
                fault: com.rmsftc.goap.logging.Fault, detail: String
            ) = Faults.raise(BAFault.GOAP_NO_PLAN, detail)

            override fun clear(fault: com.rmsftc.goap.logging.Fault) =
                Faults.clear(BAFault.GOAP_NO_PLAN)
        })
    }

    /**
     * Logs to telemetry: attaches FTCUtils' telemetry log sink
     * ([LogSinks.telemetry]), which writes every event that reaches
     * Logger to the OpMode telemetry as `[LEVEL TYPE] data`. This
     * alone does not change type filtering; [enableLogging] is the
     * one-call quiet-by-default setup.
     *
     * Only one telemetry logger is attached at a time: calling this again
     * (on this manager or a new one, e.g. next OpMode run) detaches the
     * previous telemetry logger instead of doubling the output. Keep the
     * returned instance and call `Logger.removeLogger(it)` to detach it
     * early.
     */
    fun telemetryLogger(telemetry: Telemetry): LogSystem {
        val logger = LogSinks.telemetry(telemetry)
        synchronized(ArchitectureRuntime::class.java) {
            currentTelemetryLogger?.let(Logger::removeLogger)
            Logger.attachLogger(logger)
            currentTelemetryLogger = logger
        }
        return logger
    }

    /**
     * One-call logging setup, quiet by default: [wireLogging] with no
     * types enabled (only WARN and ERROR events from any module, plus
     * untagged UTILITY events, reach the sinks) plus [telemetryLogger]
     * (write log lines to [telemetry]). Call once, e.g. in `build()`.
     * Returns the telemetry logger; calling again replaces it (see
     * [telemetryLogger]).
     *
     * To watch a module's lifecycle events too, opt its type in:
     * `enableLogging(telemetry, BAType.CMD2, BAType.GOAP)`.
     */
    fun enableLogging(telemetry: Telemetry): LogSystem {
        wireLogging(*emptyArray<BAType>())
        return telemetryLogger(telemetry)
    }

    /**
     * [enableLogging] with [types] opted in: those types' DEBUG/INFO
     * events reach telemetry as well as every type's WARN/ERROR.
     * `enableLogging(telemetry, BAType.CMD1)` watches cmd1 command
     * lifecycle; everything else stays quiet unless it warns or fails.
     */
    fun enableLogging(telemetry: Telemetry, vararg types: BAType): LogSystem {
        wireLogging(*types)
        return telemetryLogger(telemetry)
    }

    /**
     * [enableLogging] with the crash-capture option:
     * `enableLogging(telemetry, true, BAType.CMD2)` also installs
     * [CrashCapture] (FTCUtils crash capture logs/flushes/chains,
     * and [BAFault.CRASH] raises). Crash capture is off unless asked for here
     * or via [installCrashCapture] — quiet defaults. Passing false
     * leaves any existing installation alone (use
     * `CrashCapture.uninstall()` to remove it).
     */
    fun enableLogging(
        telemetry: Telemetry,
        crashCapture: Boolean,
        vararg types: BAType
    ): LogSystem {
        if (crashCapture) {
            installCrashCapture()
        }
        return enableLogging(telemetry, *types)
    }

    /**
     * Opts in to crash capture without touching log wiring: see
     * [CrashCapture]. Idempotent.
     */
    fun installCrashCapture() {
        CrashCapture.install()
    }

    /**
     * Opts in to FTCUtils' daemon thread ([Daemons]): one background
     * thread ticking registered daemons, with FTCUtils' daemon
     * `Clock` snapshot ticked first. Off unless called — nothing in
     * BA starts a thread for you. Call e.g. in `build()`; pair with
     * [stopDaemons] in `onStop()`. Starting while already running is
     * a no-op. Note the daemon Clock's dt is the daemon tick
     * interval, not OpMode loop dt; BA's own loop timing still uses
     * the runtime's core `Clock`.
     */
    fun enableDaemons() {
        Daemons.start()
    }

    /** [enableDaemons] with an explicit daemon period in milliseconds. */
    fun enableDaemons(periodMillis: Long) {
        Daemons.start(periodMillis)
    }

    /** Stops the FTCUtils daemon thread. No-op if not running. */
    fun stopDaemons() {
        Daemons.stop()
    }

    /** Whether the FTCUtils daemon thread is running. */
    fun daemonsRunning(): Boolean = Daemons.isRunning()

    /**
     * Opts in to FTCUtils' UtilDashboard: creates the dashboard, adds
     * the read-only live inspector page ([inspector], at
     * `http://<robot-ip>:20373/inspector`), and starts its server
     * (default port 20373). Off unless called — BA never starts a
     * server for you. Returns the dashboard so you can add
     * pages/config; pair with [stopDashboard] in `onStop()`. There
     * is no auth on the dashboard: only enable it where that is
     * acceptable.
     */
    /**
     * The live inspector for this runtime: shared cmd1/cmd2 schedulers,
     * actor system, dataflow runtime, the shared blackboard (register
     * watched keys on it), and every machine/tree/agent built through
     * this runtime — including ones built after this call. The same
     * inspector is returned every time, so registrations stick.
     * [enableDashboard] serves it as a page; you can also snapshot it
     * yourself for telemetry or tests.
     */
    fun inspector(): Inspector {
        val current = inspectorInstance ?: Inspector.create()
            .stateMachines { machines() }
            .trees { trees() }
            .agents { agents() }
            .also { inspectorInstance = it }
        // Refresh the shared-instance sections on every call: a custom
        // scheduler/system installed after the inspector was built must
        // be the one shown.
        current.cmd1Scheduler(Scheduler.instance)
        current.cmd2Scheduler(StreamScheduler.getInstance())
        current.actorSystem(ActorSystem.getInstance())
        current.dataflowRuntime(DataflowRuntime.getInstance())
        current.watchBlackboard("shared", blackboard())
        return current
    }

    private var inspectorInstance: Inspector? = null

    fun enableDashboard(): UtilDashboard =
        UtilDashboard.create().addPage(InspectorPage(inspector())).start()

    /** Stops the shared UtilDashboard server, if it is running. */
    fun stopDashboard() {
        UtilDashboard.getInstance().stop()
    }

    /**
     * Logs a one-line session header (caption
     * `com.rmsftc.ftc: Session`): OpMode name, wall-clock start time,
     * which [BAType]s are opted in, and the current fault line. Call
     * once after [enableLogging], e.g. in `build()`; [ArchitecturalOpMode]
     * calls it for you after `build()`. The header is untagged
     * (UTILITY) INFO, so it reaches telemetry/file sinks even in the
     * quiet configuration — that is the point of a header — while
     * everything else stays filtered. Returns the header text.
     */
    fun logSessionHeader(opModeName: String): String {
        val header = sessionHeader(opModeName)
        Logger.info("com.rmsftc.ftc: Session", header)
        return header
    }

    /** The session-header text [logSessionHeader] logs, without logging it. */
    fun sessionHeader(opModeName: String): String {
        val enabled = BAType.values().filter { Logger.isTypeEnabled(it) }
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            .format(Date())
        return "opMode=$opModeName, started=$stamp, " +
            "enabledTypes=" +
            (if (enabled.isEmpty()) "none (quiet)"
             else enabled.joinToString(",") { it.label() }) +
            ", " + Faults.telemetryLine()
    }

    /**
     * The per-OpMode log file name for a session starting now
     * (FTCUtils [LogSession] naming:
     * `yyyy-MM-dd_HHmmss_<OpMode>.log`, name sanitized), so each run
     * gets its own file instead of one growing log.
     */
    fun sessionLogFileName(opModeName: String): String =
        LogSession(opModeName).fileName()

    /**
     * Attaches a per-OpMode file log (FTCUtils [FileLogSystem] for a
     * [LogSession]) under `/sdcard/FIRST/`, named by
     * [sessionLogFileName] with the session header (start time,
     * OpMode) at the top of the file. The file gets exactly what
     * telemetry gets (quiet filtering applies), flushed per line, so
     * a crash keeps its tail. Keep the returned sink and `close()` it
     * at OpMode stop (after `Logger.removeLogger(it)`). Returns null
     * — and logs a WARN — if the file cannot be opened; file logging
     * must not crash the OpMode. Opt-in only: nothing calls this for
     * you. For battery/version metadata in the header, attach
     * FTCUtils' `LogSinks.sessionFile(hardwareMap, name)` directly.
     */
    fun enableFileLogging(opModeName: String): FileLogSystem? =
        enableFileLogging(opModeName, File("/sdcard/FIRST"))

    /** [enableFileLogging] into a chosen [directory] (tests, other storage). */
    fun enableFileLogging(opModeName: String, directory: File): FileLogSystem? {
        val session = LogSession(opModeName)
        return try {
            val sink = FileLogSystem.forSession(directory, session)
            Logger.attachLogger(sink)
            sink
        } catch (e: IOException) {
            Logger.warn(BAType.FTC, 
                "com.rmsftc.ftc: File Log",
                "could not open log file ${session.fileIn(directory)}: $e"
            )
            null
        }
    }

    companion object {
        /** Default [loopOverrunThresholdMs]: a tick over this many ms is an overrun. */
        const val DEFAULT_LOOP_OVERRUN_THRESHOLD_MS: Long = 50

        /** Minimum spacing between loop-overrun WARN lines. */
        private const val OVERRUN_LOG_INTERVAL_NANOS: Long = 1_000_000_000L

        /** The one attached telemetry logger, if any (see [telemetryLogger]). */
        @Volatile
        private var currentTelemetryLogger: LogSystem? = null

        /** The runtime currently claiming the shared runtimes, if any
         * (see [claimSharedRuntimes]). Guarded by the class lock. */
        private var activeTicker: ArchitectureRuntime? = null
    }

    /**
     * The deprecated [ArchitectureManager] view of this runtime, for
     * [ArchitecturalOpMode]'s legacy `manager` field / `build(manager)`:
     * same state, so building through the manager and ticking through
     * the OpMode (or the reverse) cannot diverge.
     */
    fun managerView(): ArchitectureManager = ArchitectureManager(this)
}


/**
 * Deprecated direct entry point, kept for compatibility: extend
 * [ArchitecturalOpMode] and call its delegate methods (`tree(...)`,
 * `stateMachine(...)`, `commands(...)`, `schedule(...)`,
 * `enableLogging(...)`, ...) from `build()` instead of holding a
 * manager.
 *
 * This class holds no state of its own — every method forwards to the
 * internal runtime that also backs [ArchitecturalOpMode]'s delegates,
 * so the manager view and the OpMode view can never diverge. The
 * runtime's isolation rules apply unchanged: the blackboard is cleared
 * on [invalidateAll]/[resetAll]/[resetAndInitialize] (values do not
 * persist across OpModes), and only one manager/OpMode may tick the
 * shared runtimes at a time (a second [tickAll] before the first is
 * invalidated throws instead of double-ticking).
 *
 * @param clock nanosecond clock for loop timing and trigger debounce;
 *   null (the default) means the system clock. The scheduler is always
 *   the shared [Scheduler.instance]; install a different one (e.g. a
 *   [QueueScheduler]) with `Scheduler.setInstance(...)` first.
 */
@Deprecated(
    "Use ArchitecturalOpMode and its delegate methods (tree/stateMachine/" +
        "commands/schedule/enableLogging/... in build()) instead of " +
        "holding an ArchitectureManager directly"
)
class ArchitectureManager internal constructor(
    private val runtime: ArchitectureRuntime
) {
    @JvmOverloads
    constructor(
        clock: Clock? = null
    ) : this(ArchitectureRuntime(clock))

    /** The shared blackboard: trees, machines, and scheduled commands all use it. */
    fun blackboard(): Blackboard = runtime.blackboard()

    /**
     * The scheduler commands run on: always the shared
     * [Scheduler.instance], typed as the [Scheduler] interface (the
     * installed instance may be a [QueueScheduler]). Cast to
     * [SchedulerImpl] for impl-only accessors.
     */
    fun scheduler(): Scheduler = runtime.scheduler()

    /** Aborts and clears everything, blackboard included; next build starts empty. */
    fun resetAndInitialize() = runtime.resetAndInitialize()

    /** The trees built through this manager, in creation order. */
    fun trees(): List<ReactiveSelectorNode> = runtime.trees()

    /** The state machines built through this manager, in creation order. */
    fun machines(): List<StateMachine> = runtime.machines()

    /** Builds a tree from the Java builder and manages it. */
    fun tree(builderConsumer: Consumer<Trees.JavaBuilder>): ReactiveSelectorNode =
        runtime.tree(builderConsumer)

    /** Builds a tree from the Kotlin builder (Java-facing overload) and manages it. */
    @JvmName("kTree")
    fun tree(builderConsumer: Consumer<Trees.KotlinSelectorBuilder>): ReactiveSelectorNode =
        runtime.tree(builderConsumer)

    /** Builds a tree from the Kotlin DSL and manages it. */
    @JvmName("kDSLTree")
    fun tree(builder: Trees.KotlinSelectorBuilder.() -> Unit): ReactiveSelectorNode =
        runtime.tree(builder)

    /** Builds a state machine from the Java builder and manages it. */
    fun stateMachine(block: Consumer<StateMachines.JavaBuilder>): StateMachine =
        runtime.stateMachine(block)

    /** Builds a state machine from the Kotlin builder (Java-facing overload). */
    @JvmName("kStateMachine")
    fun stateMachine(block: Consumer<StateMachines.KotlinBuilder>): StateMachine =
        runtime.stateMachine(block)

    /** Builds a state machine from the Kotlin DSL and manages it. */
    @JvmName("kDSLStateMachine")
    fun stateMachine(init: StateMachines.KotlinBuilder.() -> Unit): StateMachine =
        runtime.stateMachine(init)

    /** Schedules a command on this manager's scheduler. */
    fun schedule(command: Command): ScheduleResult = runtime.schedule(command)

    /** Builds a command with [CommandsBuilder] (Kotlin DSL) and schedules it. */
    @JvmName("commandsDsl")
    fun commands(init: CommandsBuilder.() -> Unit): CommandBase =
        runtime.commands(init)

    /** Builds a command with [CommandsBuilder] (Java-facing overload) and schedules it. */
    fun commands(block: Consumer<CommandsBuilder>): CommandBase =
        runtime.commands(block)

    /** cmd1 triggers over [gamepad], bound to this manager's scheduler. */
    fun gamepadTriggers(gamepad: Gamepad): GamepadTriggers =
        runtime.gamepadTriggers(gamepad)

    /** The cmd2 (stream) twin of [gamepadTriggers]. */
    fun gamepadStreamTriggers(gamepad: Gamepad): GamepadStreamTriggers =
        runtime.gamepadStreamTriggers(gamepad)

    /** Cancels a command scheduled through this manager. */
    fun cancel(command: Command) = runtime.cancel(command)

    /** Cancels every command scheduled through this manager. */
    fun cancelAllCommands() = runtime.cancelAllCommands()

    /** Starts every managed state machine from its first case. */
    fun startAll() = runtime.startAll()

    /**
     * One loop tick for everything managed here. Only one
     * manager/OpMode may tick at a time; see the class docs.
     */
    fun tickAll() = runtime.tickAll()

    /** Ticks every managed tree once and returns each result in creation order. */
    fun tickTrees(): List<NodeStatus> = runtime.tickTrees()

    /** Updates every managed state machine once. */
    fun updateMachines() = runtime.updateMachines()

    /** Executes this manager's scheduler once (claims the shared runtimes). */
    fun executeScheduler() = runtime.executeScheduler()

    /**
     * Aborts everything, cancels every command, resets every shared
     * runtime, and clears the blackboard, so nothing leaks into the
     * next OpMode. Registered agents are dropped.
     */
    fun invalidateAll() = runtime.invalidateAll()

    /** Like [invalidateAll], but trees/machines return to never-started. */
    fun resetAll() = runtime.resetAll()

    /** Loop-overrun threshold for [tickAll] in ms (0 disables detection). */
    fun setLoopOverrunThresholdMs(thresholdMs: Long) =
        runtime.setLoopOverrunThresholdMs(thresholdMs)

    /** The current loop-overrun threshold in ms (0 = disabled). */
    fun loopOverrunThresholdMs(): Long = runtime.loopOverrunThresholdMs()

    /** How long the most recent [tickAll] took, in ms. */
    fun lastLoopTimeMs(): Double = runtime.lastLoopTimeMs()

    /** The slowest [tickAll] since construction/[resetLoopStats], in ms. */
    fun maxLoopTimeMs(): Double = runtime.maxLoopTimeMs()

    /** How many [tickAll] calls ran over the threshold. */
    fun loopOverrunCount(): Long = runtime.loopOverrunCount()

    /** Zeroes last/max loop time and the overrun count. */
    fun resetLoopStats() = runtime.resetLoopStats()

    /** Schedules a cmd2 stream on the shared stream scheduler. */
    fun scheduleStream(stream: Stream<Boolean>): StreamScheduleResult =
        runtime.scheduleStream(stream)

    /** Cancels a stream scheduled with [scheduleStream]. */
    fun cancelStream(stream: Stream<Boolean>) = runtime.cancelStream(stream)

    /** Registers a GOAP agent to tick every loop. Returns it. */
    fun agent(agent: GoapAgent): GoapAgent = runtime.agent(agent)

    /** Stops ticking [agent]. Returns true if it was registered. */
    fun removeAgent(agent: GoapAgent): Boolean = runtime.removeAgent(agent)

    /** The registered GOAP agents, in registration order. */
    fun agents(): List<GoapAgent> = runtime.agents()

    /** Enables every module's DEBUG/INFO log events. */
    fun wireLogging() = runtime.wireLogging()

    /** Enables only [types]' DEBUG/INFO events; WARN/ERROR always pass. */
    fun wireLogging(vararg types: BAType) = runtime.wireLogging(*types)

    /** Routes every module's named faults into the [Faults] registry. */
    fun wireFaults() = runtime.wireFaults()

    /** Attaches the telemetry log sink (replacing any previous one). */
    fun telemetryLogger(telemetry: Telemetry): LogSystem =
        runtime.telemetryLogger(telemetry)

    /** One-call quiet-by-default logging setup. */
    fun enableLogging(telemetry: Telemetry): LogSystem =
        runtime.enableLogging(telemetry)

    /** [enableLogging] with [types] opted in. */
    fun enableLogging(telemetry: Telemetry, vararg types: BAType): LogSystem =
        runtime.enableLogging(telemetry, *types)

    /** [enableLogging] with the crash-capture option. */
    fun enableLogging(
        telemetry: Telemetry,
        crashCapture: Boolean,
        vararg types: BAType
    ): LogSystem = runtime.enableLogging(telemetry, crashCapture, *types)

    /** Opts in to crash capture without touching log wiring. Idempotent. */
    fun installCrashCapture() = runtime.installCrashCapture()

    /** Opts in to the FTCUtils daemon thread. Pair with [stopDaemons]. */
    fun enableDaemons() = runtime.enableDaemons()

    /** [enableDaemons] with an explicit daemon period in milliseconds. */
    fun enableDaemons(periodMillis: Long) = runtime.enableDaemons(periodMillis)

    /** Stops the FTCUtils daemon thread. No-op if not running. */
    fun stopDaemons() = runtime.stopDaemons()

    /** Whether the FTCUtils daemon thread is running. */
    fun daemonsRunning(): Boolean = runtime.daemonsRunning()

    /** The live inspector for this manager's runtime (see [ArchitectureRuntime.inspector]). */
    fun inspector(): Inspector = runtime.inspector()

    /** Opts in to the FTCUtils UtilDashboard (with inspector page) and starts its server. */
    fun enableDashboard(): UtilDashboard = runtime.enableDashboard()

    /** Stops the shared UtilDashboard server, if it is running. */
    fun stopDashboard() = runtime.stopDashboard()

    /** Logs the one-line session header for [opModeName]; returns its text. */
    fun logSessionHeader(opModeName: String): String =
        runtime.logSessionHeader(opModeName)

    /** The session-header text [logSessionHeader] logs, without logging it. */
    fun sessionHeader(opModeName: String): String =
        runtime.sessionHeader(opModeName)

    /** The per-OpMode log file name for a session starting now. */
    fun sessionLogFileName(opModeName: String): String =
        runtime.sessionLogFileName(opModeName)

    /** Attaches a per-OpMode file log under `/sdcard/FIRST/`. Opt-in only. */
    fun enableFileLogging(opModeName: String): FileLogSystem? =
        runtime.enableFileLogging(opModeName)

    /** [enableFileLogging] into a chosen [directory]. */
    fun enableFileLogging(opModeName: String, directory: File): FileLogSystem? =
        runtime.enableFileLogging(opModeName, directory)

    companion object {
        /** Default [loopOverrunThresholdMs]: a tick over this many ms is an overrun. */
        const val DEFAULT_LOOP_OVERRUN_THRESHOLD_MS: Long =
            ArchitectureRuntime.DEFAULT_LOOP_OVERRUN_THRESHOLD_MS
    }
}

/**
 * The behavior-tree builders, moved here from the behaviorTrees module so
 * OpMode code has one place to look. Build a tree with
 * [Trees.JavaBuilder] from Java or [Trees.KotlinBuilder] from Kotlin, or
 * through the `tree` delegate.
 */
object Trees {

    @DslMarker
    annotation class BTMarker

    @BTMarker
    abstract class NodeGroupBuilder(protected val blackboard: Blackboard) {
        val children = mutableListOf<BehaviorNode>()

        fun node(node: BehaviorNode): NodeGroupBuilder {
            children.add(node)
            return this
        }

        @JvmName("sequenceDsl")
        fun sequence(name: String, init: KotlinSequenceBuilder.() -> Unit): NodeGroupBuilder {
            children.add(KotlinSequenceBuilder(name, blackboard).apply(init).build())
            return this
        }

        fun sequence(name: String, init: Consumer<KotlinSequenceBuilder>): NodeGroupBuilder {
            children.add(KotlinSequenceBuilder(name, blackboard).apply { init.accept(this) }.build())
            return this
        }

        // A selector in this DSL is a reactive selector: it re-ticks
        // from the first child on every tick. See reactiveSelector(),
        // which is the same node under its explicit name.
        @JvmName("selectorDsl")
        fun selector(name: String, init: KotlinSelectorBuilder.() -> Unit): NodeGroupBuilder {
            children.add(KotlinSelectorBuilder(name, blackboard).apply(init).build())
            return this
        }

        fun selector(name: String, init: Consumer<KotlinSelectorBuilder>): NodeGroupBuilder {
            children.add(KotlinSelectorBuilder(name, blackboard).apply { init.accept(this) }.build())
            return this
        }

        @JvmName("reactiveSelectorDsl")
        fun reactiveSelector(name: String, init: KotlinSelectorBuilder.() -> Unit): NodeGroupBuilder {
            selector(name, init)
            return this
        }

        fun reactiveSelector(name: String, init: Consumer<KotlinSelectorBuilder>): NodeGroupBuilder {
            selector(name, init)
            return this
        }

        @JvmName("fallbackDsl")
        fun fallback(name: String, init: KotlinSelectorBuilder.() -> Unit): NodeGroupBuilder {
            requireBuilderName("fallback", name)
            val nested = KotlinSelectorBuilder(name, blackboard).apply(init)
            children.add(FallbackNode(name, blackboard, nested.children.toList()))
            return this
        }

        fun fallback(name: String, init: Consumer<KotlinSelectorBuilder>): NodeGroupBuilder {
            requireBuilderName("fallback", name)
            val nested = KotlinSelectorBuilder(name, blackboard).apply { init.accept(this) }
            children.add(FallbackNode(name, blackboard, nested.children.toList()))
            return this
        }

        @JvmName("conditionDsl")
        fun condition(name: String, check: () -> Boolean): NodeGroupBuilder {
            requireBuilderName("condition", name)
            children.add(ConditionNode(name, blackboard, check))
            return this
        }

        /** A condition node (Java-facing overload: `condition("full", () -> intake.isFull())`). */
        fun condition(name: String, check: BooleanSupplier): NodeGroupBuilder {
            requireBuilderName("condition", name)
            children.add(ConditionNode(name, blackboard, check))
            return this
        }

        fun action(name: String, start: (() -> Unit)? = null, tick: () -> NodeStatus, end: (() -> Unit)? = null): NodeGroupBuilder {
            requireBuilderName("action", name)
            children.add(ActionNode(name, blackboard, start, tick, end))
            return this
        }

        /** Tick-only Kotlin action: `action("score") { NodeStatus.SUCCESS }`. */
        @JvmSynthetic
        fun action(name: String, tick: () -> NodeStatus): NodeGroupBuilder =
            action(name, null, tick, null)

        fun action(name: String, start: Runnable? = null, tick: Supplier<NodeStatus>, end: Runnable? = null): NodeGroupBuilder {
            requireBuilderName("action", name)
            children.add(ActionNode(name, blackboard, { start?.run() }, tick, { end?.run() }))
            return this
        }

        /** Tick-only action: no start or end callbacks (Java-facing form). */
        fun action(name: String, tick: Supplier<NodeStatus>): NodeGroupBuilder {
            action(name, null, tick, null)
            return this
        }

        // Decorators wrap exactly one child. The block forms require the
        // block to build a single node (wrap several nodes in sequence()
        // first); the node forms take an already-built node.
        private fun singleChild(decoratorKind: String, decoratorName: String, nested: KotlinSelectorBuilder): BehaviorNode {
            require(nested.children.size == 1) {
                "$decoratorKind \"$decoratorName\" requires exactly one child node, " +
                    "but the block built ${nested.children.size}"
            }
            return nested.children.single()
        }

        @JvmName("inverterDsl")
        fun inverter(name: String, init: KotlinSelectorBuilder.() -> Unit): NodeGroupBuilder {
            requireBuilderName("inverter", name)
            val nested = KotlinSelectorBuilder(name, blackboard).apply(init)
            children.add(InverterNode(name, blackboard, singleChild("inverter", name, nested)))
            return this
        }

        fun inverter(name: String, init: Consumer<KotlinSelectorBuilder>): NodeGroupBuilder {
            requireBuilderName("inverter", name)
            val nested = KotlinSelectorBuilder(name, blackboard).apply { init.accept(this) }
            children.add(InverterNode(name, blackboard, singleChild("inverter", name, nested)))
            return this
        }

        fun inverter(name: String, child: BehaviorNode): NodeGroupBuilder {
            requireBuilderName("inverter", name)
            children.add(InverterNode(name, blackboard, child))
            return this
        }

        @JvmName("succeederDsl")
        fun succeeder(name: String, init: KotlinSelectorBuilder.() -> Unit): NodeGroupBuilder {
            requireBuilderName("succeeder", name)
            val nested = KotlinSelectorBuilder(name, blackboard).apply(init)
            children.add(SucceederNode(name, blackboard, singleChild("succeeder", name, nested)))
            return this
        }

        fun succeeder(name: String, init: Consumer<KotlinSelectorBuilder>): NodeGroupBuilder {
            requireBuilderName("succeeder", name)
            val nested = KotlinSelectorBuilder(name, blackboard).apply { init.accept(this) }
            children.add(SucceederNode(name, blackboard, singleChild("succeeder", name, nested)))
            return this
        }

        fun succeeder(name: String, child: BehaviorNode): NodeGroupBuilder {
            requireBuilderName("succeeder", name)
            children.add(SucceederNode(name, blackboard, child))
            return this
        }

        @JvmName("retryDsl")
        fun retry(name: String, maxAttempts: Int, init: KotlinSelectorBuilder.() -> Unit): NodeGroupBuilder {
            requireBuilderName("retry", name); require(maxAttempts >= 1) { "retry \"$name\" maxAttempts must be >= 1, was $maxAttempts" }
            val nested = KotlinSelectorBuilder(name, blackboard).apply(init)
            children.add(RetryNode(name, blackboard, maxAttempts, singleChild("retry", name, nested)))
            return this
        }

        fun retry(name: String, maxAttempts: Int, init: Consumer<KotlinSelectorBuilder>): NodeGroupBuilder {
            requireBuilderName("retry", name); require(maxAttempts >= 1) { "retry \"$name\" maxAttempts must be >= 1, was $maxAttempts" }
            val nested = KotlinSelectorBuilder(name, blackboard).apply { init.accept(this) }
            children.add(RetryNode(name, blackboard, maxAttempts, singleChild("retry", name, nested)))
            return this
        }

        fun retry(name: String, maxAttempts: Int, child: BehaviorNode): NodeGroupBuilder {
            requireBuilderName("retry", name); require(maxAttempts >= 1) { "retry \"$name\" maxAttempts must be >= 1, was $maxAttempts" }
            children.add(RetryNode(name, blackboard, maxAttempts, child))
            return this
        }

        @JvmName("repeatDsl")
        fun repeat(name: String, targetCount: Int, init: KotlinSelectorBuilder.() -> Unit): NodeGroupBuilder {
            requireBuilderName("repeat", name); require(targetCount >= 1) { "repeat \"$name\" targetCount must be >= 1, was $targetCount" }
            val nested = KotlinSelectorBuilder(name, blackboard).apply(init)
            children.add(RepeatNode(name, blackboard, targetCount, singleChild("repeat", name, nested)))
            return this
        }

        fun repeat(name: String, targetCount: Int, init: Consumer<KotlinSelectorBuilder>): NodeGroupBuilder {
            requireBuilderName("repeat", name); require(targetCount >= 1) { "repeat \"$name\" targetCount must be >= 1, was $targetCount" }
            val nested = KotlinSelectorBuilder(name, blackboard).apply { init.accept(this) }
            children.add(RepeatNode(name, blackboard, targetCount, singleChild("repeat", name, nested)))
            return this
        }

        fun repeat(name: String, targetCount: Int, child: BehaviorNode): NodeGroupBuilder {
            requireBuilderName("repeat", name); require(targetCount >= 1) { "repeat \"$name\" targetCount must be >= 1, was $targetCount" }
            children.add(RepeatNode(name, blackboard, targetCount, child))
            return this
        }

        // hardcodes reactive selector as the child of the timeout node, so that if the timeout expires, the entire subtree is invalidated
        @JvmName("waitMsDsl")
        fun waitMs(name: String, durationMs: Long, init: KotlinSelectorBuilder.() -> Unit): NodeGroupBuilder {
            requireBuilderName("waitMs", name); requireWaitMs("waitMs \"$name\"", durationMs)
            children.add(
                TimeoutNode(
                    name,
                    blackboard,
                    durationMs,
                    KotlinSelectorBuilder("$name-inner", blackboard).apply(init).build()
                )
            )
            return this
        }

        fun waitMs(name: String, durationMs: Long, init: Consumer<KotlinSelectorBuilder>): NodeGroupBuilder {
            requireBuilderName("waitMs", name); requireWaitMs("waitMs \"$name\"", durationMs)
            children.add(
                TimeoutNode(
                    name,
                    blackboard,
                    durationMs,
                    KotlinSelectorBuilder("$name-inner", blackboard).apply { init.accept(this) }.build()
                )
            )
            return this
        }

        @JvmName("parallelDsl")
        fun parallel(name: String, policy: ParallelPolicy, init: KotlinParallelBuilder.() -> Unit): NodeGroupBuilder {
            children.add(KotlinParallelBuilder(name, blackboard, policy).apply(init).build())
            return this
        }

        fun parallel(name: String, policy: ParallelPolicy, init: Consumer<KotlinParallelBuilder>): NodeGroupBuilder {
            children.add(KotlinParallelBuilder(name, blackboard, policy).apply { init.accept(this) }.build())
            return this
        }

        @JvmName("onCallbackTriggeredDsl")
        fun onCallbackTriggered(name: String, key: String, callback: (Any?) -> Unit, init: KotlinSequenceBuilder.() -> Unit): NodeGroupBuilder {
            requireBuilderName("onCallbackTriggered", name); require(key.isNotBlank()) { "onCallbackTriggered \"$name\" key must not be blank" }
            val nested = KotlinSequenceBuilder(name, blackboard).apply(init).build()
            // Intentionally registered at build time, not in a node
            // lifecycle: this is an interceptor, so the callback must
            // fire on Blackboard.set() even while an earlier branch is
            // RUNNING and this branch is not being ticked (for example
            // drive.stop() when target_stolen is set mid-drive). It
            // stays registered for the lifetime of this blackboard.
            // Build a tree once per blackboard, or call
            // Blackboard.clearAll()/deregisterCallback() before
            // rebuilding on the same blackboard, or callbacks will
            // accumulate on rebuilds.
            blackboard.registerCallback(key) { _, newValue -> callback(newValue) }
            children.add(nested)
            return this
        }

        fun onCallbackTriggered(name: String, key: String, callback: Consumer<Any?>, init: Consumer<KotlinSequenceBuilder>): NodeGroupBuilder {
            requireBuilderName("onCallbackTriggered", name); require(key.isNotBlank()) { "onCallbackTriggered \"$name\" key must not be blank" }
            val nested = KotlinSequenceBuilder(name, blackboard).apply { init.accept(this) }.build()
            blackboard.registerCallback(key) { _, newValue -> callback.accept(newValue) }
            children.add(nested)
            return this
        }
    }

    class KotlinSequenceBuilder(private val name: String, blackboard: Blackboard) : NodeGroupBuilder(blackboard) {
        init { requireBuilderName("sequence", name) }
        fun build() = SequenceNode(name, blackboard, children.toList())
    }

    class KotlinSelectorBuilder(private val name: String, blackboard: Blackboard) : NodeGroupBuilder(blackboard) {
        init { requireBuilderName("selector", name) }
        fun build() = ReactiveSelectorNode(name, blackboard, children.toList())
    }

    class KotlinParallelBuilder(private val name: String, blackboard: Blackboard, private val policy: ParallelPolicy) : NodeGroupBuilder(blackboard) {
        init { requireBuilderName("parallel", name) }
        fun build() = ParallelNode(name, blackboard, policy, children.toList())
    }

    // Global Clean Entry Point
    class KotlinBuilder {
        companion object {
            @JvmStatic
            @JvmName("rootTreeDsl")
            fun rootTree(blackboard: Blackboard, init: KotlinSelectorBuilder.() -> Unit): ReactiveSelectorNode {
                return KotlinSelectorBuilder("Root", blackboard).apply(init).build()
            }

            @JvmStatic
            fun rootTree(blackboard: Blackboard, init: Consumer<KotlinSelectorBuilder>): ReactiveSelectorNode {
                return KotlinSelectorBuilder("Root", blackboard).apply { init.accept(this) }.build()
            }
        }
    }

    class JavaBuilder private constructor(private val blackboard: Blackboard) {
        private val children = ArrayList<BehaviorNode>()

        companion object {
            // Single master entry point for an OpMode to build a tree root
            @JvmStatic
            fun rootTree(blackboard: Blackboard, block: Consumer<JavaBuilder>): ReactiveSelectorNode {
                val builder = JavaBuilder(blackboard)
                block.accept(builder)
                return ReactiveSelectorNode("Root", blackboard, builder.children.toList())
            }
        }

        // Secondary constructor used internally to fork nested scopes
        private constructor(blackboard: Blackboard, nestedBlock: Consumer<JavaBuilder>) : this(blackboard) {
            nestedBlock.accept(this)
        }

        fun node(node: BehaviorNode): JavaBuilder {
            children.add(node)
            return this
        }

        fun sequence(name: String, block: Consumer<JavaBuilder>): JavaBuilder {
            requireBuilderName("sequence", name)
            val nestedBuilder = JavaBuilder(blackboard, block)
            children.add(SequenceNode(name, blackboard, nestedBuilder.children.toList()))
            return this
        }

        /** A reactive selector (same node as [reactiveSelector]; `selector` is the Kotlin builder's name for it). */
        fun selector(name: String, block: Consumer<JavaBuilder>): JavaBuilder =
            reactiveSelector(name, block)

        fun reactiveSelector(name: String, block: Consumer<JavaBuilder>): JavaBuilder {
            requireBuilderName("selector", name)
            val nestedBuilder = JavaBuilder(blackboard, block)
            children.add(ReactiveSelectorNode(name, blackboard, nestedBuilder.children.toList()))
            return this
        }

        fun fallback(name: String, block: Consumer<JavaBuilder>): JavaBuilder {
            requireBuilderName("fallback", name)
            val nestedBuilder = JavaBuilder(blackboard, block)
            children.add(FallbackNode(name, blackboard, nestedBuilder.children.toList()))
            return this
        }

        fun condition(name: String, check: BooleanSupplier): JavaBuilder {
            requireBuilderName("condition", name)
            children.add(ConditionNode(name, blackboard, check))
            return this
        }

        fun action(name: String, start: Runnable?, tick: Supplier<NodeStatus>, end: Runnable?): JavaBuilder {
            requireBuilderName("action", name)
            children.add(ActionNode(name, blackboard, { start?.run() }, tick, { end?.run() }))
            return this
        }

        // Tick-only action: no start or end callbacks.
        fun action(name: String, tick: Supplier<NodeStatus>): JavaBuilder {
            return action(name, null, tick, null)
        }

        // Decorators wrap exactly one child. The block form requires the
        // block to build a single node (wrap several nodes in sequence()
        // first); the node form takes an already-built node.
        private fun singleChild(decoratorKind: String, decoratorName: String, block: Consumer<JavaBuilder>): BehaviorNode {
            val nestedBuilder = JavaBuilder(blackboard, block)
            require(nestedBuilder.children.size == 1) {
                "$decoratorKind \"$decoratorName\" requires exactly one child node, " +
                    "but the block built ${nestedBuilder.children.size}"
            }
            return nestedBuilder.children.single()
        }

        fun inverter(name: String, block: Consumer<JavaBuilder>): JavaBuilder {
            requireBuilderName("inverter", name)
            children.add(InverterNode(name, blackboard, singleChild("inverter", name, block)))
            return this
        }

        fun inverter(name: String, child: BehaviorNode): JavaBuilder {
            requireBuilderName("inverter", name)
            children.add(InverterNode(name, blackboard, child))
            return this
        }

        fun succeeder(name: String, block: Consumer<JavaBuilder>): JavaBuilder {
            requireBuilderName("succeeder", name)
            children.add(SucceederNode(name, blackboard, singleChild("succeeder", name, block)))
            return this
        }

        fun succeeder(name: String, child: BehaviorNode): JavaBuilder {
            requireBuilderName("succeeder", name)
            children.add(SucceederNode(name, blackboard, child))
            return this
        }

        fun retry(name: String, maxAttempts: Int, block: Consumer<JavaBuilder>): JavaBuilder {
            requireBuilderName("retry", name); require(maxAttempts >= 1) { "retry \"$name\" maxAttempts must be >= 1, was $maxAttempts" }
            children.add(RetryNode(name, blackboard, maxAttempts, singleChild("retry", name, block)))
            return this
        }

        fun retry(name: String, maxAttempts: Int, child: BehaviorNode): JavaBuilder {
            requireBuilderName("retry", name); require(maxAttempts >= 1) { "retry \"$name\" maxAttempts must be >= 1, was $maxAttempts" }
            children.add(RetryNode(name, blackboard, maxAttempts, child))
            return this
        }

        fun repeat(name: String, targetCount: Int, block: Consumer<JavaBuilder>): JavaBuilder {
            requireBuilderName("repeat", name); require(targetCount >= 1) { "repeat \"$name\" targetCount must be >= 1, was $targetCount" }
            children.add(RepeatNode(name, blackboard, targetCount, singleChild("repeat", name, block)))
            return this
        }

        fun repeat(name: String, targetCount: Int, child: BehaviorNode): JavaBuilder {
            requireBuilderName("repeat", name); require(targetCount >= 1) { "repeat \"$name\" targetCount must be >= 1, was $targetCount" }
            children.add(RepeatNode(name, blackboard, targetCount, child))
            return this
        }

        // hardcodes reactive selector as the child of the timeout node, so that if the timeout expires, the entire subtree is invalidated
        fun waitMs(name: String, durationMs: Long, block: Consumer<JavaBuilder>): JavaBuilder {
            requireBuilderName("waitMs", name); requireWaitMs("waitMs \"$name\"", durationMs)
            val nestedBuilder = JavaBuilder(blackboard, block)
            children.add(
                TimeoutNode(
                    name,
                    blackboard,
                    durationMs,
                    ReactiveSelectorNode("$name-inner", blackboard, nestedBuilder.children.toList())
                )
            )
            return this
        }

        fun parallel(name: String, policy: ParallelPolicy, block: Consumer<JavaBuilder>): JavaBuilder {
            requireBuilderName("parallel", name)
            val nestedBuilder = JavaBuilder(blackboard, block)
            children.add(
                ParallelNode(
                    name,
                    blackboard,
                    policy,
                    nestedBuilder.children.toList()
                )
            )
            return this
        }

        fun onCallbackTriggered(name: String, key: String, callback: Consumer<Any?>, block: Consumer<JavaBuilder>): JavaBuilder {
            requireBuilderName("onCallbackTriggered", name); require(key.isNotBlank()) { "onCallbackTriggered \"$name\" key must not be blank" }
            val nestedBuilder = JavaBuilder(blackboard, block)
            val compositeNode = SequenceNode(name, blackboard, nestedBuilder.children.toList())

            // Intentionally registered at build time, not in a node
            // lifecycle: this is an interceptor, so the callback must
            // fire on Blackboard.set() even while an earlier branch is
            // RUNNING and this branch is not being ticked (for example
            // drive.stop() when target_stolen is set mid-drive). It
            // stays registered for the lifetime of this blackboard.
            // Build a tree once per blackboard, or call
            // Blackboard.clearAll()/deregisterCallback() before
            // rebuilding on the same blackboard, or callbacks will
            // accumulate on rebuilds.
            blackboard.registerCallback(key) { _, newValue -> callback.accept(newValue) }

            children.add(compositeNode)
            return this
        }
    }
}

/**
 * The state-machine builders, moved here from the fsm module so OpMode code
 * has one place to look. Build a machine with [StateMachines.JavaBuilder]
 * from Java or [StateMachines.KotlinBuilder] (or the top-level
 * [stateMachine] DSL) from Kotlin, or through
 * [ArchitectureManager.stateMachine].
 */
object StateMachines {

    @DslMarker
    annotation class FSMMarker

    /**
     * One case inside the [stateMachine] DSL. The [onStart], [onExecute] and
     * [onTransition] blocks run with this as their receiver, so transitions
     * are called from inside them:
     *
     * ```
     * val machine = stateMachine {
     *     case("intake") {
     *         onStart { intake.start() }
     *         onExecute { if (intake.isFull) transitionTo("shoot") }
     *     }
     *     case("shoot") {
     *         onStart { shooter.fire() }
     *         onExecute { if (shooter.done()) transitionToNext() }
     *     }
     * }
     * ```
     *
     * Call [transitionTo] and [transitionToNext] only from inside those
     * blocks (they need the case to be part of a machine, which happens when
     * the machine is built).
     */
    @FSMMarker
    class CaseDsl internal constructor(internal val builder: CaseBuilder) {
        /** Runs once when the case becomes active. */
        @JvmName("onStartDsl")
        fun onStart(action: CaseDsl.() -> Unit): CaseDsl {
            builder.setOnStart(Runnable { action.invoke(this) })
            return this
        }

        /** Runs once when the case becomes active (Java-facing overload). */
        fun onStart(action: Consumer<CaseDsl>): CaseDsl {
            builder.setOnStart(Runnable { action.accept(this) })
            return this
        }

        /** Runs every tick while the case is active. */
        @JvmName("onExecuteDsl")
        fun onExecute(action: CaseDsl.() -> Unit): CaseDsl {
            builder.setOnExecute(Runnable { action.invoke(this) })
            return this
        }

        /** Runs every tick while the case is active (Java-facing overload). */
        fun onExecute(action: Consumer<CaseDsl>): CaseDsl {
            builder.setOnExecute(Runnable { action.accept(this) })
            return this
        }

        /** Runs on this case just before the machine leaves it; receives the case being transitioned into (null on stop/finish). */
        @JvmName("onTransitionDsl")
        fun onTransition(action: CaseDsl.(Case?) -> Unit): CaseDsl {
            builder.setOnTransition(Consumer { other -> action.invoke(this, other) })
            return this
        }

        /** Runs on this case just before the machine leaves it (Java-facing overload). */
        fun onTransition(action: BiConsumer<CaseDsl, Case?>): CaseDsl {
            builder.setOnTransition(Consumer { other -> action.accept(this, other) })
            return this
        }

        /** Jumps to the case with this state, applied at the end of the current tick. */
        fun transitionTo(state: State): CaseDsl {
            builder.transition(state)
            return this
        }

        /** Jumps to the case with this state name, applied at the end of the current tick. */
        fun transitionTo(name: String): CaseDsl {
            requireBuilderName("transitionTo state", name)
            builder.transition(State.of(name))
            return this
        }

        /** Jumps to the case with this enum state, applied at the end of the current tick. */
        fun <E : Enum<E>> transitionTo(state: E) {
            builder.transition(State.of(state))
        }

        /** Advances to the next case in the machine's list, applied at the end of the current tick. */
        fun transitionToNext(): CaseDsl {
            builder.transitionToNext()
            return this
        }
    }

    /** Builds a [StateMachine] with the [stateMachine] DSL. */
    @FSMMarker
    class KotlinBuilder {
        companion object {
            /** Java entry point: builds a machine from a Consumer configuring the builder. */
            @JvmStatic
            fun stateMachine(block: Consumer<KotlinBuilder>): StateMachine =
                KotlinBuilder().apply { block.accept(this) }.build()
        }

        private val cases = ArrayList<Case>()
        private var initialState: State? = null
        private var blackboard: Blackboard = Blackboard()
        private var clock: Clock = Clock.instance

        /** Declares a case for this state. Returns the built case. */
        fun case(state: State, init: CaseDsl.() -> Unit): Case {
            val builder = CaseBuilder(state)
            CaseDsl(builder).init()
            cases.add(builder)
            return builder
        }

        /** Declares a case for this state (Java-facing overload). Returns the built case. */
        fun case(state: State, init: Consumer<CaseDsl>): Case {
            val builder = CaseBuilder(state)
            init.accept(CaseDsl(builder))
            cases.add(builder)
            return builder
        }

        /** Declares a case for this state name. Returns the built case. */
        fun case(name: String, init: CaseDsl.() -> Unit): Case =
            case(State.of(requireBuilderName("case state", name)), init)

        /** Declares a case for this state name (Java-facing overload). Returns the built case. */
        fun case(name: String, init: Consumer<CaseDsl>): Case =
            case(State.of(requireBuilderName("case state", name)), init)

        /** Declares a case for this enum state. Returns the built case. */
        fun <E : Enum<E>> case(state: E, init: CaseDsl.() -> Unit): Case =
            case(State.of(state), init)

        /** Declares a case for this enum state (Java-facing overload). Returns the built case. */
        fun <E : Enum<E>> case(state: E, init: Consumer<CaseDsl>): Case =
            case(State.of(state), init)

        /**
         * Declares a case for this state. The Java-facing form of [case]:
         * `case` is a keyword in Java, so Java code cannot call it.
         * Returns the built case.
         */
        fun addCase(state: State, init: Consumer<CaseDsl>): Case =
            case(state, init)

        /** Declares a case for this state name (Java-facing form of [case]). Returns the built case. */
        fun addCase(name: String, init: Consumer<CaseDsl>): Case =
            case(name, init)

        /** Declares a case for this enum state (Java-facing form of [case]). Returns the built case. */
        fun <E : Enum<E>> addCase(state: E, init: Consumer<CaseDsl>): Case =
            case(state, init)

        // Step vocabulary, same names as JavaBuilder's: each adds a
        // prebuilt case kind and returns it.

        /** Adds a [WaitCase]: waits [millis], then advances to the next case. */
        fun waitMs(state: State, millis: Long): Case {
            requireWaitMs("waitMs case \"${state.name()}\"", millis)
            return WaitCase(state, millis).also(cases::add)
        }

        /** Adds a [WaitCase] for this state name. See [waitMs]. */
        fun waitMs(name: String, millis: Long): Case =
            waitMs(State.of(requireBuilderName("waitMs case state", name)), millis)

        /** Adds a [WaitCase] for this enum state. See [waitMs]. */
        fun <E : Enum<E>> waitMs(state: E, millis: Long): Case =
            waitMs(State.of(state), millis)

        /** Adds a [WaitUntilCase]: waits for [condition], then advances. */
        fun waitUntil(state: State, condition: BooleanSupplier): Case =
            WaitUntilCase(state, Supplier { condition.asBoolean }).also(cases::add)

        /** Adds a [WaitUntilCase] for this state name. See [waitUntil]. */
        fun waitUntil(name: String, condition: BooleanSupplier): Case =
            waitUntil(State.of(requireBuilderName("waitUntil case state", name)), condition)

        /** Adds a [WaitUntilCase] for this enum state. See [waitUntil]. */
        fun <E : Enum<E>> waitUntil(state: E, condition: BooleanSupplier): Case =
            waitUntil(State.of(state), condition)

        /** Adds a [RunCase]: runs [action] every tick, forever. */
        fun run(state: State, action: Runnable): Case =
            RunCase(state, action).also(cases::add)

        /** Adds a [RunCase] for this state name. See [run]. */
        fun run(name: String, action: Runnable): Case =
            run(State.of(requireBuilderName("run case state", name)), action)

        /** Adds a [RunCase] for this enum state. See [run]. */
        fun <E : Enum<E>> run(state: E, action: Runnable): Case =
            run(State.of(state), action)

        /** Adds an [InstantCase]: runs [action] once, then advances. */
        fun instant(state: State, action: Runnable): Case =
            InstantCase(state, action).also(cases::add)

        /** Adds an [InstantCase] for this state name. See [instant]. */
        fun instant(name: String, action: Runnable): Case =
            instant(State.of(requireBuilderName("instant case state", name)), action)

        /** Adds an [InstantCase] for this enum state. See [instant]. */
        fun <E : Enum<E>> instant(state: E, action: Runnable): Case =
            instant(State.of(state), action)

        /** Adds a [StartEndCase]: start action on entry, end action on exit. */
        fun startEnd(state: State, onStart: Runnable, onEnd: Runnable): Case =
            StartEndCase(state, onStart, onEnd).also(cases::add)

        /** Adds a [StartEndCase] for this state name. See [startEnd]. */
        fun startEnd(name: String, onStart: Runnable, onEnd: Runnable): Case =
            startEnd(State.of(requireBuilderName("startEnd case state", name)), onStart, onEnd)

        /** Adds a [StartEndCase] for this enum state. See [startEnd]. */
        fun <E : Enum<E>> startEnd(state: E, onStart: Runnable, onEnd: Runnable): Case =
            startEnd(State.of(state), onStart, onEnd)

        /** Adds a [PrintCase]: prints [message] once, then advances. */
        fun print(state: State, message: String): Case =
            PrintCase(state, message).also(cases::add)

        /** Adds a [PrintCase] for this state name. See [print]. */
        fun print(name: String, message: String): Case =
            print(State.of(requireBuilderName("print case state", name)), message)

        /** Adds a [PrintCase] for this enum state. See [print]. */
        fun <E : Enum<E>> print(state: E, message: String): Case =
            print(State.of(state), message)

        /** Adds a prebuilt case (built with Java or by subclassing [Case]). */
        fun add(case: Case): KotlinBuilder {
            cases.add(case)
            return this
        }

        /** The state the machine starts from (defaults to the first case declared). */
        fun initial(state: State): KotlinBuilder {
            initialState = state
            return this
        }

        /** The state the machine starts from, by name. */
        fun initial(name: String): KotlinBuilder {
            initialState = State.of(requireBuilderName("initial state", name))
            return this
        }

        /** The state the machine starts from, by enum value. */
        fun <E : Enum<E>> initial(state: E): KotlinBuilder {
            initialState = State.of(state)
            return this
        }

        /** The shared [Blackboard] cases read and write (defaults to a fresh one). */
        fun blackboard(blackboard: Blackboard): KotlinBuilder {
            this.blackboard = blackboard
            return this
        }

        /** The nanosecond clock (defaults to `System.nanoTime()`; inject a fake one for tests). */
        fun clock(clock: Clock): KotlinBuilder {
            this.clock = clock
            return this
        }

        internal fun build(): StateMachine {
            val ordered = ArrayList(cases)
            initialState?.let { state ->
                val initial = ordered.find { it.state == state }
                    ?: throw IllegalArgumentException("KotlinBuilder: no case with state: ${state.name()}")
                ordered.remove(initial)
                ordered.add(0, initial)
            }
            return StateMachine(blackboard, clock, *ordered.toTypedArray())
        }
    }

    /**
     * Builds a [StateMachine] in Java, in the shape of the behavior-tree
     * [Trees.JavaBuilder]: one static entry point that takes a [Consumer]
     * configuring the builder.
     *
     * ```
     * StateMachine machine = JavaBuilder.stateMachine(b -> b
     *         .addCase(intake)
     *         .waitMs(State.of("wait"), 500)
     *         .initial(State.of("intake")));
     * machine.start();
     * // in the loop: machine.update();
     * ```
     */
    class JavaBuilder private constructor() {
        private val cases = ArrayList<Case>()
        private var initial: State? = null
        private var blackboard: Blackboard = Blackboard()
        private var clock: Clock = Clock.instance

        companion object {
            /** Single entry point: configures a builder and returns the built machine. */
            @JvmStatic
            fun stateMachine(block: Consumer<JavaBuilder>): StateMachine {
                val builder = JavaBuilder()
                block.accept(builder)
                return builder.build()
            }
        }

        /** Adds a case to the end of the machine's list. */
        fun addCase(c: Case): JavaBuilder {
            cases.add(c)
            return this
        }

        /** The state the machine starts from (defaults to the first case added). */
        fun initial(state: State): JavaBuilder {
            initial = state
            return this
        }

        /** The state the machine starts from, by name. */
        fun initial(name: String): JavaBuilder =
            initial(State.of(requireBuilderName("initial state", name)))

        /** The state the machine starts from, by enum value. */
        fun <E : Enum<E>> initial(state: E): JavaBuilder =
            initial(State.of(state))

        /**
         * Adds a case configured with the same [CaseDsl] the Kotlin builder
         * uses (`onStart`/`onExecute`/`transitionTo`), so Java code gets
         * the lambda case form without subclassing [Case]:
         * `b.addCase("intake", c -> c.onExecute(dsl -> {
         *     if (intake.isFull()) dsl.transitionTo("shoot");
         * }))`
         */
        fun addCase(state: State, block: Consumer<CaseDsl>): JavaBuilder {
            val builder = CaseBuilder(state)
            block.accept(CaseDsl(builder))
            cases.add(builder)
            return this
        }

        /** Adds a [CaseDsl]-configured case for this state name. See [addCase]. */
        fun addCase(name: String, block: Consumer<CaseDsl>): JavaBuilder =
            addCase(State.of(requireBuilderName("addCase state", name)), block)

        /** Adds a [CaseDsl]-configured case for this enum state. See [addCase]. */
        fun <E : Enum<E>> addCase(state: E, block: Consumer<CaseDsl>): JavaBuilder =
            addCase(State.of(state), block)

        /** The shared [Blackboard] cases read and write (defaults to a fresh one). */
        fun blackboard(blackboard: Blackboard): JavaBuilder {
            this.blackboard = blackboard
            return this
        }

        /** The nanosecond clock (defaults to `System.nanoTime()`; inject a fake one for tests). */
        fun clock(clock: Clock): JavaBuilder {
            this.clock = clock
            return this
        }

        /** Adds a case built from lambdas for this state name (see [caseBuilder]). */
        fun caseBuilder(name: String, block: Consumer<CaseBuilder>): JavaBuilder =
            caseBuilder(State.of(requireBuilderName("caseBuilder state", name)), block)

        /** Adds a case built from lambdas (see [CaseBuilder]). */
        fun caseBuilder(state: State, block: Consumer<CaseBuilder>): JavaBuilder {
            val builder = CaseBuilder(state)
            block.accept(builder)
            cases.add(builder)
            return this
        }

        /** Adds a [WaitCase]: waits [millis], then advances to the next case. */
        fun waitMs(state: State, millis: Long): JavaBuilder {
            requireWaitMs("waitMs case \"${state.name()}\"", millis)
            cases.add(WaitCase(state, millis))
            return this
        }

        /** Adds a [WaitCase] for this state name. See [waitMs]. */
        fun waitMs(name: String, millis: Long): JavaBuilder =
            waitMs(State.of(requireBuilderName("waitMs case state", name)), millis)

        /** Adds a [WaitUntilCase] for this state name. See [waitUntil]. */
        fun waitUntil(name: String, condition: Supplier<Boolean>): JavaBuilder =
            waitUntil(State.of(requireBuilderName("waitUntil case state", name)), condition)

        /** Adds a [RunCase] for this state name. See [run]. */
        fun run(name: String, action: Runnable): JavaBuilder =
            run(State.of(requireBuilderName("run case state", name)), action)

        /** Adds an [InstantCase] for this state name. See [instant]. */
        fun instant(name: String, action: Runnable): JavaBuilder =
            instant(State.of(requireBuilderName("instant case state", name)), action)

        /** Adds a [StartEndCase] for this state name. See [startEnd]. */
        fun startEnd(name: String, onStart: Runnable, onEnd: Runnable): JavaBuilder =
            startEnd(State.of(requireBuilderName("startEnd case state", name)), onStart, onEnd)

        /** Adds a [PrintCase] for this state name. See [print]. */
        fun print(name: String, message: String): JavaBuilder =
            print(State.of(requireBuilderName("print case state", name)), message)

        /** Adds a [WaitUntilCase]: waits for [condition], then advances. */
        fun waitUntil(state: State, condition: Supplier<Boolean>): JavaBuilder {
            cases.add(WaitUntilCase(state, condition))
            return this
        }

        /** Adds a [RunCase]: runs [action] every tick, forever. */
        fun run(state: State, action: Runnable): JavaBuilder {
            cases.add(RunCase(state, action))
            return this
        }

        /** Adds an [InstantCase]: runs [action] once, then advances. */
        fun instant(state: State, action: Runnable): JavaBuilder {
            cases.add(InstantCase(state, action))
            return this
        }

        /** Adds a [StartEndCase]: start action on entry, end action on exit. */
        fun startEnd(state: State, onStart: Runnable, onEnd: Runnable): JavaBuilder {
            cases.add(StartEndCase(state, onStart, onEnd))
            return this
        }

        /** Adds a [PrintCase]: prints [message] once, then advances. */
        fun print(state: State, message: String): JavaBuilder {
            cases.add(PrintCase(state, message))
            return this
        }

        private fun build(): StateMachine {
            val ordered = ArrayList(cases)
            initial?.let { state ->
                val first = ordered.find { it.state == state }
                    ?: throw IllegalArgumentException(
                        "JavaBuilder: no case with state: " + state.name()
                    )
                ordered.remove(first)
                ordered.add(0, first)
            }
            return StateMachine(blackboard, clock, *ordered.toTypedArray())
        }
    }
}

/** Builds a [StateMachine] with the Kotlin DSL. See [StateMachines.CaseDsl]. */
fun stateMachine(init: StateMachines.KotlinBuilder.() -> Unit): StateMachine =
    StateMachines.KotlinBuilder().apply(init).build()

/** Builds a command without scheduling it: `commands { runOnce("intake") { intake.start() } }`. */
fun commands(init: CommandsBuilder.() -> Unit): CommandBase =
    CommandsBuilder().apply(init).build()

/**
 * Builds a command from steps, the command equivalent of the tree and
 * state-machine builders in [Trees] and [StateMachines]. Build it through
 * [ArchitectureManager.commands] (which also schedules the result) or
 * directly when you want to schedule it later yourself:
 *
 * ```
 * val cmd = commands {
 *     runOnce("intake") { intake.start() }
 *     waitMs(500)
 *     run("shooter") { shooter.spin() }
 * }
 * schedule(cmd) // in ArchitecturalOpMode.build()
 * ```
 *
 * Every step method returns this builder, so calls chain. The step methods
 * accept the same action-first arguments as the [Commands] factories.
 * Kotlin overloads also put tokens first and the action last, so
 * `runOnce("intake") { intake.start() }` needs no Runnable wrapper.
 * Java can build a standalone block with `CommandsBuilder.build(b -> ...)`.
 * Nested groups ([sequence], [parallel], [race], [deadline]) take a block
 * that builds their steps with another [CommandsBuilder].
 *
 * The built command runs its steps in order ([SequentialCommandGroup]).
 * For the other shapes — a command that repeats, times out, or runs until a
 * condition — use the fluent methods on the built command itself
 * ([CommandBase.repeatedly], [CommandBase.withTimeout], [CommandBase.until]).
 */
class CommandsBuilder {
    private val steps = mutableListOf<Command>()
    private var priority: Int = 0
    private var interruptionBehavior: InterruptionBehavior = InterruptionBehavior.CANCEL_SELF
    private var blockedBehavior: BlockedBehavior = BlockedBehavior.CANCEL
    private var conflictBehavior: ConflictBehavior = ConflictBehavior.OVERRIDE
    private var runsWhenDisabled: Boolean = false
    private var name: String? = null

    private fun checkTokens(step: String, tokens: Array<out Any>) {
        require(tokens.none { (it as Any?) == null }) {
            "CommandsBuilder.$step requirement tokens must not contain null"
        }
    }

    /** Runs [action] once, then finishes. */
    fun runOnce(action: Runnable, vararg tokens: Any): CommandsBuilder {
        checkTokens("runOnce", tokens)
        steps.add(Commands.runOnce(action, *tokens))
        return this
    }

    /** Kotlin trailing-lambda form: `runOnce("intake") { intake.start() }`. */
    @JvmSynthetic
    fun runOnce(vararg tokens: Any, action: () -> Unit): CommandsBuilder =
        runOnce(Runnable { action() }, *tokens)

    /** Runs [action] on every tick, forever. */
    fun run(action: Runnable, vararg tokens: Any): CommandsBuilder {
        checkTokens("run", tokens)
        steps.add(Commands.run(action, *tokens))
        return this
    }

    /** Kotlin trailing-lambda form: `run("shooter") { shooter.spin() }`. */
    @JvmSynthetic
    fun run(vararg tokens: Any, action: () -> Unit): CommandsBuilder =
        run(Runnable { action() }, *tokens)

    /** Runs [start] once on start and [end] once on end, never finishing alone. */
    fun startEnd(start: Runnable, end: Runnable, vararg tokens: Any): CommandsBuilder {
        checkTokens("startEnd", tokens)
        steps.add(Commands.startEnd(start, end, *tokens))
        return this
    }

    /** Kotlin form: `startEnd("arm", start = { arm.start() }) { arm.stop() }`. */
    @JvmSynthetic
    fun startEnd(
        vararg tokens: Any,
        start: () -> Unit,
        end: () -> Unit
    ): CommandsBuilder = startEnd(Runnable { start() }, Runnable { end() }, *tokens)

    /** Runs [run] on every tick and [end] once on end, never finishing alone. */
    fun runEnd(run: Runnable, end: Runnable, vararg tokens: Any): CommandsBuilder {
        checkTokens("runEnd", tokens)
        steps.add(Commands.runEnd(run, end, *tokens))
        return this
    }

    /** Kotlin form: `runEnd("arm", run = { arm.move() }) { arm.stop() }`. */
    @JvmSynthetic
    fun runEnd(
        vararg tokens: Any,
        run: () -> Unit,
        end: () -> Unit
    ): CommandsBuilder = runEnd(Runnable { run() }, Runnable { end() }, *tokens)

    /** Runs [start] once on start, then [run] on every tick, never finishing alone. */
    fun startRun(start: Runnable, run: Runnable, vararg tokens: Any): CommandsBuilder {
        checkTokens("startRun", tokens)
        steps.add(Commands.startRun(start, run, *tokens))
        return this
    }

    /** Kotlin form: `startRun("arm", start = { arm.start() }) { arm.move() }`. */
    @JvmSynthetic
    fun startRun(
        vararg tokens: Any,
        start: () -> Unit,
        run: () -> Unit
    ): CommandsBuilder = startRun(Runnable { start() }, Runnable { run() }, *tokens)

    /** Prints [message] once, then finishes. */
    fun print(message: String): CommandsBuilder {
        steps.add(Commands.print(message))
        return this
    }

    /** Finishes after [millis] milliseconds, then moves to the next step. */
    fun waitMs(millis: Long): CommandsBuilder {
        requireWaitMs("CommandsBuilder", millis)
        steps.add(Commands.waitMs(millis))
        return this
    }

    /** Finishes as soon as [condition] becomes true, then moves to the next step. */
    fun waitUntil(condition: BooleanSupplier): CommandsBuilder {
        steps.add(Commands.waitUntil(condition))
        return this
    }

    /** Adds an already-built command as a step. */
    fun command(cmd: Command): CommandsBuilder {
        steps.add(cmd)
        return this
    }

    /** Does nothing and finishes immediately, as a step. */
    fun none(): CommandsBuilder {
        steps.add(Commands.none())
        return this
    }

    /** Holds [tokens] and never finishes on its own, as a step. */
    fun idle(vararg tokens: Any): CommandsBuilder {
        checkTokens("idle", tokens)
        steps.add(Commands.idle(*tokens))
        return this
    }

    /**
     * Runs [onTrue] or [onFalse] as a step, chosen once when the step
     * starts, by [selector] (see [Commands.either]).
     */
    fun either(onTrue: Command, onFalse: Command, selector: BooleanSupplier): CommandsBuilder {
        steps.add(Commands.either(onTrue, onFalse, selector))
        return this
    }

    /**
     * Builds both branches with nested builders and runs one as a step,
     * chosen once when the step starts, by [selector].
     */
    @JvmName("eitherDsl")
    fun either(
        selector: BooleanSupplier,
        onTrue: CommandsBuilder.() -> Unit,
        onFalse: CommandsBuilder.() -> Unit
    ): CommandsBuilder {
        steps.add(
            Commands.either(
                CommandsBuilder().apply(onTrue).build(),
                CommandsBuilder().apply(onFalse).build(),
                selector
            )
        )
        return this
    }

    /** Builds both branches with nested builders (Java-facing overload). See [either]. */
    fun either(
        selector: BooleanSupplier,
        onTrue: Consumer<CommandsBuilder>,
        onFalse: Consumer<CommandsBuilder>
    ): CommandsBuilder {
        val trueBuilder = CommandsBuilder()
        onTrue.accept(trueBuilder)
        val falseBuilder = CommandsBuilder()
        onFalse.accept(falseBuilder)
        steps.add(Commands.either(trueBuilder.build(), falseBuilder.build(), selector))
        return this
    }

    /**
     * Builds the step's command lazily: [supplier] runs when the step
     * starts, not when this builder runs (see [Commands.defer]).
     */
    fun defer(supplier: Supplier<Command>, vararg tokens: Any): CommandsBuilder {
        checkTokens("defer", tokens)
        steps.add(Commands.defer(supplier, *tokens))
        return this
    }

    /** Kotlin trailing-lambda form: `defer("drive") { buildDriveCommand() }`. */
    @JvmSynthetic
    fun defer(vararg tokens: Any, supplier: () -> Command): CommandsBuilder =
        defer(Supplier { supplier() }, *tokens)

    /** Waits for [command] (scheduled elsewhere) to finish, as a step. */
    fun await(command: Command): CommandsBuilder {
        steps.add(Commands.await(command))
        return this
    }

    /** Runs the block's steps in order, repeating forever, as one step. */
    @JvmName("repeatingSequenceDsl")
    fun repeatingSequence(init: CommandsBuilder.() -> Unit): CommandsBuilder {
        val nested = CommandsBuilder().apply(init)
        steps.add(Commands.repeatingSequence(*nested.steps.toTypedArray()))
        return this
    }

    /** Runs the block's steps in order, repeating forever (Java-facing overload). */
    fun repeatingSequence(block: Consumer<CommandsBuilder>): CommandsBuilder {
        val nested = CommandsBuilder()
        block.accept(nested)
        steps.add(Commands.repeatingSequence(*nested.steps.toTypedArray()))
        return this
    }

    /** Runs the block's steps in order, as one step. */
    @JvmName("sequenceDsl")
    fun sequence(init: CommandsBuilder.() -> Unit): CommandsBuilder {
        steps.add(CommandsBuilder().apply(init).build())
        return this
    }

    /** Runs the block's steps in order, as one step (Java-facing overload). */
    fun sequence(block: Consumer<CommandsBuilder>): CommandsBuilder {
        val nested = CommandsBuilder()
        block.accept(nested)
        steps.add(nested.build())
        return this
    }

    /** Runs the block's steps at the same time, as one step; finishes when all finish. */
    @JvmName("parallelDsl")
    fun parallel(init: CommandsBuilder.() -> Unit): CommandsBuilder {
        val nested = CommandsBuilder().apply(init)
        steps.add(ParallelCommandGroup(*nested.steps.toTypedArray()))
        return this
    }

    /** Runs the block's steps at the same time, as one step (Java-facing overload). */
    fun parallel(block: Consumer<CommandsBuilder>): CommandsBuilder {
        val nested = CommandsBuilder()
        block.accept(nested)
        steps.add(ParallelCommandGroup(*nested.steps.toTypedArray()))
        return this
    }

    /** Runs the block's steps at the same time, as one step; finishes when the first finishes. */
    @JvmName("raceDsl")
    fun race(init: CommandsBuilder.() -> Unit): CommandsBuilder {
        val nested = CommandsBuilder().apply(init)
        steps.add(ParallelRaceGroup(*nested.steps.toTypedArray()))
        return this
    }

    /** Runs the block's steps at the same time, as one step (Java-facing overload). */
    fun race(block: Consumer<CommandsBuilder>): CommandsBuilder {
        val nested = CommandsBuilder()
        block.accept(nested)
        steps.add(ParallelRaceGroup(*nested.steps.toTypedArray()))
        return this
    }

    /**
     * Runs [deadline] alongside the block's steps, as one step; finishes
     * when [deadline] finishes (the other steps are interrupted then).
     */
    @JvmName("deadlineDsl")
    fun deadline(deadline: Command, init: CommandsBuilder.() -> Unit): CommandsBuilder {
        val nested = CommandsBuilder().apply(init)
        steps.add(ParallelDeadlineGroup(deadline, *nested.steps.toTypedArray()))
        return this
    }

    /** Runs [deadline] alongside the block's steps, as one step (Java-facing overload). */
    fun deadline(deadline: Command, block: Consumer<CommandsBuilder>): CommandsBuilder {
        val nested = CommandsBuilder()
        block.accept(nested)
        steps.add(ParallelDeadlineGroup(deadline, *nested.steps.toTypedArray()))
        return this
    }

    /** The priority of the built command (see [Command.priority]). Applied by [build]. */
    fun priority(priority: Int): CommandsBuilder {
        this.priority = priority
        return this
    }

    /**
     * What happens when a higher-priority command needs this one's
     * requirements (see [Command.interruptionBehavior]). Applied by [build].
     */
    fun interruptBehavior(behavior: InterruptionBehavior): CommandsBuilder {
        this.interruptionBehavior = behavior
        return this
    }

    /** What happens when the built command cannot be scheduled right now. Applied by [build]. */
    fun blockedBehavior(behavior: BlockedBehavior): CommandsBuilder {
        this.blockedBehavior = behavior
        return this
    }

    /** What happens at a same-priority requirement conflict. Applied by [build]. */
    fun conflictBehavior(behavior: ConflictBehavior): CommandsBuilder {
        this.conflictBehavior = behavior
        return this
    }

    /** Whether the built command may run while the OpMode is inactive. Applied by [build]. */
    fun runsWhenDisabled(runsWhenDisabled: Boolean): CommandsBuilder {
        this.runsWhenDisabled = runsWhenDisabled
        return this
    }

    /**
     * The built command's name (scheduler events, error messages). Applied
     * by [build]; with a single step, that step command is renamed.
     */
    fun name(name: String): CommandsBuilder {
        this.name = requireBuilderName("CommandsBuilder", name)
        return this
    }

    /**
     * Builds the command: no steps becomes [Commands.none]; one step is
     * returned as-is (wrapped in a one-command group only if it is a bare
     * [Command], not a [CommandBase]); several steps become a
     * [SequentialCommandGroup]. The [priority] and [interruptBehavior] set
     * on this builder are applied to the result.
     */
    fun build(): CommandBase {
        val built: CommandBase = when (steps.size) {
            0 -> Commands.none()
            1 -> {
                val only = steps.single()
                if (only is CommandBase) only else SequentialCommandGroup(only)
            }
            else -> SequentialCommandGroup(*steps.toTypedArray())
        }
        built.priority = priority
        built.interruptionBehavior = interruptionBehavior
        built.blockedBehavior = blockedBehavior
        built.conflictBehavior = conflictBehavior
        built.runsWhenDisabled = runsWhenDisabled
        name?.let { built.name = it }
        return built
    }

    companion object {
        /** Builds without scheduling: `CommandsBuilder.build(b -> b.runOnce(() -> intake.start()))`. */
        @JvmStatic
        fun build(block: Consumer<CommandsBuilder>): CommandBase =
            CommandsBuilder().apply { block.accept(this) }.build()
    }
}
