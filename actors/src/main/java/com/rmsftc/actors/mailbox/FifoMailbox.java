package com.rmsftc.actors.mailbox;

import java.util.ArrayDeque;
import java.util.Queue;

/** First-in-first-out mailbox. The default. */
public final class FifoMailbox<M> implements IMailbox<M> {
    private final Queue<M> queue = new ArrayDeque<>();

    @Override
    public void offer(M message) {
        queue.add(message);
    }

    @Override
    public M poll() {
        return queue.poll();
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
}
