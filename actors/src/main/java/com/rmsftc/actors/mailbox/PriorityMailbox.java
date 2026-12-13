package com.rmsftc.actors.mailbox;

import com.rmsftc.actors.core.Validate;

import java.util.Comparator;
import java.util.PriorityQueue;

/** Mailbox ordered by message priority; equal priority keeps arrival order. */
public final class PriorityMailbox<M> implements IMailbox<M> {
    private final PriorityQueue<Entry<M>> queue;
    private long sequence;

    public PriorityMailbox(Comparator<M> priority) {
        Validate.requireNonNull("priority", priority,
                "pass a comparator ordering messages by priority, "
                        + "e.g. new PriorityMailbox<>(Comparator.comparingInt(m -> m.priority))");
        this.queue = new PriorityQueue<>((a, b) -> {
            int byPriority = priority.compare(b.message, a.message);
            return byPriority != 0 ? byPriority : Long.compare(a.sequence, b.sequence);
        });
    }

    @Override
    public void offer(M message) {
        Validate.requireNonNull("message", message,
                "pass a real message; null messages are not queued");
        queue.add(new Entry<>(message, sequence++));
    }

    @Override
    public M poll() {
        Entry<M> entry = queue.poll();
        return entry == null ? null : entry.message;
    }

    @Override
    public boolean isEmpty() {
        return queue.isEmpty();
    }

    @Override
    public int size() {
        return queue.size();
    }

    @Override
    public void clear() {
        queue.clear();
    }

    private static final class Entry<M> {
        final M message;
        final long sequence;

        Entry(M message, long sequence) {
            this.message = message;
            this.sequence = sequence;
        }
    }
}
