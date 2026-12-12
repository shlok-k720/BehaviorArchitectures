package com.rmsftc.actors;

import java.util.ArrayDeque;
import java.util.Queue;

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
 *     public static final class Feed extends ShooterMessage {
 *         void apply(ShooterActor s) { s.feed(); }
 *     }
 * }
 *
 * public class ShooterActor extends Actor&lt;ShooterMessage&gt; {
 *     protected void receive(ShooterMessage message) { message.apply(this); }
 *     void spinUp(double velocity) { ... }
 *     void feed() { ... }
 * }
 *
 * shooter.ref().tell(new ShooterMessage.SpinUp(2800));
 * </pre>
 *
 * @param <M> the message type this actor accepts
 */
public abstract class Actor<M> {
    private final String name;
    private final Queue<M> mailbox = new ArrayDeque<>();
    private final ActorRef<M> ref = new ActorRef<>(this);
    private boolean started;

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

    /** Called once when the actor starts. */
    protected void onStart() {
    }

    /** Called when the actor stops. */
    protected void onStop() {
    }

    void enqueue(M message) {
        mailbox.add(message);
    }

    /** Processes up to {@code budget} queued messages. Returns how many ran. */
    int process(int budget) {
        if (!started) {
            started = true;
            onStart();
        }
        int ran = 0;
        while (ran < budget && !mailbox.isEmpty()) {
            receive(mailbox.poll());
            ran++;
        }
        return ran;
    }

    void stop() {
        mailbox.clear();
        if (started) {
            started = false;
            onStop();
        }
    }

    public final int pendingMessages() {
        return mailbox.size();
    }
}
