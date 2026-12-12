package com.rmsftc.actors.core;

import java.util.Comparator;
import java.util.PriorityQueue;
import java.util.Queue;

/**
 * An actor whose mailbox is ordered by message priority instead of FIFO.
 * Higher priority runs first; equal priority keeps arrival order.
 */
public abstract class PriorityActor<M> extends Actor<M> {
    private final Queue<Entry<M>> priorityMailbox;
    private long sequence;

    protected PriorityActor(String name, Comparator<M> priority) {
        super(name);
        this.priorityMailbox = new PriorityQueue<>((a, b) -> {
            int byPriority = priority.compare(b.message, a.message);
            return byPriority != 0 ? byPriority : Long.compare(a.sequence, b.sequence);
        });
    }

    /** Priority of a message; higher runs sooner. Default: all equal (FIFO). */
    protected int priorityOf(M message) {
        return 0;
    }

    @Override
    void enqueue(M message) {
        priorityMailbox.add(new Entry<>(message, sequence++));
    }

    @Override
    int process(int budget) {
        int moved = 0;
        while (!priorityMailbox.isEmpty() && moved < budget) {
            super.enqueue(priorityMailbox.poll().message);
            moved++;
        }
        return super.process(budget);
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
