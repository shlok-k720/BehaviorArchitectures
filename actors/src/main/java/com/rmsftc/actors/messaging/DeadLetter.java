package com.rmsftc.actors.messaging;

/** A message that could not be delivered, kept for debugging. */
public final class DeadLetter {
    public final String recipient;
    public final Object message;
    public final String reason;
    public final long timestampMs;

    public DeadLetter(String recipient, Object message, String reason) {
        this.recipient = recipient;
        this.message = message;
        this.reason = reason;
        this.timestampMs = System.currentTimeMillis();
    }

    @Override
    public String toString() {
        return "DeadLetter[to=" + recipient + ", message=" + message
                + ", reason=" + reason + "]";
    }
}
