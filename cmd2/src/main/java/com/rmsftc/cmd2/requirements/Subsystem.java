package com.rmsftc.cmd2.requirements;

import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.scheduler.Scheduler;
import com.rmsftc.cmd2.validation.Validate;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * A named mechanism on the robot (intake, shooter, drivetrain). A
 * subsystem is a {@link Token}, so commands require it the same way they
 * require any token — but it is a real object you can hang mechanism
 * logic and command factories on:
 *
 * <pre>
 * public class Intake extends Subsystem {
 *     public Intake() { super("intake"); }
 *
 *     // run(...) is inherited: the command automatically requires
 *     // this subsystem, so you cannot forget addRequirements(this).
 *     public Stream&lt;Boolean&gt; intake() {
 *         return run(this::spinRollers);
 *     }
 *
 *     public Stream&lt;Boolean&gt; eject() {
 *         return runOnce(this::reverseRollers);
 *     }
 * }
 * </pre>
 *
 * In Kotlin the same factories take trailing lambdas:
 * {@code fun intake() = run { spinRollers() }}.
 */
public abstract class Subsystem extends Token {
    private final String name;
    private Command defaultCommand;

    protected Subsystem(String name) {
        this.name = Validate.name(name, "Subsystem name");
    }

    @Override
    public final String getName() {
        return name;
    }

    /**
     * Sets the command that runs whenever nothing else requires this
     * subsystem. Setting it registers the subsystem with the scheduler,
     * so the default starts on its own — do not also schedule it.
     * The default command must require this subsystem (the factories
     * below already do); that is checked here, eagerly.
     */
    public void setDefaultCommand(Command command) {
        Validate.notNull(command, "setDefaultCommand command");
        if (!command.getRequirements().contains(this)) {
            throw new IllegalArgumentException(
                    "setDefaultCommand: '" + command.getName()
                            + "' does not require subsystem '" + name
                            + "'; build it with this subsystem's run { } /"
                            + " runOnce { } factories, or add .requiring(this)"
                            + " before setting it as the default");
        }
        this.defaultCommand = command;
        // Register so the default starts on its own next tick — no need
        // to also schedule it by hand.
        Scheduler.getInstance().registerSubsystem(this);
    }

    public Command getDefaultCommand() {
        return defaultCommand;
    }

    /** Called by the scheduler every tick once this subsystem is known. */
    public void periodic() {
    }

    /**
     * Sets a stream as this subsystem's default command. The stream is
     * made to require this subsystem; see {@link #setDefaultCommand}.
     */
    public void setDefaultStream(Stream<?> stream) {
        Validate.notNull(stream, "setDefaultStream stream");
        setDefaultCommand(stream.requiring(this));
    }

    // ---- factories: every command built here requires this subsystem --

    /**
     * Builds a stream command that requires this subsystem. FRP is the
     * main way to make commands in cmd2; subsystems expose stream
     * factories and the stream is scheduled directly.
     */
    protected <T> Stream<T> stream(Supplier<T> supplier) {
        Validate.notNull(supplier, "Subsystem.stream supplier");
        return Streams.source(supplier).requiring(this);
    }

    /** Runs {@code action} every tick until interrupted. Requires this subsystem. */
    protected Stream<Boolean> run(Runnable action) {
        return Streams.run(action, this);
    }

    /** Runs {@code action} once, then finishes. Requires this subsystem. */
    protected Stream<Boolean> runOnce(Runnable action) {
        return Streams.runOnce(action, this);
    }

    /** Runs {@code start} once, idles until interrupted, runs {@code end} on stop. */
    protected Stream<Boolean> startEnd(Runnable start, Runnable end) {
        return Streams.startEnd(start, end, this);
    }

    /** Runs {@code action} every tick; {@code end} runs when it stops. */
    protected Stream<Boolean> runEnd(Runnable action, Runnable end) {
        return Streams.runEnd(action, end, this);
    }

    /** Runs {@code action} every tick until {@code done} is true, then finishes. */
    protected Stream<Boolean> runUntil(Runnable action, BooleanSupplier done) {
        return Streams.runUntil(action, done, this);
    }

    /** Runs {@code action} every tick for {@code millis} ms, then finishes. */
    protected Stream<Boolean> runFor(Runnable action, long millis) {
        return Streams.runFor(action, millis, this);
    }

    /** Seconds form of {@link #runFor(Runnable, long)}. */
    protected Stream<Boolean> runForSeconds(Runnable action, double seconds) {
        return Streams.runForSeconds(action, seconds, this);
    }

    /** Does nothing and never finishes, holding this subsystem. */
    protected Stream<Boolean> idle() {
        return Streams.idle(this);
    }

    /**
     * Builds the real command at initialize time (see
     * {@link Streams#defer}); the wrapper requires this subsystem even
     * though the built command's own requirements are unknown up front.
     */
    protected Stream<Boolean> defer(Supplier<Command> supplier) {
        return Streams.defer(supplier).requiring(this);
    }
}
