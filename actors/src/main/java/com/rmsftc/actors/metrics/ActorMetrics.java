package com.rmsftc.actors.metrics;

import com.rmsftc.actors.core.Actor;
import com.rmsftc.actors.core.Actors;

import java.util.LinkedHashMap;
import java.util.Map;

/** Snapshot of every registered actor, for telemetry/logging. */
public final class ActorMetrics {
    private ActorMetrics() {
    }

    /** One line per actor: name, mailbox depth, processed, failures. */
    public static Map<String, String> snapshot() {
        Map<String, String> lines = new LinkedHashMap<>();
        for (Actor<?> actor : Actors.registered()) {
            lines.put(actor.getName(),
                    "pending=" + actor.pendingMessages()
                            + " stashed=" + actor.stashedMessages()
                            + " processed=" + actor.messagesProcessed()
                            + " failures=" + actor.failures()
                            + (actor.isStopped() ? " STOPPED" : ""));
        }
        return lines;
    }
}
