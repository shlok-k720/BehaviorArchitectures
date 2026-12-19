package com.rmsftc.actors.routing;

import com.rmsftc.utils.logger.Logger;
import com.rmsftc.actors.logging.LogType;
import com.rmsftc.actors.core.ActorRef;
import com.rmsftc.actors.core.Validate;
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
        Validate.requireNonNull("ref", ref,
                "pass a routee ref returned by spawn, e.g. router.add(shooterRef)");
        routees.add(ref);
        return this;
    }

    /** Sends to the next actor in rotation. */
    public void tell(M message) {
        Validate.requireNonNull("message", message,
                "pass the message to route; null messages are not delivered");
        if (routees.isEmpty()) {
            Logger.warn(LogType.ACTORS, "actors", "router has no routees; message dropped: "
                    + message);
            return;
        }
        routees.get(next % routees.size()).tell(message);
        next++;
    }

    /** Sends to every actor in the pool. */
    public void broadcast(M message) {
        Validate.requireNonNull("message", message,
                "pass the message to broadcast; null messages are not delivered");
        if (routees.isEmpty()) {
            Logger.warn(LogType.ACTORS, "actors", "router has no routees; broadcast dropped: "
                    + message);
            return;
        }
        for (ActorRef<M> ref : routees) {
            ref.tell(message);
        }
    }

    public int size() {
        return routees.size();
    }
}
