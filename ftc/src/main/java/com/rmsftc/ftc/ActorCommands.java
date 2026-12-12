package com.rmsftc.ftc;

import com.rmsftc.actors.core.ActorRef;
import com.rmsftc.actors.core.Actors;
import com.rmsftc.cmd2.command.Commands;
import com.rmsftc.cmd2.frp.Stream;

/** Bridges the actors module into cmd2 stream commands. */
public final class ActorCommands {
    private ActorCommands() {
    }

    /** A stream that ticks every actor mailbox each loop. Schedule once. */
    public static Stream<Boolean> tickActors() {
        return Commands.run(Actors::tick);
    }

    /** Sends one message, then finishes. */
    public static <M> Stream<Boolean> tell(ActorRef<M> ref, M message) {
        return Commands.runOnce(() -> ref.tell(message));
    }
}
