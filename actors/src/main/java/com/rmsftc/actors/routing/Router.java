package com.rmsftc.actors.routing;

import com.rmsftc.actors.core.ActorRef;

import java.util.ArrayList;
import java.util.List;

/**
 * Sends messages to a pool of actors that all accept the same message
 * type: round-robin for load spreading, broadcast for fan-out.
 */
public final class Router<M> {
    private final List<ActorRef<M>> routees = new ArrayList<>();
    private int next;

    public Router<M> add(ActorRef<M> ref) {
        routees.add(ref);
        return this;
    }

    /** Sends to the next actor in rotation. */
    public void tell(M message) {
        if (routees.isEmpty()) return;
        routees.get(next % routees.size()).tell(message);
        next++;
    }

    /** Sends to every actor in the pool. */
    public void broadcast(M message) {
        for (ActorRef<M> ref : routees) {
            ref.tell(message);
        }
    }

    public int size() {
        return routees.size();
    }
}
