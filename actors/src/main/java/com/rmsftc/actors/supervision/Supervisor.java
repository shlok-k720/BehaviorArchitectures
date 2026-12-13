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
 * by {@link #restart(String)} or, when {@link #setAutoRestart(boolean)}
 * is on (the default), automatically: the supervisor checks its
 * children in its per-tick hook, so a stopped child is recreated
 * within one tick even if the supervisor receives no messages.
 * Supervising a name that already has a child stops and replaces the
 * old child instead of leaking it. Telling (or restarting) an unknown
 * child name sends the message to dead letters. The supervisor is
 * itself an actor: stopping it stops every child. Children may be
 * supervised before the supervisor itself is spawned; they start when
 * it is spawned, in its system.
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

    /**
     * Adds a supervised child, created now and recreated on restart.
     * If the name already has a child, the old child is stopped (in
     * this supervisor's system) and replaced — it is not leaked.
     */
    public Supervisor<M> supervise(String childName, Supplier<? extends Actor<M>> factory) {
        Actor<M> old = childrenByName.remove(childName);
        if (old != null) {
            stopChild(old);
        }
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

    /** Routes a message to one child. Unknown names go to dead letters. */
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

    /**
     * When on (default), stopped children are recreated automatically:
     * checked every tick in the supervisor's tick hook, so no message
     * to the supervisor is needed to trigger it.
     */
    public void setAutoRestart(boolean autoRestart) {
        this.autoRestart = autoRestart;
    }

    public int restarts() {
        return restarts;
    }

    @Override
    protected void onTick() {
        if (!autoRestart) {
            return;
        }
        for (Map.Entry<String, Actor<M>> entry
                : new ArrayList<>(childrenByName.entrySet())) {
            if (entry.getValue().isStopped()) {
                restartNow(entry.getKey());
            }
        }
    }

    @Override
    protected void receive(Command<M> command) {
        if (command instanceof Command.Tell) {
            Command.Tell<M> tell = (Command.Tell<M>) command;
            ActorRef<M> target = child(tell.child);
            if (target != null) {
                target.tell(tell.message);
            } else {
                deadLetter(tell.child, tell.message,
                        "unknown child of supervisor '" + getName() + "'");
            }
        } else if (command instanceof Command.Broadcast) {
            M message = ((Command.Broadcast<M>) command).message;
            for (Actor<M> child : childrenByName.values()) {
                child.ref().tell(message);
            }
        } else if (command instanceof Command.Restart) {
            String childName = ((Command.Restart<M>) command).child;
            if (factories.containsKey(childName)) {
                restartNow(childName);
            } else {
                deadLetter(childName, command,
                        "restart of unknown child of supervisor '" + getName() + "'");
            }
        }
    }

    private void restartNow(String childName) {
        if (!factories.containsKey(childName)) {
            return;
        }
        Actor<M> old = childrenByName.remove(childName);
        if (old != null) {
            // Own system, never the global one; also deregisters an
            // already-stopped child so it does not linger in the registry.
            stopChild(old);
        }
        restarts++;
        spawnNamed(childName);
    }
}
