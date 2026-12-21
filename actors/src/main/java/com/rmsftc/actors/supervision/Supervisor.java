package com.rmsftc.actors.supervision;

import com.rmsftc.utils.logger.Logger;
import com.rmsftc.actors.logging.LogType;
import com.rmsftc.actors.behavior.Behavior;
import com.rmsftc.actors.behavior.FunctionalActor;
import com.rmsftc.actors.core.Actor;
import com.rmsftc.actors.core.ActorRef;
import com.rmsftc.actors.core.Validate;
import com.rmsftc.actors.inspect.ActorSnapshot;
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
                this.child = Validate.requireName("child", child);
                this.message = Validate.requireNonNull("message", message,
                        "pass the message to route to '" + child + "'; null messages are not delivered");
            }
        }

        /** Route {@code message} to every child. */
        public static final class Broadcast<M> extends Command<M> {
            public final M message;

            public Broadcast(M message) {
                this.message = Validate.requireNonNull("message", message,
                        "pass the message to broadcast; null messages are not delivered");
            }
        }

        /** Recreate the named child from its factory. */
        public static final class Restart<M> extends Command<M> {
            public final String child;

            public Restart(String child) {
                this.child = Validate.requireName("child", child);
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
        Validate.requireName("childName", childName);
        Validate.requireNonNull("factory", factory,
                "pass a factory that creates the child, e.g. supervise(\"shooter\", ShooterActor::new)");
        Actor<M> old = childrenByName.remove(childName);
        if (old != null) {
            Logger.warn(LogType.ACTORS, "actors", "supervisor '" + getName() + "' replacing"
                    + " child '" + childName + "'");
            stopChild(old);
        }
        factories.put(childName, factory);
        spawnNamed(childName);
        return this;
    }

    /** Adds a supervised child defined by a behavior table. */
    public Supervisor<M> supervise(String childName, Consumer<Behavior<M>> behavior) {
        Validate.requireName("childName", childName);
        Validate.requireNonNull("behavior", behavior,
                "pass a behavior table for the child, e.g. supervise(\"shooter\", b -> b.on(...))");
        return supervise(childName, () -> FunctionalActor.of(childName, behavior));
    }

    /**
     * Removes a child and stops it, forgetting its factory so it is
     * not restarted. Returns true if a child by that name existed;
     * removing an unknown name is a no-op returning false.
     */
    public boolean unsupervise(String childName) {
        Validate.requireName("childName", childName);
        factories.remove(childName);
        Actor<M> old = childrenByName.remove(childName);
        if (old == null) {
            return false;
        }
        stopChild(old);
        return true;
    }

    private void spawnNamed(String childName) {
        Actor<M> child = Validate.requireNonNull(
                "factory result for child '" + childName + "'",
                factories.get(childName).get(),
                "the factory must return a new child actor, e.g. supervise(\"" + childName + "\", ShooterActor::new)");
        childrenByName.put(childName, child);
        spawnChild(child);
    }

    /** The named child's ref, or null if there is no such child. */
    public ActorRef<M> child(String childName) {
        Validate.requireName("childName", childName);
        Actor<M> child = childrenByName.get(childName);
        return child == null ? null : child.ref();
    }

    /**
     * The named child's ref, throwing if there is no such child. The
     * error names the missing child and lists the known children, so
     * a typo fails here instead of as a silent dead letter:
     *
     * <pre>
     * ActorRef&lt;RobotMessage&gt; shooter = robot.requireChild("shooter");
     * </pre>
     */
    public ActorRef<M> requireChild(String childName) {
        Validate.requireName("childName", childName);
        ActorRef<M> ref = child(childName);
        if (ref == null) {
            throw new IllegalArgumentException(
                    "supervisor '" + getName() + "' has no child named \"" + childName
                            + "\"; known children: " + childNames()
                            + " — check the spelling or supervise it first");
        }
        return ref;
    }

    public List<String> childNames() {
        return new ArrayList<>(childrenByName.keySet());
    }

    /** Routes a message to one child. Unknown names go to dead letters. */
    public void tell(String childName, M message) {
        Validate.requireName("childName", childName);
        Validate.requireNonNull("message", message,
                "pass the message to route to '" + childName + "'; null messages are not delivered");
        ref().tell(new Command.Tell<>(childName, message));
    }

    /** Routes a message to every child. */
    public void broadcast(M message) {
        Validate.requireNonNull("message", message,
                "pass the message to broadcast; null messages are not delivered");
        ref().tell(new Command.Broadcast<>(message));
    }

    /** Recreates the named child fresh from its factory. */
    public void restart(String childName) {
        Validate.requireName("childName", childName);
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

    /** Whether stopped children are recreated automatically (default on). */
    public boolean isAutoRestart() {
        return autoRestart;
    }

    @Override
    public ActorSnapshot snapshot() {
        return snapshot(true, childNames(), restarts, autoRestart);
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
        Logger.warn(LogType.ACTORS, "actors", "supervisor '" + getName() + "' restarting"
                + " child '" + childName + "' (restart " + restarts + ")");
        spawnNamed(childName);
    }
}
