package com.rmsftc.actors.supervision;

import com.rmsftc.actors.behavior.Behavior;
import com.rmsftc.actors.behavior.FunctionalActor;
import com.rmsftc.actors.core.Actor;
import com.rmsftc.actors.core.ActorRef;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A supervisor: an actor that owns other actors, routes messages to
 * them, and brings them back when they fail.
 *
 * <pre>
 * Supervisor&lt;RobotMessage&gt; robot = Supervisor.create("robot");
 * robot.supervise("shooter", () -&gt; FunctionalActor.of("shooter", b -&gt; b
 *         .on(SpinUp.class, (ctx, msg) -&gt; motor.setVelocity(msg.velocity))));
 * robot.supervise("intake", () -&gt; FunctionalActor.of("intake", b -&gt; b
 *         .on(Run.class, (ctx, msg) -&gt; intake.setPower(msg.power))));
 *
 * robot.tell("shooter", new SpinUp(2800));  // route to one child
 * robot.broadcast(new StopAll());           // route to every child
 * </pre>
 *
 * Children are created from factories, so a child that stops (its
 * supervision strategy said STOP, or it was stopped) is recreated fresh
 * by {@link #restart(String)} or automatically on the next tick when
 * {@link #setAutoRestart(boolean)} is on. The supervisor is itself an
 * actor: stopping it stops every child.
 */
public final class Supervisor<M> extends Actor<Supervisor.Command<M>> {

    /** Messages a supervisor itself accepts. */
    public abstract static class Command<M> {
        private Command() {
        }

        /** Route {@code message} to the named child. */
        public static final class Tell<M> extends Command<M> {
            public final String child;
            public final M message;

            public Tell(String child, M message) {
                this.child = child;
                this.message = message;
            }
        }

        /** Route {@code message} to every child. */
        public static final class Broadcast<M> extends Command<M> {
            public final M message;

            public Broadcast(M message) {
                this.message = message;
            }
        }

        /** Recreate the named child from its factory. */
        public static final class Restart<M> extends Command<M> {
            public final String child;

            public Restart(String child) {
                this.child = child;
            }
        }
    }

    private final Map<String, Supplier<? extends Actor<M>>> factories = new LinkedHashMap<>();
    private final Map<String, Actor<M>> childrenByName = new LinkedHashMap<>();
    private boolean autoRestart = true;
    private int restarts;

    private Supervisor(String name) {
        super(name);
    }

    public static <M> Supervisor<M> create(String name) {
        return new Supervisor<>(name);
    }

    /** Adds a supervised child, created now and recreated on restart. */
    public Supervisor<M> supervise(String childName, Supplier<? extends Actor<M>> factory) {
        factories.put(childName, factory);
        spawnNamed(childName);
        return this;
    }

    /** Adds a supervised child defined by a behavior table. */
    public Supervisor<M> supervise(String childName, Consumer<Behavior<M>> behavior) {
        return supervise(childName, () -> FunctionalActor.of(childName, behavior));
    }

    private void spawnNamed(String childName) {
        Actor<M> child = factories.get(childName).get();
        childrenByName.put(childName, child);
        spawnChild(child);
    }

    /** The named child's ref, or null if there is no such child. */
    public ActorRef<M> child(String childName) {
        Actor<M> child = childrenByName.get(childName);
        return child == null ? null : child.ref();
    }

    public List<String> childNames() {
        return new ArrayList<>(childrenByName.keySet());
    }

    /** Routes a message to one child. Unknown names go to dead letters via the child check. */
    public void tell(String childName, M message) {
        ref().tell(new Command.Tell<>(childName, message));
    }

    /** Routes a message to every child. */
    public void broadcast(M message) {
        ref().tell(new Command.Broadcast<>(message));
    }

    /** Recreates the named child fresh from its factory. */
    public void restart(String childName) {
        ref().tell(new Command.Restart<>(childName));
    }

    /** When on (default), stopped children are recreated on the next tick. */
    public void setAutoRestart(boolean autoRestart) {
        this.autoRestart = autoRestart;
    }

    public int restarts() {
        return restarts;
    }

    @Override
    protected void receive(Command<M> command) {
        if (command instanceof Command.Tell) {
            Command.Tell<M> tell = (Command.Tell<M>) command;
            ActorRef<M> target = child(tell.child);
            if (target != null) {
                target.tell(tell.message);
            }
        } else if (command instanceof Command.Broadcast) {
            M message = ((Command.Broadcast<M>) command).message;
            for (Actor<M> child : childrenByName.values()) {
                child.ref().tell(message);
            }
        } else if (command instanceof Command.Restart) {
            restartNow(((Command.Restart<M>) command).child);
        }
        if (autoRestart) {
            for (Map.Entry<String, Actor<M>> entry : new ArrayList<>(childrenByName.entrySet())) {
                if (entry.getValue().isStopped()) {
                    restartNow(entry.getKey());
                }
            }
        }
    }

    private void restartNow(String childName) {
        if (!factories.containsKey(childName)) {
            return;
        }
        Actor<M> old = childrenByName.get(childName);
        if (old != null && !old.isStopped()) {
            com.rmsftc.actors.core.Actors.stop(old);
        }
        restarts++;
        spawnNamed(childName);
    }
}
