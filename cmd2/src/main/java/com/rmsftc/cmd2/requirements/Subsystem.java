package com.rmsftc.cmd2.requirements;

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
    private com.rmsftc.cmd2.command.Command defaultCommand;

    protected Subsystem(String name) {
        this.name = name;
    }

    @Override
    public final String getName() {
        return name;
    }

    /**
     * Sets the command that runs whenever nothing else requires this
     * subsystem. The scheduler discovers subsystems automatically from
     * scheduled commands' requirements — no registration call needed.
     * The default command must require this subsystem.
     */
    public void setDefaultCommand(com.rmsftc.cmd2.command.Command command) {
        this.defaultCommand = command;
    }

    public com.rmsftc.cmd2.command.Command getDefaultCommand() {
        return defaultCommand;
    }

    /** Called by the scheduler every tick once this subsystem is known. */
    public void periodic() {
    }

    /**
     * Builds a stream command that requires this subsystem. FRP is the
     * main way to make commands in cmd2; subsystems expose stream
     * factories and the stream is scheduled directly.
     */
    /** Sets a stream as this subsystem's default command. */
    public void setDefaultStream(com.rmsftc.cmd2.frp.Stream<?> stream) {
        setDefaultCommand(stream.requiring(this));
    }

    protected <T> com.rmsftc.cmd2.frp.Stream<T> stream(
            java.util.function.Supplier<T> supplier) {
        return com.rmsftc.cmd2.frp.Streams.source(supplier).requiring(this);
    }
}
