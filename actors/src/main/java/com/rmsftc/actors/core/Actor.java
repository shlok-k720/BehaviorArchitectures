package com.rmsftc.actors.core;

import com.rmsftc.actors.mailbox.FifoMailbox;
import com.rmsftc.actors.mailbox.IMailbox;
import com.rmsftc.actors.messaging.AskHandle;
import com.rmsftc.actors.messaging.DeadLetter;
import com.rmsftc.actors.messaging.TimerHandle;
import com.rmsftc.actors.supervision.SupervisionStrategy;
import java.util.ArrayDeque;
import com.rmsftc.actors.mailbox.FifoMailbox;
import com.rmsftc.actors.mailbox.IMailbox;
import com.rmsftc.actors.messaging.AskHandle;
import com.rmsftc.actors.messaging.DeadLetter;
import com.rmsftc.actors.messaging.TimerHandle;
import com.rmsftc.actors.supervision.SupervisionStrategy;
import java.util.ArrayList;
import com.rmsftc.actors.mailbox.FifoMailbox;
import com.rmsftc.actors.mailbox.IMailbox;
import com.rmsftc.actors.messaging.AskHandle;
import com.rmsftc.actors.messaging.DeadLetter;
import com.rmsftc.actors.messaging.TimerHandle;
import com.rmsftc.actors.supervision.SupervisionStrategy;
import java.util.Deque;
import com.rmsftc.actors.mailbox.FifoMailbox;
import com.rmsftc.actors.mailbox.IMailbox;
import com.rmsftc.actors.messaging.AskHandle;
import com.rmsftc.actors.messaging.DeadLetter;
import com.rmsftc.actors.messaging.TimerHandle;
import com.rmsftc.actors.supervision.SupervisionStrategy;
import java.util.List;
import com.rmsftc.actors.mailbox.FifoMailbox;
import com.rmsftc.actors.mailbox.IMailbox;
import com.rmsftc.actors.messaging.AskHandle;
import com.rmsftc.actors.messaging.DeadLetter;
import com.rmsftc.actors.messaging.TimerHandle;
import com.rmsftc.actors.supervision.SupervisionStrategy;
import java.util.Queue;
import com.rmsftc.actors.mailbox.FifoMailbox;
import com.rmsftc.actors.mailbox.IMailbox;
import com.rmsftc.actors.messaging.AskHandle;
import com.rmsftc.actors.messaging.DeadLetter;
import com.rmsftc.actors.messaging.TimerHandle;
import com.rmsftc.actors.supervision.SupervisionStrategy;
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
    private IMailbox<M> mailbox = new FifoMailbox<>();
    private ActorSystem system;
    private final Deque<M> stash = new ArrayDeque<>();
    private final Deque<Consumer<M>> behaviors = new ArrayDeque<>();
    private final List<TimerEntry> timers = new ArrayList<>();
    private final ActorRef<M> ref = new ActorRef<>(this);
    private boolean started;
    private boolean stopped;
    private final List<Actor<?>> children = new ArrayList<>();
    private long messagesProcessed;
    private long failures;

    protected Actor(String name) {
        this.name = name;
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

    /** What a throwing handler does. Default {@link SupervisionStrategy#RESUME}. */
    protected SupervisionStrategy supervisionStrategy() {
        return SupervisionStrategy.RESUME;
    }

    // ---- behavior switching ----

    /** Replaces the current receive handler. */
    public final void become(Consumer<M> behavior) {
        behaviors.clear();
        behaviors.push(behavior);
    }

    /** Pushes a handler on top; {@link #unbecome()} returns to the previous. */
    public final void becomeStacked(Consumer<M> behavior) {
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
        TimerHandle handle = new TimerHandle();
        timers.add(new TimerEntry(handle, System.currentTimeMillis() + delayMs, 0, message));
        return handle;
    }

    /** Sends {@code message} to self every {@code periodMs} until cancelled. */
    public final TimerHandle schedulePeriodic(long periodMs, M message) {
        TimerHandle handle = new TimerHandle();
        timers.add(new TimerEntry(handle, System.currentTimeMillis() + periodMs, periodMs, message));
        return handle;
    }

    // ---- children ----

    /** Spawns a child actor supervised by this one; stopped with the parent. */
    public final <C> ActorRef<C> spawnChild(Actor<C> child) {
        children.add(child);
        return system().spawn(child);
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
    public final void setMailbox(IMailbox<M> mailbox) {
        this.mailbox = mailbox;
    }

    void attach(ActorSystem system) {
        this.system = system;
    }

    ActorSystem system() {
        if (system == null) {
            system = (ActorSystem) Actors.system();
        }
        return system;
    }

    // ---- runtime ----

    void enqueue(M message) {
        if (stopped) {
            system().deadLetter(name, message, "actor stopped");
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
            onStart();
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
        stopped = true;
        for (Actor<?> child : new ArrayList<>(children)) {
            system().stop(child);
        }
        children.clear();
        while (!mailbox.isEmpty()) {
            M message = mailbox.poll();
            system().deadLetter(name, message, "actor stopped with mail pending");
        }
        mailbox.clear();
        stash.clear();
        timers.clear();
        if (started) {
            started = false;
            onStop();
        }
    }

    public final boolean isStopped() {
        return stopped;
    }

    public final int pendingMessages() {
        return mailbox.size();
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
