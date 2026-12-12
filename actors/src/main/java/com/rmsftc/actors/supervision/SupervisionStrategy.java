package com.rmsftc.actors.supervision;

/** What happens when an actor's {@code receive} throws. */
public enum SupervisionStrategy {
    /** Drop the failing message, keep the actor and its state. */
    RESUME,
    /** Stop and start the actor fresh; mailbox is cleared. */
    RESTART,
    /** Stop the actor permanently; later messages go to dead letters. */
    STOP
}
