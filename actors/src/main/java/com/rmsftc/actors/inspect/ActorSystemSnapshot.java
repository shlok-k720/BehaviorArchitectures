package com.rmsftc.actors.inspect;

import com.rmsftc.actors.core.Actor;
import com.rmsftc.actors.messaging.DeadLetter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The whole actor system at one moment: every registered actor and the
 * dead letters (messages that could not be delivered). Get one with
 * {@code system.snapshot()}
 * ({@link com.rmsftc.actors.core.ActorSystem#snapshot()}). Plain copy:
 * reading it never ticks or messages anything.
 */
public final class ActorSystemSnapshot {

    /** One undeliverable message, as recorded. */
    public static final class DeadLetterSnapshot {
        private final String recipient;
        private final String message;
        private final String reason;
        private final long timestampMs;

        public DeadLetterSnapshot(String recipient, String message,
                                  String reason, long timestampMs) {
            this.recipient = recipient;
            this.message = message;
            this.reason = reason;
            this.timestampMs = timestampMs;
        }

        public static DeadLetterSnapshot of(DeadLetter letter) {
            String message;
            try {
                message = String.valueOf(letter.message);
            } catch (Throwable t) {
                message = "<error: " + t.getClass().getSimpleName() + ">";
            }
            return new DeadLetterSnapshot(letter.recipient, message,
                    letter.reason, letter.timestampMs);
        }

        public String getRecipient() {
            return recipient;
        }

        /** The message as text. */
        public String getMessage() {
            return message;
        }

        public String getReason() {
            return reason;
        }

        public long getTimestampMs() {
            return timestampMs;
        }

        @Override
        public String toString() {
            return "DeadLetter[to=" + recipient + ", message=" + message
                    + ", reason=" + reason + "]";
        }
    }

    private final List<ActorSnapshot> actors;
    private final List<DeadLetterSnapshot> deadLetters;
    private final int messageBudget;

    public ActorSystemSnapshot(List<ActorSnapshot> actors,
                               List<DeadLetterSnapshot> deadLetters,
                               int messageBudget) {
        this.actors = Collections.unmodifiableList(new ArrayList<>(actors));
        this.deadLetters = Collections.unmodifiableList(new ArrayList<>(deadLetters));
        this.messageBudget = messageBudget;
    }

    /** Builds a snapshot from the registered actors and dead letters. */
    public static ActorSystemSnapshot of(List<Actor<?>> registered,
                                         List<DeadLetter> deadLetters,
                                         int messageBudget) {
        List<ActorSnapshot> actors = new ArrayList<>();
        for (Actor<?> actor : new ArrayList<>(registered)) {
            actors.add(actor.snapshot());
        }
        List<DeadLetterSnapshot> letters = new ArrayList<>();
        for (DeadLetter letter : new ArrayList<>(deadLetters)) {
            letters.add(DeadLetterSnapshot.of(letter));
        }
        return new ActorSystemSnapshot(actors, letters, messageBudget);
    }

    /** Every registered actor, in spawn order. */
    public List<ActorSnapshot> getActors() {
        return actors;
    }

    /** Undeliverable messages, oldest first. */
    public List<DeadLetterSnapshot> getDeadLetters() {
        return deadLetters;
    }

    /** Max messages each actor processes per tick, or -1 if unknown. */
    public int getMessageBudget() {
        return messageBudget;
    }

    @Override
    public String toString() {
        return "ActorSystem[actors=" + actors + ", deadLetters=" + deadLetters + "]";
    }
}
