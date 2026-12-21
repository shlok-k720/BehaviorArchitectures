# Command Library (`cmd1`)

A Java-first, pure-JVM command-based library for FTC robots, in the shape of
WPILib's commands v2 with ideas from Pedro Pathing's Ivy and WPILib v3. The
library separates reusable command logic from FTC-specific integration so
decision-making code can be tested on the JVM before it runs on a robot. The
`ftc` module owns the OpMode integration; this module knows nothing about
OpModes.

## Install from JitPack

```kotlin
dependencies {
    implementation("com.github.shlok-k720.BehaviorArchitectures:cmd1:<version>")
}
```

Replace `<version>` with a release tag, such as `v0.2.1`, after it has been
built by JitPack.

## Layout

- `com.rmsftc.cmd1.cmd` — the base: the `Command` interface, the
  `CommandImpl` base class most commands subclass, the `Commands`
  factories, and the leaf commands (`Functional`, `Instant`, `Run`,
  `StartEnd`, `Print`, `Wait`, `WaitUntil`).
- `com.rmsftc.cmd1.cmd.groups` — `Sequential`, `Parallel`, `ParallelRace`,
  `ParallelDeadline`.
- `com.rmsftc.cmd1.cmd.selectors` — `Conditional`, `Select`, `Branch`,
  `Match`, `Deferred`.
- `com.rmsftc.cmd1.cmd.decorators` — single-child wrappers: `WrapperCommand`,
  `FinallyDo`, `InterruptBehavior`, `RunsWhenDisabled`, `Named`, `Repeat`.
- `com.rmsftc.cmd1.cmd.forking` — `ProxyCommand`, `ScheduleCommand`.
- `com.rmsftc.cmd1.scheduler` — the `Scheduler` interface, its
  `SchedulerImpl`, and `QueueScheduler`.
- `com.rmsftc.cmd1.trigger` — `Trigger` and `DebounceType`.

## The model

A **command** is a unit of work. The scheduler ticks it once per loop; the
command reports whether it is still running.

```kotlin
// Subclass CommandImpl for a mechanism action. Requirements are untyped tokens
// (Ivy-style): any object, usually a string naming the mechanism, or the
// mechanism itself. No two running commands may hold the same token.
class DriveToTarget(private val drivetrain: Drivetrain) : CommandImpl() {
    init { addRequirements("drivetrain") }
    override fun start() { drivetrain.beginDrive() }
    override fun loop() { drivetrain.update() }
    override fun isRunning(): Boolean = !drivetrain.atTarget()
    override fun end(condition: EndCondition) { drivetrain.stop() }
}
```

Or build one from lambdas with the `Commands` factories:

```kotlin
val score = Commands.sequence(
    Commands.runOnce({ intake.close() }, "intake"),
    Commands.waitUntil { shooter.atSpeed() },
    Commands.runOnce({ shooter.fire() }, "shooter")
)
Scheduler.instance.schedule(score) // Java: Scheduler.getInstance().schedule(score)
```

Lifecycle: `start()` runs once on the first tick, `loop()` runs every tick,
`isRunning()` reports whether work is still running, and `end(condition)`
runs once at the end — with `NATURALLY` for a normal finish and `INTERRUPTED` for a cancel
or a lost requirement conflict. Cancelling a command that never started does
nothing (its `end()` never runs).

## The scheduler

Use the shared default scheduler through `Scheduler.getInstance()` (Java)
or `Scheduler.instance` (Kotlin) — both are the same object. Nothing in
this library ticks it for you: the OpMode loop must call
`Scheduler.getInstance().execute()` (Kotlin: `Scheduler.instance.execute()`)
once per loop, ticking that same instance, and `stop()` calls
`cancelAll()` on it. Commands scheduled on the default instance (including
through `command.schedule()`, triggers, and proxies) never run if the
OpMode ticks a different scheduler instead. Each tick polls triggers,
ticks every scheduled command, then promotes queued commands. For tests,
make your own `SchedulerImpl()` so they do not share the default's state.

Commands cancelled or suspended earlier in a tick are skipped, even if
they were in that tick's snapshot. `QueueScheduler` also supports a
command cancelling itself without removing the next queued command;
cancelling a command the scheduler does not own is a no-op.

Requirements are enforced: no two running commands may hold the same token.
Conflicts are decided by integer `priority` first (higher interrupts lower;
lower is blocked), and at equal priority by the *running* command's
`InterruptionBehavior` (`CANCEL_SELF` ends it, `CANCEL_INCOMING` rejects the
newcomer). Scheduling returns a typed `ScheduleResult`, so a dropped schedule
is visible instead of silent. A command whose `blockedBehavior` is `QUEUE`
is parked and retried every tick.

## Blackboard and logging

Commands share data through a `Blackboard` (from FTCUtils), the same one
behavior-tree nodes and fsm cases use. Each scheduler owns one — pass it
in (`new SchedulerImpl(clock, active, board)`, or `new QueueScheduler(board)`)
or let the scheduler make its own — and attaches it to every command it
schedules, including the children of groups, selectors, and decorators.
Commands reach it with `blackboard()`:

```kotlin
class ScoreCommand : CommandImpl() {
    override fun loop() {
        if (blackboard().getIfPresent("mode", String::class.java) == "score") {
            // ...
        }
    }
    // start(), isRunning(), end() as usual
}
```

A command that is never scheduled keeps its own private board.

The schedulers log every lifecycle event through `Logger` (also from
FTCUtils): `CMD_SCHEDULED` when a command starts running, `CMD_FINISHED`
when it ends naturally, `CMD_CANCELLED` when it is cancelled, and
`CMD_INTERRUPTED` when a higher-priority command ends it. Logging is a
no-op until a `LogSystem` is attached — see FTCUtils or
`ArchitecturalOpMode.enableLogging(telemetry)` in `ftc`.

## Groups and decorators

- **Groups:** `SequentialCommandGroup` (one at a time, same-tick advance),
  `ParallelCommandGroup` (ends when the last ends; children may not share a
  requirement token), `ParallelRaceGroup` (ends when the first ends; losers are
  interrupted), `ParallelDeadlineGroup` (ends when the deadline ends).
  `Commands.sequence / parallel / race / deadline` build them.
- **Selectors:** `either` / `select` (key) / `branch` (first true of N) /
  `match` (enum switch) choose a child once, at start; `defer` builds its
  command lazily (requirements must be declared up front).
- **Decorators** (on `CommandImpl`): `andThen`, `beforeStarting`, `alongWith`,
  `raceWith`, `deadlineWith` / `withDeadline`, `withTimeout`, `until`,
  `onlyWhile`, `onlyIf` / `unless`, `repeatedly`, `asProxy`, `finallyDo`,
  `handleInterrupt`, `withInterruptBehavior`, `ignoringDisable`, `withName`.
  A command that has been composed into a group or decorator is consumed —
  scheduling it directly or reusing it throws.
- **Forking:** `ProxyCommand` schedules another command and ends when it
  ends; `ScheduleCommand` fires and forgets.
- **Triggers:** `Trigger(BooleanSupplier)` bindings — `onTrue`, `onFalse`,
  `whileTrue`, `whileFalse`, `toggleOnTrue`, `onChange`, `ifTrue`, `and` /
  `or` / `negate`, `debounce(millis, RISING/FALLING/BOTH)`. Gamepad bindings
  belong in the `ftc` module, not here.

## Tests

```bash
./gradlew :cmd1:test
./gradlew :cmd1:test --tests com.rmsftc.cmd1.UnitTestAll
```
