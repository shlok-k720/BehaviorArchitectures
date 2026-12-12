package com.rmsftc.actors.mailbox;

/** A message queue for one actor. Swap implementations for ordering. */
public interface IMailbox<M> {
    void offer(M message);

    /** Next message, or null if empty. */
    M poll();

    boolean isEmpty();

    int size();

    void clear();
}
