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

    protected Subsystem(String name) {
        this.name = name;
    }

    @Override
    public final String getName() {
        return name;
    }
}
