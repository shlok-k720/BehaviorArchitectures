package com.rmsftc.cmd2.command;

import com.rmsftc.cmd2.behavior.BlockedBehavior;
import com.rmsftc.cmd2.behavior.CommandLifecycle;
import com.rmsftc.cmd2.behavior.ConflictBehavior;
import com.rmsftc.cmd2.behavior.EndCondition;
import com.rmsftc.cmd2.behavior.InterruptionBehavior;
import com.rmsftc.cmd2.behavior.ScheduleResult;
import com.rmsftc.cmd2.frp.ProxyStream;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.frp.WaitStream;
import com.rmsftc.cmd2.frp.WaitUntilStream;
import com.rmsftc.cmd2.frp.group.ParallelDeadlineStreamGroup;
import com.rmsftc.cmd2.frp.group.ParallelRaceStreamGroup;
import com.rmsftc.cmd2.frp.group.ParallelStreamGroup;
import com.rmsftc.cmd2.frp.group.SequentialStreamGroup;
import com.rmsftc.cmd2.priority.Priority;
import com.rmsftc.cmd2.requirements.Token;
import com.rmsftc.cmd2.scheduler.ComposedStreams;
import com.rmsftc.cmd2.scheduler.Scheduler;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The full-featured command base class, modeled on SolversLib's
 * CommandBase. {@link Command} itself is only a name and a lifecycle;
 * everything else lives here: requirements, priority, conflict behavior,
 * scheduling helpers, and decorators ({@link #andThen}, {@link #alongWith},
 * {@link #withTimeout}, and friends).
 *
 * <p>Most cmd2 commands are streams ({@link Stream}
 * extends this class); extend CommandBase directly only when the logic is
 * genuinely lifecycle-shaped. Call {@link #addRequirements} in your
 * constructor and override the lifecycle methods you need. Defaults: no requirements,
 * priority 0, interruption {@link InterruptionBehavior#CANCEL_SELF},
 * conflict {@link ConflictBehavior#OVERRIDE}, blocked
 * {@link BlockedBehavior#CANCEL} — the same behavior as cmd1/WPILib.
 *
 * <p><b>Configure before composing.</b> Decorators and groups snapshot
 * requirements (and, for stream operators, scheduling metadata) at
 * composition time; changing this command afterwards does not change the
 * composed result.
 */
public abstract class CommandBase implements Command {
    protected String name;
    private final Set<Token> requirements = new HashSet<>();
    private Priority priority = Priority.defaultPriority();
    private InterruptionBehavior interruptionBehavior = InterruptionBehavior.CANCEL_SELF;
    private ConflictBehavior conflictBehavior = ConflictBehavior.OVERRIDE;
    private BlockedBehavior blockedBehavior = BlockedBehavior.CANCEL;

    public CommandBase(String name) {
        this.name = name;
    }

    public CommandBase() {
        this("Command");
    }

    @Override
    public String getName() {
        return name;
    }

    public CommandBase withName(String name) {
        this.name = name;
        return this;
    }

    // Lifecycle defaults: override what you need.

    @Override
    public void initialize() {
    }

    /** Called instead of {@link #initialize} when resuming from suspend. */
    @Override
    public void resume() {
    }

    /**
     * Runs one tick: calls {@link #loop}, then reports finished when
     * {@link #done} is true. Override {@code loop} and {@code done},
     * not this.
     */
    @Override
    public final boolean execute() {
        loop();
        return done();
    }

    /** One tick of work. Override this (and {@link #done}). */
    protected void loop() {
    }

    @Override
    public boolean done() {
        return false;
    }

    @Override
    public void end(EndCondition endCondition) {
    }

    // Requirements and behavior metadata (read by the scheduler).

    /** Declares tokens this command needs exclusive access to while running. */
    public final void addRequirements(Token... tokens) {
        Collections.addAll(requirements, tokens);
    }

    public Set<Token> getRequirements() {
        return Collections.unmodifiableSet(requirements);
    }

    public Priority priority() {
        return priority;
    }

    public InterruptionBehavior getInterruptionBehavior() {
        return interruptionBehavior;
    }

    public ConflictBehavior getConflictBehavior() {
        return conflictBehavior;
    }

    public BlockedBehavior getBlockedBehavior() {
        return blockedBehavior;
    }

    // Fluent configuration. Each returns this command for chaining.

    public CommandBase withPriority(int priority) {
        this.priority = new Priority(priority);
        return this;
    }

    public CommandBase withInterruptionBehavior(InterruptionBehavior behavior) {
        this.interruptionBehavior = behavior;
        return this;
    }

    public CommandBase withConflictBehavior(ConflictBehavior behavior) {
        this.conflictBehavior = behavior;
        return this;
    }

    public CommandBase withBlockedBehavior(BlockedBehavior behavior) {
        this.blockedBehavior = behavior;
        return this;
    }

    // Scheduling helpers, via the shared scheduler instance.

    /** Schedules this command on the shared scheduler. */
    public ScheduleResult schedule() {
        return Scheduler.getInstance().schedule(this);
    }

    /** Cancels this command if it is scheduled. */
    public void cancel() {
        Scheduler.getInstance().cancel(this);
    }

    public boolean isScheduled() {
        CommandLifecycle lifecycle = Scheduler.getInstance().getLifecycle(this);
        return lifecycle == CommandLifecycle.QUEUED
                || lifecycle == CommandLifecycle.RUNNING
                || lifecycle == CommandLifecycle.SUSPENDED;
    }

    // Decorators. Each returns a new command wrapping this one; the
    // wrapped instance then belongs to the wrapper and must not be
    // scheduled separately. Requirements are snapshot at composition:
    // configure this command (and any others) before composing.

    /** Runs this command, then the others, one at a time. */
    public Stream<Boolean> andThen(Command... next) {
        // children are marked composed by the group constructor
        Command[] all = new Command[next.length + 1];
        all[0] = this;
        System.arraycopy(next, 0, all, 1, next.length);
        return new SequentialStreamGroup(all);
    }

    /** Runs this command and the others at the same time; finishes when all do. */
    public Stream<Boolean> alongWith(Command... others) {
        Command[] all = new Command[others.length + 1];
        all[0] = this;
        System.arraycopy(others, 0, all, 1, others.length);
        return new ParallelStreamGroup(all);
    }

    /** Runs this command and the others at the same time; finishes when the first does. */
    public Stream<Boolean> raceWith(Command... others) {
        Command[] all = new Command[others.length + 1];
        all[0] = this;
        System.arraycopy(others, 0, all, 1, others.length);
        return new ParallelRaceStreamGroup(all);
    }

    /** Runs this command and the others; finishes when this command does. */
    public Stream<Boolean> withDeadline(Command... others) {
        return new ParallelDeadlineStreamGroup(this, others);
    }

    /** Runs this command and the others; finishes when {@code deadline} does. */
    public Stream<Boolean> deadlineWith(Command deadline) {
        return new ParallelDeadlineStreamGroup(deadline, this);
    }

    /** Interrupts this command if it runs longer than {@code timeoutMs}. */
    public Stream<Boolean> withTimeout(long timeoutMs) {
        return raceWith(new WaitStream(timeoutMs));
    }

    /** Interrupts this command as soon as {@code condition} becomes true. */
    public Stream<Boolean> until(BooleanSupplier condition) {
        return raceWith(new WaitUntilStream(condition));
    }

    /** Runs this command only while {@code condition} stays true. */
    public Stream<Boolean> onlyWhile(BooleanSupplier condition) {
        return raceWith(new WaitUntilStream(() -> !condition.getAsBoolean()));
    }

    /** Restarts this command every time it finishes, forever. */
    public Stream<Boolean> repeatedly() {
        CommandBase self = this;
        ComposedStreams.markComposed(self, name + " (repeated)");
        boolean[] suspended = {false};
        Stream<Boolean> stream = Stream.lifecycle(name + " (repeated)",
                () -> {
                    suspended[0] = false;
                    self.initialize();
                },
                () -> {
                    if (self.execute()) {
                        self.end(EndCondition.NATURALLY);
                        self.initialize();
                    }
                },
                () -> false,
                condition -> {
                    if (suspended[0] && condition != EndCondition.SUSPENDED) {
                        suspended[0] = false;
                        return;
                    }
                    suspended[0] = condition == EndCondition.SUSPENDED;
                    self.end(condition);
                },
                () -> {
                    if (suspended[0]) {
                        suspended[0] = false;
                        self.resume();
                    }
                });
        stream.addRequirements(self.getRequirements().toArray(new Token[0]));
        return stream;
    }

    /**
     * Runs {@code action} once when this command finally ends, however it
     * ends. Suspending does not fire it; cancelling while suspended does.
     */
    public Stream<Boolean> finallyDo(Consumer<EndCondition> action) {
        CommandBase self = this;
        ComposedStreams.markComposed(self, name + " (finally)");
        boolean[] suspended = {false};
        boolean[] fired = {false};
        boolean[] childDone = {false};
        Stream<Boolean> stream = Stream.lifecycle(name + " (finally)",
                () -> {
                    suspended[0] = false;
                    fired[0] = false;
                    childDone[0] = false;
                    self.initialize();
                },
                () -> childDone[0] = self.execute(),
                () -> childDone[0],
                condition -> {
                    if (condition == EndCondition.SUSPENDED) {
                        suspended[0] = true;
                        self.end(condition);
                        return;
                    }
                    if (suspended[0]) {
                        // Already ended with SUSPENDED; no second end.
                        suspended[0] = false;
                    } else {
                        self.end(condition);
                    }
                    if (!fired[0]) {
                        fired[0] = true;
                        action.accept(condition);
                    }
                },
                () -> {
                    if (suspended[0]) {
                        suspended[0] = false;
                        self.resume();
                    }
                });
        stream.addRequirements(self.getRequirements().toArray(new Token[0]));
        return stream;
    }

    /**
     * Wraps this command in a proxy: the proxy claims no requirements, so
     * this command can run inside a group without the group claiming its
     * tokens. This command is not marked composed.
     */
    public Stream<Boolean> asProxy() {
        return new ProxyStream(this);
    }

    /** Runs {@code action} once before this command initializes. */
    public Stream<Boolean> beforeStarting(Runnable action) {
        return Streams.runOnce(action).andThen(this);
    }

    /** Runs this command only if the condition holds at initialize. */
    public Stream<Boolean> onlyIf(BooleanSupplier condition) {
        return Streams.either(this, Streams.none(), condition);
    }

    /** Runs this command only if the condition does not hold at initialize. */
    public Stream<Boolean> unless(BooleanSupplier condition) {
        return Streams.either(Streams.none(), this, condition);
    }

    protected CommandBase withRequirementsOf(CommandBase other) {
        addRequirements(other.getRequirements().toArray(new Token[0]));
        return this;
    }
}
