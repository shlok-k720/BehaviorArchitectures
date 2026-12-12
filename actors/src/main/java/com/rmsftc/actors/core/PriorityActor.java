package com.rmsftc.actors.core;

import com.rmsftc.actors.mailbox.PriorityMailbox;

import java.util.Comparator;

/**
 * An actor whose mailbox is ordered by message priority instead of FIFO.
 * Higher priority runs first; equal priority keeps arrival order.
 */
public abstract class PriorityActor<M> extends Actor<M> {
    protected PriorityActor(String name, Comparator<M> priority) {
        super(name);
        setMailbox(new PriorityMailbox<>(priority));
    }
}
