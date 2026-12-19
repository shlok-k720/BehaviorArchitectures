package com.rmsftc.ftc

import com.rmsftc.utils.logger.Logger

import com.rmsftc.bttree.BehaviorNode
import com.rmsftc.bttree.NodeStatus
import com.rmsftc.bttree.nodes.ActionNode
import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.cmd.Command
import com.rmsftc.cmd1.cmd.ICommand
import com.rmsftc.fsm.Case
import com.rmsftc.fsm.State
import com.rmsftc.fsm.StateMachine
import com.rmsftc.utils.blackboard.Blackboard
import com.rmsftc.actors.core.ActorRef
import com.rmsftc.actors.core.Actors
import com.rmsftc.cmd2.behavior.CommandLifecycle
import com.rmsftc.cmd2.behavior.ScheduleResult as StreamScheduleResult
import com.rmsftc.cmd2.behavior.EndCondition as StreamEndCondition
import com.rmsftc.cmd2.command.Command as StreamCommand
import com.rmsftc.cmd2.frp.Stream
import com.rmsftc.cmd2.frp.Streams
import com.rmsftc.cmd2.requirements.Token
import com.rmsftc.cmd2.scheduler.Scheduler as StreamScheduler
import com.rmsftc.dataflow.BooleanNode
import com.rmsftc.dataflow.Node
import com.rmsftc.goap.agent.GoapAgent
import com.rmsftc.goap.core.GoapAction
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import java.util.function.Supplier

/**
 * Runs a [StateMachine] as a command: [start] starts the machine, each
 * [loop] ticks it once, and the command finishes when the machine runs out
 * of cases. Interrupting the command stops the machine.
 *
 * Do not also tick this machine somewhere else (an [ArchitectureManager],
 * the OpMode loop) while the command is running — the machine would
 * advance twice per loop.
 */
class StateMachineCommand(val machine: StateMachine, name: String = "StateMachineCommand") : Command() {
    init {
        this.name = requireBuilderName("StateMachineCommand", name)
    }

    override fun start(): Unit {
        machine.start()
    }

    override fun loop(): Unit {
        machine.update()
    }

    override fun isRunning(): Boolean = (!machine.isFinished())

    override fun end(endCondition: EndCondition): Unit {
        if (endCondition == EndCondition.INTERRUPTED) {
            machine.stop()
        }
    }
}

/**
 * Runs a behavior tree (its [root]) as a command: each [loop] ticks the
 * tree once, and the command finishes when the tick returns anything other
 * than RUNNING. A tree that returns FAILURE still finishes the command —
 * commands have no failure, so FAILURE maps to "done" just like SUCCESS.
 * Interrupting the command invalidates the tree.
 *
 * Do not also tick this tree somewhere else while the command is running.
 */
class TreeCommand(val root: BehaviorNode, name: String = "TreeCommand") : Command() {
    private var lastRunning: NodeStatus = NodeStatus.RUNNING

    init {
        this.name = requireBuilderName("TreeCommand", name)
    }

    override fun start(): Unit {
        // Reset the remembered status so a finished TreeCommand can be
        // scheduled again: without this, isRunning() would still report
        // the previous run's terminal status and the command would end
        // before ticking the tree. The first loop() tick starts the tree.
        lastRunning = NodeStatus.RUNNING
    }

    override fun loop(): Unit {
        lastRunning = root.tick()
    }

    override fun isRunning(): Boolean = (lastRunning == NodeStatus.RUNNING)

    override fun end(endCondition: EndCondition): Unit {
        if (endCondition == EndCondition.INTERRUPTED) {
            root.invalidate()
        }
    }
}

/**
 * Runs a [command] as a [Case]: each [onExecute] ticks the command once,
 * and the case advances to the next case when the command finishes. Leaving
 * the case early (a jump, or the machine stopping) interrupts the command.
 *
 * The command runs inline, not through a scheduler: its requirements are
 * not checked against anything else, and it keeps its own blackboard (the
 * scheduler is what attaches the shared board). Schedule the command
 * instead if it must share data or conflict with other commands.
 */
class CommandCase(state: State, val command: ICommand) : Case(state) {
    override fun onExecute() {
        val running = command.execute()
        if (!running) {
            transitionToNext()
        }
    }

    override fun onTransition(other: Case?) {
        // Safe after a natural finish too: Command.invalidate() is a
        // no-op once end() has run, and ICommand requires it to be safe
        // on a command that never started.
        command.invalidate()
    }
}

/**
 * Runs a behavior tree (its [root]) as a [Case]: each [onExecute] ticks
 * the tree once, and the case advances when the tick returns anything
 * other than RUNNING. Leaving the case early invalidates the tree.
 * (A tree that returns FAILURE still advances the case — nodes have no
 * "command failed" equivalent on this side either.)
 */
class TreeCase(state: State, val root: BehaviorNode) : Case(state) {
    override fun onExecute() {
        val running = root.tick()
        if (running != NodeStatus.RUNNING) {
            transitionToNext()
        }
    }

    override fun onTransition(other: Case?) {
        root.invalidate()
    }
}

/**
 * Runs a [command] as a behavior-tree node: each tick executes the command
 * once. A finished command reports SUCCESS — commands have no failure, so
 * there is no FAILURE mapping. Invalidating the node interrupts the
 * command. (Invalidating after a natural finish is a no-op.)
 *
 * Like [CommandCase], the command runs inline, not through a scheduler:
 * its requirements are not checked, and it keeps its own blackboard.
 */
class CommandNode(
    val command: ICommand,
    blackboard: Blackboard,
    name: String = command.name
) : ActionNode(
    name.ifBlank { "CommandNode" },
    blackboard,
    start = null,
    tick = Supplier {
        if (command.execute()) NodeStatus.RUNNING else NodeStatus.SUCCESS
    },
    end = { command.invalidate() }
)

/**
 * Runs a [machine] as a behavior-tree node: the first tick starts the
 * machine, each tick updates it once, and the node reports SUCCESS when
 * the machine runs out of cases. Ending the node (including invalidation)
 * stops the machine. Ticking the node again after it finished restarts
 * the machine from its first case.
 *
 * Do not also update this machine somewhere else while the node is running.
 */
class StateMachineNode(
    val machine: StateMachine,
    blackboard: Blackboard,
    name: String = "StateMachineNode"
) : ActionNode(
    requireBuilderName("StateMachineNode", name),
    blackboard,
    start = { machine.start() },
    tick = Supplier {
        machine.update()
        if (machine.isFinished()) NodeStatus.SUCCESS else NodeStatus.RUNNING
    },
    end = { machine.stop() }
)

/**
 * Runs a GOAP [agent] as a cmd1 command: each [loop] ticks the agent
 * once, and the command finishes when the agent's goal is reached.
 *
 * Interrupting the command only stops ticking the agent: [GoapAgent] has
 * no stop/reset, so its current action is not ended early — the next tick
 * (from wherever the agent is driven next) resumes the plan. Do not also
 * tick this agent somewhere else (registered with an
 * [ArchitectureManager], a [ArchitectureConverter.runAgent] stream) while
 * the command is running.
 */
class GoapAgentCommand(val agent: GoapAgent, name: String = "GoapAgentCommand") : Command() {
    init {
        this.name = requireBuilderName("GoapAgentCommand", name)
    }

    override fun start(): Unit {
        // Nothing to start: the first loop() tick plans and acts. If the
        // goal is already reached, the command finishes on its first tick
        // without acting.
        finished = false
    }

    private var finished = false

    override fun loop(): Unit {
        finished = if (agent.goalReached()) {
            true
        } else {
            agent.tick()
            agent.goalReached()
        }
    }

    override fun isRunning(): Boolean = (!finished)

    override fun end(endCondition: EndCondition): Unit {
        // GoapAgent has no stop: interrupting just stops ticking it (see
        // the class docs). Nothing to clean up here.
    }
}

/**
 * Runs a cmd2 [command] (a stream, or any cmd2 command) as a cmd1
 * command: [start] initializes it, each [loop] executes it once, and the
 * command finishes when the cmd2 command reports finished. Interrupting
 * or suspending forwards the matching cmd2 end condition; resuming from
 * suspension calls the cmd2 command's `resume()` instead of
 * re-initializing it.
 *
 * The cmd2 command's requirement tokens become this command's cmd1
 * requirement tokens (the same token objects), so conflicts against other
 * cmd1 commands holding those tokens are honored. Priority and the
 * interruption/conflict/blocked behaviors are not carried across — the
 * two frameworks' enums differ; set them on this command if needed.
 *
 * Do not also schedule the cmd2 command on the stream scheduler while
 * this wrapper runs it.
 */
class StreamAsCommand(
    val command: StreamCommand,
    name: String = command.name
) : Command() {
    private var finished = false
    private var suspended = false

    init {
        this.name = name.ifBlank { "StreamAsCommand" }
        addRequirements(*command.requirements.toTypedArray())
    }

    override fun start(): Unit {
        finished = false
        if (suspended) {
            suspended = false
            command.resume()
        } else {
            command.initialize()
        }
    }

    override fun loop(): Unit {
        // Polarity flip: cmd2 execute() returns true when finished;
        // cmd1 isRunning() must return true while still running.
        finished = command.execute()
    }

    override fun isRunning(): Boolean = (!finished)

    override fun end(endCondition: EndCondition): Unit {
        when (endCondition) {
            EndCondition.NATURALLY -> command.end(StreamEndCondition.NATURALLY)
            EndCondition.INTERRUPTED -> command.end(StreamEndCondition.INTERRUPTED)
            EndCondition.SUSPENDED -> {
                suspended = true
                command.end(StreamEndCondition.SUSPENDED)
            }
        }
    }
}

/**
 * Switches between architectures: a state machine, a case, a command, and
 * a behavior tree can each be wrapped to run as one of the others.
 *
 * | From | To command | To case | To node |
 * |---|---|---|---|
 * | StateMachine | [toCommand] | — (wrap its cases instead) | [toNode] |
 * | Case | [toCommand] | — | [toNode] |
 * | Command | — | [toCase] | [toNode] |
 * | BehaviorNode | [toCommand] | [toCase] | — (it already is one) |
 * | GoapAgent | [toCommand] | — | — |
 * | cmd1 command | — | [toCase] | [toNode] | (to cmd2: [toStream])
 * | cmd2 command/stream | [toCommand] | — | — |
 *
 * Two rules apply to every conversion:
 * - A converted thing runs inline where it lands: a command-as-case or
 *   command-as-node is ticked by the machine/tree directly, not by a
 *   scheduler, so its requirements are not checked and it keeps its own
 *   blackboard. Only a command scheduled through a scheduler shares the
 *   manager's board.
 * - A converted thing must be driven in exactly one place: do not tick a
 *   machine (or tree) both through its wrapper and through an
 *   [ArchitectureManager] or the OpMode loop.
 * - A single [Case] converts through a one-case machine, so it can only
 *   finish by advancing ([Case.transitionToNext]); jumping to a state
 *   that is not in that one-case machine throws.
 * - Commands have no FAILURE: a finished command-as-node reports SUCCESS,
 *   and a FAILED tree-as-command still counts as finished.
 * - The stream factories below ([tickActors], [fromNode], [runNode],
 *   [runAgent], [tickAgent]) tick their runtime/agent themselves. That
 *   is for OpModes driven purely by the stream scheduler: if you also
 *   call [ArchitectureManager.tickAll] (which ticks actors, dataflow,
 *   and registered agents) or registered the agent with the manager,
 *   do not schedule these streams — the runtime/agent would advance
 *   twice per loop. Pick one driver per runtime. (The ticking is kept,
 *   rather than removed, because stream-only OpModes have no other
 *   tick; removing it would silently freeze their actors/subscriptions.)
 */
object ArchitectureConverter {

    /** Wraps a state machine as a command. */
    @JvmStatic
    fun toCommand(machine: StateMachine): StateMachineCommand =
        StateMachineCommand(machine)

    /** Wraps a state machine as a command, with a custom command name. */
    @JvmStatic
    fun toCommand(machine: StateMachine, name: String): StateMachineCommand =
        StateMachineCommand(machine, name)

    /** Wraps a single case as a command (through a one-case machine; see the class docs). */
    @JvmStatic
    fun toCommand(case: Case): StateMachineCommand =
        StateMachineCommand(StateMachine(case))

    /** Wraps a single case as a command, with a custom command name. */
    @JvmStatic
    fun toCommand(case: Case, name: String): StateMachineCommand =
        StateMachineCommand(StateMachine(case), name)

    /** Wraps a behavior tree (its root node) as a command. */
    @JvmStatic
    fun toCommand(root: BehaviorNode): TreeCommand =
        TreeCommand(root)

    /** Wraps a behavior tree (its root node) as a command, with a custom command name. */
    @JvmStatic
    fun toCommand(root: BehaviorNode, name: String): TreeCommand =
        TreeCommand(root, name)

    /** Wraps a command as a case with this state. */
    @JvmStatic
    fun toCase(command: ICommand, state: State): CommandCase =
        CommandCase(state, command)

    /** Wraps a behavior tree (its root node) as a case with this state. */
    @JvmStatic
    fun toCase(root: BehaviorNode, state: State): TreeCase =
        TreeCase(state, root)

    /** Wraps a command as a behavior-tree node. */
    @JvmStatic
    fun toNode(command: ICommand, blackboard: Blackboard): CommandNode =
        CommandNode(command, blackboard)

    /** Wraps a command as a behavior-tree node, with a custom node name. */
    @JvmStatic
    fun toNode(command: ICommand, blackboard: Blackboard, name: String): CommandNode =
        CommandNode(command, blackboard, requireBuilderName("CommandNode", name))

    /** Wraps a state machine as a behavior-tree node. */
    @JvmStatic
    fun toNode(machine: StateMachine, blackboard: Blackboard): StateMachineNode =
        StateMachineNode(machine, blackboard)

    /** Wraps a state machine as a behavior-tree node, with a custom node name. */
    @JvmStatic
    fun toNode(machine: StateMachine, blackboard: Blackboard, name: String): StateMachineNode =
        StateMachineNode(machine, blackboard, name)

    /** Wraps a single case as a behavior-tree node (through a one-case machine; see the class docs). */
    @JvmStatic
    fun toNode(case: Case, blackboard: Blackboard): StateMachineNode =
        StateMachineNode(StateMachine(case), blackboard)

    /** Wraps a single case as a behavior-tree node, with a custom node name. */
    @JvmStatic
    fun toNode(case: Case, blackboard: Blackboard, name: String): StateMachineNode =
        StateMachineNode(StateMachine(case), blackboard, name)

    /** Wraps a GOAP agent as a cmd1 command (finishes when the goal is reached). */
    @JvmStatic
    fun toCommand(agent: GoapAgent): GoapAgentCommand =
        GoapAgentCommand(agent)

    /** Wraps a GOAP agent as a cmd1 command, with a custom command name. */
    @JvmStatic
    fun toCommand(agent: GoapAgent, name: String): GoapAgentCommand =
        GoapAgentCommand(agent, name)

    /**
     * Wraps a cmd2 command or stream as a cmd1 command. See
     * [StreamAsCommand] for what carries across (requirements do;
     * priority and conflict behaviors do not).
     */
    @JvmStatic
    fun toCommand(command: StreamCommand): StreamAsCommand =
        StreamAsCommand(command)

    /** Wraps a cmd2 command or stream as a cmd1 command, with a custom name. */
    @JvmStatic
    fun toCommand(command: StreamCommand, name: String): StreamAsCommand =
        StreamAsCommand(command, requireBuilderName("StreamAsCommand", name))

    /**
     * Wraps a cmd1 command as a cmd2 stream: each stream tick executes the
     * command once, and the stream finishes when the command does.
     * Cancelling the stream interrupts the command; suspending the stream
     * suspends it.
     *
     * cmd1 requirement tokens are untyped, so they cannot become cmd2
     * [Token]s automatically: pass the cmd2 tokens this stream should
     * require as [requirements]. Do not also schedule the cmd1 command on
     * a cmd1 scheduler while the stream runs it.
     */
    @JvmStatic
    fun toStream(command: ICommand, vararg requirements: Token): Stream<Boolean> {
        var running = true
        val stream = Stream.lifecycle(
            command.name.ifBlank { "command" },
            Runnable { running = true },
            Runnable { running = command.execute() },
            BooleanSupplier { !running },
            Consumer { condition ->
                when (condition) {
                    StreamEndCondition.INTERRUPTED -> command.invalidate()
                    StreamEndCondition.SUSPENDED -> command.suspend()
                    StreamEndCondition.NATURALLY -> Unit
                }
            }
        )
        return if (requirements.isEmpty()) stream else stream.requiring(*requirements)
    }

    // ---- cmd2 streams / actors / dataflow / GOAP ----

    /**
     * A stream that ticks every actor mailbox each loop. Schedule once —
     * and only if nothing else ticks actors: [ArchitectureManager.tickAll]
     * already does, so scheduling this alongside tickAll double-ticks
     * every mailbox. For stream-scheduler-only OpModes.
     */
    @JvmStatic
    fun tickActors(): Stream<Boolean> = Streams.run(Runnable { Actors.tick() })

    /** Sends one actor message, then finishes. */
    @JvmStatic
    fun <M> tell(ref: ActorRef<M>, message: M): Stream<Boolean> =
        Streams.runOnce(Runnable { ref.tell(message) })

    /**
     * Runs a dataflow graph as a stream until [done] is true: each tick
     * advances [output]'s runtime (the shared Dataflow runtime unless the
     * graph was built on its own) and reads [output]. [done] must be on
     * the same runtime. Do not also tick that runtime elsewhere
     * ([ArchitectureManager.tickAll] ticks the shared one) or the graph
     * advances twice per loop.
     */
    @JvmStatic
    fun <T> fromNode(output: Node<T>, done: BooleanNode,
                     vararg requirements: Token): Stream<Boolean> {
        require(output.runtime() === done.runtime()) {
            "fromNode: output and done are on different dataflow runtimes"
        }
        return Streams.run(Runnable {
            output.runtime().tick()
            output.get()
        }).requiring(*requirements).until(BooleanSupplier { done.getAsBoolean() })
    }

    /**
     * Runs a dataflow graph forever, writing output to [sink] each tick.
     * Ticks [output]'s runtime itself — same one-driver rule as [fromNode]:
     * do not combine with [ArchitectureManager.tickAll] for the shared
     * runtime.
     */
    @JvmStatic
    fun <T> runNode(output: Node<T>, sink: Consumer<T>,
                    vararg requirements: Token): Stream<Boolean> =
        Streams.run(Runnable {
            output.runtime().tick()
            sink.accept(output.get())
        }).requiring(*requirements)

    /**
     * A stream that ticks a GOAP agent until its goal is reached. Do not
     * also register the agent with [ArchitectureManager.agent] +
     * [ArchitectureManager.tickAll], or it ticks twice per loop.
     */
    @JvmStatic
    fun runAgent(agent: GoapAgent): Stream<Boolean> =
        Streams.run(Runnable { agent.tick() }).until(BooleanSupplier { agent.goalReached() })

    /** A stream that ticks a GOAP agent forever (replanning as needed). Same one-driver rule as [runAgent]. */
    @JvmStatic
    fun tickAgent(agent: GoapAgent): Stream<Boolean> =
        Streams.run(Runnable { agent.tick() })

    /**
     * A GOAP action whose work is a cmd2 stream: [stream] is built and
     * scheduled when the action starts, the action is done when the
     * stream finishes, and leaving the action early cancels the stream.
     *
     * If the scheduler rejects the stream (a conflicting stream that
     * cannot be interrupted), the rejection is logged and the action
     * reports done immediately so the agent replans instead of waiting
     * forever on a stream that never started. A queued stream simply
     * waits: it is not done until it runs and finishes.
     */
    @JvmStatic
    fun streamAction(name: String,
                     stream: Supplier<Stream<Boolean>>): GoapAction.Builder {
        requireBuilderName("streamAction", name)
        var running: StreamCommand? = null
        return GoapAction.named(name)
            .perform {
                val command = stream.get()
                running = command
                val result = StreamScheduler.getInstance().schedule(command)
                if (result == StreamScheduleResult.REJECTED) {
                    Logger.warn(BAType.FTC, 
                        "com.rmsftc.ftc: Stream Rejected",
                        "streamAction \"$name\": stream rejected by scheduler; " +
                            "action reports done so the agent can replan"
                    )
                    running = null
                }
            }
            .doneWhen {
                val command = running
                // UNKNOWN: scheduler has no record (e.g. it was reset
                // under us) — the stream is gone, so the action is done.
                command == null || StreamScheduler.getInstance()
                    .getLifecycle(command).let {
                        it == CommandLifecycle.FINISHED || it == CommandLifecycle.UNKNOWN
                    }
            }
            .onEnd { finished ->
                val command = running
                if (!finished && command != null) {
                    StreamScheduler.getInstance().cancel(command)
                }
            }
    }

    /**
     * A GOAP action whose work is a cmd1 command: [command] is built when
     * the action starts and ticked inline by the agent (not through a
     * scheduler, so its requirements are not checked), the action is done
     * when the command finishes, and leaving the action early interrupts
     * the command. The command is ticked from the action's done check,
     * which the agent polls once per tick — do not poll the built
     * action's `isDone()` yourself, or the command would tick extra
     * times. The cmd1 twin of [streamAction].
     */
    @JvmStatic
    fun commandAction(name: String,
                      command: Supplier<ICommand>): GoapAction.Builder {
        requireBuilderName("commandAction", name)
        var running: ICommand? = null
        var done = false
        return GoapAction.named(name)
            .perform {
                running = command.get()
                done = false
            }
            .doneWhen {
                val current = running
                if (current == null) {
                    true
                } else {
                    if (!done) {
                        done = !current.execute()
                    }
                    done
                }
            }
            .onEnd { finished ->
                if (!finished) {
                    running?.invalidate()
                }
                running = null
            }
    }
}
