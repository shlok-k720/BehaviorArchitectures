package com.rmsftc.cmd2.requirements;

import com.rmsftc.cmd2.command.Command;
import com.rmsftc.cmd2.frp.Stream;
import com.rmsftc.cmd2.frp.Streams;
import com.rmsftc.cmd2.scheduler.Scheduler;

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
 *     public CommandBase run() { ... addRequirements(this) ... }
 * }
 * </pre>
 */
public abstract class Subsystem extends Token {
    private final String name;
    private Command defaultCommand;

    protected Subsystem(String name) {
        this.name = name;
    }

    @Override
    public final String getName() {
        return name;
    }

    /**
     * Sets the command that runs whenever nothing else requires this
     * subsystem. Setting it registers the subsystem with the scheduler,
     * so the default starts on its own — do not also schedule it.
     * The default command must require this subsystem.
     */
    public void setDefaultCommand(Command command) {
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
        setDefaultCommand(stream.requiring(this));
    }

    /**
     * Builds a stream command that requires this subsystem. FRP is the
     * main way to make commands in cmd2; subsystems expose stream
     * factories and the stream is scheduled directly.
     */
    protected <T> Stream<T> stream(Supplier<T> supplier) {
        return Streams.source(supplier).requiring(this);
    }
}
