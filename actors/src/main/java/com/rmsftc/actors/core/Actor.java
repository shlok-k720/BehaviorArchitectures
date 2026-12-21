package com.rmsftc.actors.core;

import com.rmsftc.utils.logger.Logger;
import com.rmsftc.actors.logging.LogType;
import com.rmsftc.actors.logging.Fault;
import com.rmsftc.actors.logging.Faults;
import com.rmsftc.actors.mailbox.FifoMailbox;
import com.rmsftc.actors.mailbox.Mailbox;
import com.rmsftc.actors.messaging.TimerHandle;
import com.rmsftc.actors.supervision.SupervisionStrategy;
import com.rmsftc.actors.inspect.ActorSnapshot;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

/**
 * An actor: owns its state, receives messages through a mailbox, handles
 * them one at a time on the scheduler tick. Nobody touches its state
 * directly — send it a message instead.
 *
 * <p>Messages are a closed set defined with the actor. In Java, emulate a
 * sealed hierarchy with a private constructor and nested final subclasses,
 * and let each message apply itself — no {@code instanceof} chains, and
 * the compiler forces every message to have a handler:
 *
 * <pre>
 * public abstract class ShooterMessage {
 *     private ShooterMessage() {}
 *     abstract void apply(ShooterActor shooter);
 *
 *     public static final class SpinUp extends ShooterMessage {
 *         public final double velocity;
 *         public SpinUp(double velocity) { this.velocity = velocity; }
 *         void apply(ShooterActor s) { s.spinUp(velocity); }
 *     }
 * }
 *
 * public class ShooterActor extends Actor&lt;ShooterMessage&gt; {
 *     protected void receive(ShooterMessage message) { message.apply(this); }
 * }
 * </pre>
 *
 * <p>Extras: {@link #become} switches the receive handler by state,
 * {@link #stash}/{@link #unstashAll} hold messages aside,
 * {@link #scheduleOnce}/{@link #schedulePeriodic} send timed messages to
 * self, and {@link #supervisionStrategy} decides what a throwing handler
 * does to the actor.
 *
 * @param <M> the message type this actor accepts
 */
public abstract class Actor<M> {
    private final String name;
    private Mailbox<M> mailbox = new FifoMailbox<>();
    private ActorSystemImpl system;
    private final Deque<M> stash = new ArrayDeque<>();
    private final Deque<Consumer<M>> behaviors = new ArrayDeque<>();
    private final List<TimerEntry> timers = new ArrayList<>();
    private final ActorRef<M> ref = new ActorRef<>(this);
    private boolean started;
    private boolean stopped;
    private final List<Actor<?>> children = new ArrayList<>();
    private final List<Actor<?>> pendingChildren = new ArrayList<>();
    private long messagesProcessed;
    private long failures;

    protected Actor(String name) {
        this.name = Validate.requireName("name", name);
    }

    /** The handle other code sends messages through. */
    public final ActorRef<M> ref() {
        return ref;
    }

    public final String getName() {
        return name;
    }

    /** Handles one message. Called on the tick, never concurrently. */
    protected abstract void receive(M message);

    /** Called once when the actor starts (and after a restart). */
    protected void onStart() {
    }

    /** Called when the actor stops (and before a restart). */
    protected void onStop() {
    }

    /**
     * Called once per system tick, before timers fire and mail is
     * processed, whether or not the mailbox has anything in it. Use it
     * for work that must happen even when no message arrives (the
     * supervisor's auto-restart check lives here). Not called while
     * stopped. If it throws, the failure is counted and reported like a
     * throwing handler, but the supervision strategy is not applied and
     * mail processing continues.
     */
    protected void onTick() {
    }

    /** What a throwing handler does. Default {@link SupervisionStrategy#RESUME}. */
    protected SupervisionStrategy supervisionStrategy() {
        return SupervisionStrategy.RESUME;
    }

    // ---- behavior switching ----

    /** Replaces the current receive handler. */
    public final void become(Consumer<M> behavior) {
        Validate.requireNonNull("behavior", behavior,
                "pass the handler to switch to, e.g. become(msg -> ...)");
        behaviors.clear();
        behaviors.push(behavior);
    }

    /** Pushes a handler on top; {@link #unbecome()} returns to the previous. */
    public final void becomeStacked(Consumer<M> behavior) {
        Validate.requireNonNull("behavior", behavior,
                "pass the handler to stack, e.g. becomeStacked(msg -> ...)");
        behaviors.push(behavior);
    }

    public final void unbecome() {
        if (!behaviors.isEmpty()) {
            behaviors.pop();
        }
    }

    // ---- stash ----

    /** Holds the message currently being handled aside for later. */
    public final void stash(M message) {
        Validate.requireNonNull("message", message,
                "stash the message you are handling, e.g. stash(message)");
        stash.addLast(message);
    }

    /** Puts every stashed message back at the front of the mailbox. */
    public final void unstashAll() {
        List<M> held = new ArrayList<>(stash);
        stash.clear();
        List<M> queued = new ArrayList<>();
        while (!mailbox.isEmpty()) queued.add(mailbox.poll());
        mailbox.clear();
        held.forEach(mailbox::offer);
        queued.forEach(mailbox::offer);
    }

    public final int stashedMessages() {
        return stash.size();
    }

    // ---- timers ----

    /** Sends {@code message} to self after {@code delayMs}. */
    public final TimerHandle scheduleOnce(long delayMs, M message) {
        Validate.requireNonNegative("delayMs", delayMs,
                "pass 0 to fire on the next tick or a positive delay in milliseconds");
        Validate.requireNonNull("message", message,
                "pass the message to send yourself, e.g. scheduleOnce(500, new Tick())");
        TimerHandle handle = new TimerHandle();
        timers.add(new TimerEntry(handle, System.currentTimeMillis() + delayMs, 0, message));
        return handle;
    }

    /** Sends {@code message} to self every {@code periodMs} until cancelled. */
    public final TimerHandle schedulePeriodic(long periodMs, M message) {
        Validate.requirePositive("periodMs", periodMs,
                "pass a positive period in milliseconds, e.g. schedulePeriodic(100, new Tick())");
        Validate.requireNonNull("message", message,
                "pass the message to send yourself, e.g. schedulePeriodic(100, new Tick())");
        TimerHandle handle = new TimerHandle();
        timers.add(new TimerEntry(handle, System.currentTimeMillis() + periodMs, periodMs, message));
        return handle;
    }

    // ---- children ----

    /**
     * Spawns a child actor supervised by this one; stopped with the
     * parent. May be called before this actor itself is spawned: the
     * child then starts when the parent is spawned, in the parent's
     * system — never silently in the global {@link Actors} system.
     * Messages told to the child before then queue in its mailbox.
     */
    public final <C> ActorRef<C> spawnChild(Actor<C> child) {
        Validate.requireNonNull("child", child,
                "pass the child actor to spawn, e.g. spawnChild(new IntakeActor())");
        if (!children.contains(child)) {
            children.add(child);
        }
        if (system != null) {
            system.spawn(child);
        } else if (!pendingChildren.contains(child)) {
            pendingChildren.add(child);
        }
        return child.ref();
    }

    /** Stops one child and forgets it, in this actor's own system. */
    protected final void stopChild(Actor<?> child) {
        Validate.requireNonNull("child", child,
                "pass the child actor to stop");
        children.remove(child);
        pendingChildren.remove(child);
        if (system != null) {
            system.stop(child);
        } else {
            child.stop();
        }
    }

    /**
     * Records a dead letter in this actor's own system. If this actor
     * was never spawned there is no system to record it in, so it is
     * only logged.
     */
    protected final void deadLetter(String recipient, Object message, String reason) {
        if (system != null) {
            system.deadLetter(recipient, message, reason);
        } else {
            Logger.warn(LogType.ACTORS, "actors", "dead letter to " + recipient + ": " + reason
                    + " (actor " + name + " was never spawned)");
            Faults.raise(Fault.DEAD_LETTER, "dead letter to " + recipient
                    + ": " + reason + " (actor " + name
                    + " was never spawned)");
        }
    }

    public final List<Actor<?>> children() {
        return new ArrayList<>(children);
    }

    // ---- metrics ----

    public final long messagesProcessed() {
        return messagesProcessed;
    }

    public final long failures() {
        return failures;
    }

    /** Replaces the mailbox (e.g. with a PriorityMailbox). Call before spawn. */
    public final void setMailbox(Mailbox<M> mailbox) {
        this.mailbox = Validate.requireNonNull("mailbox", mailbox,
                "pass a mailbox, e.g. setMailbox(new PriorityMailbox<>(...)) before spawn");
    }

    /**
     * Attaches to a system on spawn. A stopped actor respawns: the
     * stopped flag and any behavior stack are cleared (mailbox, stash
     * and timers were cleared by {@link #stop()}), so {@code onStart}
     * runs again on the next tick. Children spawned before the parent
     * are spawned into this system now.
     */
    void attach(ActorSystemImpl system) {
        boolean wasStopped = stopped;
        this.system = system;
        stopped = false;
        if (wasStopped) {
            behaviors.clear();
        }
        for (Actor<?> child : new ArrayList<>(pendingChildren)) {
            system.spawn(child);
        }
        pendingChildren.clear();
    }

    /**
     * This actor's system. Throws if the actor was never spawned —
     * there is deliberately no fallback to the global {@link Actors}
     * system, which used to silently split an actor (and its children)
     * across two runtimes. Spawn the actor first; {@link #spawnChild}
     * is the one operation allowed before spawn, and it defers.
     */
    ActorSystemImpl system() {
        if (system == null) {
            throw new IllegalStateException(
                    "actor '" + name + "' was never spawned; spawn it before use");
        }
        return system;
    }

    // ---- runtime ----

    void enqueue(M message) {
        if (stopped) {
            deadLetter(name, message, "actor stopped");
            return;
        }
        mailbox.offer(message);
    }

    /** Processes up to {@code budget} queued messages. Returns how many ran. */
    int process(int budget) {
        if (stopped) {
            return 0;
        }
        if (!started) {
            started = true;
            try {
                onStart();
            } catch (RuntimeException failure) {
                failures++;
                Logger.error(LogType.ACTORS, "actors", name + " onStart threw: " + failure);
                throw failure;
            }
            Logger.info(LogType.ACTORS, "actors", name + " started");
        }
        try {
            onTick();
        } catch (RuntimeException failure) {
            failures++;
            system().reportFailure(name, null, failure);
        }
        if (stopped) {
            return 0;
        }
        fireTimers();
        int ran = 0;
        while (ran < budget && !mailbox.isEmpty() && !stopped) {
            M message = mailbox.poll();
            try {
                if (behaviors.isEmpty()) {
                    receive(message);
                } else {
                    behaviors.peek().accept(message);
                }
            } catch (RuntimeException failure) {
                failures++;
                system().reportFailure(name, message, failure);
                if (!supervise()) {
                    break;
                }
            }
            messagesProcessed++;
            ran++;
        }
        return ran;
    }

    /** Applies the supervision strategy. False if processing should stop. */
    private boolean supervise() {
        Logger.warn(LogType.ACTORS, "actors", name + " supervision: " + supervisionStrategy());
        switch (supervisionStrategy()) {
            case RESUME:
                return true;
            case RESTART:
                mailbox.clear();
                stash.clear();
                behaviors.clear();
                onStop();
                onStart();
                return false;
            case STOP:
            default:
                stop();
                return false;
        }
    }

    private void fireTimers() {
        long now = System.currentTimeMillis();
        for (TimerEntry timer : new ArrayList<>(timers)) {
            if (timer.handle.isCancelled()) {
                timers.remove(timer);
            } else if (now >= timer.fireAtMs) {
                @SuppressWarnings("unchecked")
                M message = (M) timer.message;
                mailbox.offer(message);
                if (timer.periodMs > 0) {
                    timer.fireAtMs = now + timer.periodMs;
                } else {
                    timers.remove(timer);
                }
            }
        }
    }

    void stop() {
        boolean wasStopped = stopped;
        stopped = true;
        for (Actor<?> child : new ArrayList<>(children)) {
            if (system != null) {
                system.stop(child);
            } else {
                child.stop();
            }
        }
        children.clear();
        pendingChildren.clear();
        while (!mailbox.isEmpty()) {
            M message = mailbox.poll();
            deadLetter(name, message, "actor stopped with mail pending");
        }
        mailbox.clear();
        stash.clear();
        timers.clear();
        if (started) {
            started = false;
            try {
                onStop();
            } catch (RuntimeException failure) {
                failures++;
                Logger.error(LogType.ACTORS, "actors", name + " onStop threw: " + failure);
                throw failure;
            }
        }
        if (!wasStopped) {
            Logger.info(LogType.ACTORS, "actors", name + " stopped");
        }
    }

    public final boolean isStopped() {
        return stopped;
    }

    public final int pendingMessages() {
        return mailbox.size();
    }

    /**
     * A read-only snapshot of this actor right now: mailbox depth, stash,
     * processed/failure counts, supervision strategy, behavior depth,
     * timers, and children. Message contents are not included, only
     * counts. Never ticks or messages the actor, so it is safe to call
     * from a dashboard thread. Supervisors override this to add their
     * supervised children and restart count.
     */
    public ActorSnapshot snapshot() {
        return snapshot(false, java.util.Collections.<String>emptyList(), -1, false);
    }

    /** Snapshot builder for subclasses (the supervisor) that add their own fields. */
    protected final ActorSnapshot snapshot(boolean supervisor,
                                           List<String> supervisedChildren,
                                           int restarts, boolean autoRestart) {
        List<String> childNames = new ArrayList<>();
        for (Actor<?> child : children) {
            childNames.add(child.getName());
        }
        String strategy;
        try {
            strategy = supervisionStrategy().name();
        } catch (Throwable t) {
            strategy = "<error: " + t.getClass().getSimpleName() + ">";
        }
        return new ActorSnapshot(name, getClass().getSimpleName(), stopped,
                mailbox.size(), stash.size(), messagesProcessed, failures,
                mailbox.getClass().getSimpleName(), strategy,
                behaviors.size(), timers.size(), childNames,
                supervisor, supervisedChildren, restarts, autoRestart);
    }

    private static final class TimerEntry {
        final TimerHandle handle;
        long fireAtMs;
        final long periodMs;
        final Object message;

        TimerEntry(TimerHandle handle, long fireAtMs, long periodMs, Object message) {
            this.handle = handle;
            this.fireAtMs = fireAtMs;
            this.periodMs = periodMs;
            this.message = message;
        }
    }
}
