package com.rmsftc.cmd1.cmd

import com.rmsftc.cmd1.BlockedBehavior
import com.rmsftc.cmd1.ConflictBehavior
import com.rmsftc.cmd1.EndCondition
import com.rmsftc.cmd1.InterruptionBehavior
import com.rmsftc.cmd1.cmd.decorators.CallbackCommand
import com.rmsftc.cmd1.cmd.decorators.ConflictBehaviorCommand
import com.rmsftc.cmd1.cmd.decorators.FinallyDoCommand
import com.rmsftc.cmd1.cmd.decorators.InterruptBehaviorCommand
import com.rmsftc.cmd1.cmd.decorators.NamedCommand
import com.rmsftc.cmd1.cmd.decorators.PerpetualCommand
import com.rmsftc.cmd1.cmd.decorators.RepeatCommand
import com.rmsftc.cmd1.cmd.decorators.RetryCommand
import com.rmsftc.cmd1.cmd.decorators.RunsWhenDisabledCommand
import com.rmsftc.cmd1.cmd.forking.ProxyCommand
import com.rmsftc.cmd1.cmd.groups.ParallelCommandGroup
import com.rmsftc.cmd1.cmd.groups.ParallelDeadlineGroup
import com.rmsftc.cmd1.cmd.groups.ParallelRaceGroup
import com.rmsftc.cmd1.cmd.groups.SequentialCommandGroup
import com.rmsftc.cmd1.cmd.selectors.ConditionalCommand
import com.rmsftc.cmd1.scheduler.Scheduler
import com.rmsftc.utils.blackboard.Blackboard
import java.util.function.BooleanSupplier
import java.util.function.Consumer

/**
 * The base class for commands, with the same started-flag lifecycle as
 * `BehaviorNode` in the behaviorTrees module:
 *
 * - [start] runs once, on the first [execute] tick.
 * - [loop] runs on every tick while the command is active.
 * - [isRunning] reports whether the command is still running.
 * - [end] runs once when the command finishes ([EndCondition.NATURALLY]) or
 *   is aborted ([EndCondition.INTERRUPTED]).
 *
 * Subclasses declare their requirements in the constructor with
 * [addRequirements]. Use the decorator methods below (or the [Commands]
 * factories) to compose commands instead of subclassing where possible.
 *
 * WARNING — polarity: in cmd1, [execute] returns `true` while the
 * command is **still running** and `false` once it has finished. cmd2
 * is the exact opposite (`true` means finished). Do not carry the
 * check from one framework to the other without flipping it.
 */
abstract class CommandBase : Command {
    private var isStarted = false
    private var isSuspended = false
    private var board: Blackboard = Blackboard()
    private val requirementSet = LinkedHashSet<Any>()

    override val requirements: Set<Any>
        get() = requirementSet.toSet()
    override var priority: Int = 0
    override var interruptionBehavior: InterruptionBehavior = InterruptionBehavior.CANCEL_SELF
    override var blockedBehavior: BlockedBehavior = BlockedBehavior.CANCEL
    override var conflictBehavior: ConflictBehavior = ConflictBehavior.OVERRIDE
    override var runsWhenDisabled: Boolean = false
    override var name: String = javaClass.simpleName

    /**
     * The shared blackboard: set by the scheduler when this command is
     * scheduled (see [attachBlackboard]), so commands can share data the
     * way BehaviorTrees nodes do. Unscheduled commands keep their own
     * private board. Composites override [attachBlackboard] to pass the
     * board down to their children.
     */
    protected fun blackboard(): Blackboard = board

    /** Called by the scheduler (same module) when this command is scheduled. */
    internal open fun attachBlackboard(board: Blackboard) {
        this.board = board
    }

    /** Declares the requirement tokens this command needs. Call from
     * the constructor. */
    protected fun addRequirements(vararg tokens: Any) {
        requirementSet.addAll(tokens)
    }

    override fun execute(): Boolean {
        if (!isStarted) {
            // Resuming from suspension continues without start() again.
            if (!isSuspended) {
                start()
            }
            isSuspended = false
            isStarted = true
        }
        loop()
        val running = isRunning()
        if (!running) {
            end(EndCondition.NATURALLY)
            isStarted = false
        }
        return running
    }

    /** Runs once when the command first starts. */
    abstract fun start()

    /** Runs on every tick while the command is active. */
    abstract fun loop()

    /** Reports whether the command is still running. */
    abstract fun isRunning(): Boolean

    /** Runs once when the command finishes or is aborted. */
    abstract fun end(endCondition: EndCondition)

    /**
     * Aborts this command: ends it with [EndCondition.INTERRUPTED] if it
     * started, and does nothing if it never started. Groups and wrappers
     * override this to abort their children first.
     */
    override fun invalidate() {
        if (isStarted || isSuspended) {
            end(EndCondition.INTERRUPTED)
            isStarted = false
            isSuspended = false
        }
    }

    /**
     * Suspends this command: runs [end] with [EndCondition.SUSPENDED] and
     * keeps its state, so the next [execute] goes straight to [loop]
     * without [start] running again. A no-op if it never started.
     * Composites override [end] to forward the suspension to their
     * unfinished children.
     */
    override fun suspend() {
        if (isStarted) {
            end(EndCondition.SUSPENDED)
            isStarted = false
            isSuspended = true
        }
    }

    // ---- Decorators (each returns a new command; this command is consumed) ----

    /** Runs [next] after this command finishes. */
    fun andThen(vararg next: Command): CommandBase = SequentialCommandGroup(this, *next)

    /** Runs [action] once after this command finishes. */
    fun andThen(action: Runnable, vararg tokens: Any): CommandBase =
        andThen(Commands.runOnce(action, *tokens))

    /** Runs [before] before this command starts. */
    fun beforeStarting(before: Command): CommandBase = SequentialCommandGroup(before, this)

    /** Runs [action] once before this command starts. */
    fun beforeStarting(action: Runnable, vararg tokens: Any): CommandBase =
        beforeStarting(Commands.runOnce(action, *tokens))

    /** Runs this command and [parallel] at the same time; finishes when all finish. */
    fun alongWith(vararg parallel: Command): CommandBase = ParallelCommandGroup(this, *parallel)

    /** Runs this command and [parallel] at the same time; finishes when the first finishes. */
    fun raceWith(vararg parallel: Command): CommandBase = ParallelRaceGroup(this, *parallel)

    /** Runs this command alongside [deadline]; finishes when [deadline] finishes. */
    fun deadlineWith(deadline: Command): CommandBase = ParallelDeadlineGroup(deadline, this)

    /** Runs this command as the deadline alongside [parallel]; finishes when this finishes. */
    fun withDeadline(vararg parallel: Command): CommandBase = ParallelDeadlineGroup(this, *parallel)

    /** Finishes this command after [millis] milliseconds, even if it would run longer. */
    fun withTimeout(millis: Long): CommandBase = ParallelRaceGroup(this, WaitCommand(millis))

    /** Finishes this command as soon as [condition] becomes true. */
    fun until(condition: BooleanSupplier): CommandBase =
        ParallelRaceGroup(this, WaitUntilCommand(condition))

    /** Runs this command only while [condition] stays true. */
    fun onlyWhile(condition: BooleanSupplier): CommandBase =
        ParallelRaceGroup(this, WaitUntilCommand(BooleanSupplier { !condition.asBoolean }))

    /** Runs this command only if [condition] is true when it starts. */
    fun onlyIf(condition: BooleanSupplier): CommandBase =
        ConditionalCommand(this, Commands.none(), condition)

    /** Skips this command if [condition] is true when it starts. */
    fun unless(condition: BooleanSupplier): CommandBase =
        ConditionalCommand(Commands.none(), this, condition)

    /** Restarts this command from the beginning every time it finishes,
     * until it is interrupted. */
    fun repeatedly(): CommandBase = RepeatCommand(this)

    /** Restarts this command from the beginning every time it finishes,
     * [times] times in total, then finishes. [times] must be > 0. */
    fun repeatedly(times: Int): CommandBase = RepeatCommand(this, times)

    /** Restarts this command from the beginning every time it finishes,
     * until [until] is true after a cycle finishes. */
    fun repeatedly(until: BooleanSupplier): CommandBase = RepeatCommand(this, until)

    /** Runs this command and never finishes, even after this command would
     * have finished on its own; its `loop()` keeps running until this
     * command is interrupted. */
    fun perpetually(): CommandBase = PerpetualCommand(this)

    /** Runs this command, then checks [successCondition]: if it is false,
     * runs this command again, up to [maxRetries] extra attempts. Running
     * out of retries finishes normally. */
    fun retryUntil(successCondition: BooleanSupplier, maxRetries: Int): CommandBase =
        RetryCommand(this, successCondition, maxRetries)

    /** Like [retryUntil], but retries run [retryCommand] instead of this
     * command. Both commands are consumed by the result. */
    fun retryWith(
        retryCommand: Command,
        successCondition: BooleanSupplier,
        maxRetries: Int
    ): CommandBase = RetryCommand(this, retryCommand, successCondition, maxRetries)

    /** Runs this command, and runs [action] once on the first tick
     * [condition] is true while it runs. More callbacks can be chained on
     * the returned command with its own `when` methods. */
    open fun `when`(condition: BooleanSupplier, action: Runnable): CallbackCommand =
        CallbackCommand(this).`when`(condition, action)

    /** Runs this command, and schedules [command] once on the first tick
     * [condition] is true while it runs. More callbacks can be chained on
     * the returned command with its own `when` methods. */
    open fun `when`(condition: BooleanSupplier, command: Command): CallbackCommand =
        CallbackCommand(this).`when`(condition, command)

    /** Waits [millis] milliseconds, then runs this command. */
    fun afterTime(millis: Long): CommandBase =
        SequentialCommandGroup(WaitCommand(millis), this)

    /** Runs this command, then waits [millis] milliseconds. */
    fun thenWait(millis: Long): CommandBase =
        SequentialCommandGroup(this, WaitCommand(millis))

    /** Schedules this command through the scheduler instead of running it
     * inline (for use inside groups); ends when the scheduled command ends. */
    fun asProxy(): CommandBase = asProxy(Scheduler.instance)

    /** Like [asProxy], but on [scheduler] instead of the default scheduler. */
    fun asProxy(scheduler: Scheduler): CommandBase = ProxyCommand(this, scheduler)

    /** Runs [handler] after this command ends, with the reason it ended. */
    fun finallyDo(handler: Consumer<EndCondition>): CommandBase = FinallyDoCommand(this, handler)

    /** Runs [action] after this command ends, whatever the reason. */
    fun finallyDo(action: Runnable): CommandBase =
        FinallyDoCommand(this, Consumer { _: EndCondition -> action.run() })

    /** Runs [handler] only if this command is interrupted. */
    fun handleInterrupt(handler: Runnable): CommandBase =
        FinallyDoCommand(this, Consumer { c -> if (c == EndCondition.INTERRUPTED) handler.run() })

    /** Changes what happens to this command when a same-priority command
     * conflicts with it. */
    fun withInterruptBehavior(behavior: InterruptionBehavior): CommandBase =
        InterruptBehaviorCommand(this, behavior)

    /** Changes what happens when this command needs a token held by a
     * running command at the same priority. */
    fun withConflictBehavior(behavior: ConflictBehavior): CommandBase =
        ConflictBehaviorCommand(this, behavior)

    /** Whether this command may run while the OpMode is inactive. */
    fun ignoringDisable(ignore: Boolean): CommandBase = RunsWhenDisabledCommand(this, ignore)

    /** Sets this command's name. */
    fun withName(name: String): CommandBase = NamedCommand(this, name)
}
