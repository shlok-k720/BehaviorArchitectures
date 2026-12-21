# FTC integration (`ftc`)

The Android/FTC-facing module: it brings in all seven architecture
modules and FTCUtils, and compiles against the FTC SDK. This is the
module robot code depends on.

## Install from JitPack

```kotlin
dependencies {
    implementation("com.github.shlok-k720.BehaviorArchitectures:ftc:<version>")
}
```

Replace `<version>` with a release tag, such as `v0.2.1`, after it has been
built by JitPack. The `ftc` artifact brings in the other modules.

## ArchitecturalOpMode

A `LinearOpMode` base class that runs everything — behavior trees,
state machines, cmd1 commands, cmd2 streams, GOAP agents. Extend it,
set up hardware in `onInit()`, and build the architectures in `build()`
by calling the delegate methods on the OpMode directly (there is no
manager to hold):

```java
@Autonomous
public class MyAuto extends ArchitecturalOpMode {
    @Override
    protected void build() {
        enableLogging(telemetry);
        tree(b -> b.action("score", () -> NodeStatus.SUCCESS));
        stateMachine(b -> b
                .instant("go", () -> intake.start())
                .waitMs("wait", 500)
                .initial("go"));
        commands(b -> b
                .runOnce(() -> intake.start(), "intake")
                .waitMs(500)
                .runOnce(() -> shooter.fire(), "shooter"));
        gamepad1Triggers().getA()
                .onTrue(Commands.runOnce(() -> intake.start(), "intake"));
    }
}
```

Every utility is a direct method: `tree` / `stateMachine` / `commands`
build and manage; `schedule` / `cancel` / `cancelAllCommands` run cmd1
commands on the shared scheduler (`Scheduler.getInstance()` — the same
one `Command.schedule()` routes to, ticked for you each loop);
`scheduleStream` / `cancelStream` do the same for cmd2 streams on the
cmd2 scheduler's `getInstance()`; `agent` / `removeAgent` / `agents`
register GOAP agents; `blackboard()` / `scheduler()` / `trees()` /
`machines()` expose the shared state; `startAll` / `tickAll` /
`tickTrees` / `updateMachines` / `executeScheduler` / `invalidateAll` /
`resetAll` / `resetAndInitialize` drive the lifecycle;
`gamepadTriggers(gamepad)` / `gamepadStreamTriggers(gamepad)` (plus the
`gamepad1Triggers()` / `gamepad2Triggers()` and stream twins) bind
buttons; and the logging/dashboard/daemon/loop-stats methods
(`enableLogging`, `wireLogging`, `wireFaults`, `telemetryLogger`,
`enableFileLogging`, `installCrashCapture`, `enableDashboard` /
`stopDashboard`, `enableDaemons` / `stopDaemons`, `lastLoopTimeMs`,
...) are all there too.

- One shared `Blackboard`: trees, machines, and scheduled commands all
  read and write the same board (it is the shared scheduler's board).
- One shared cmd1 `Scheduler` (`Scheduler.getInstance()`) and the
  shared cmd2 stream scheduler: commands/streams scheduled here get
  ticked by the loop. Do not tick either scheduler (or actors/dataflow)
  yourself as well, or everything advances twice per loop.
- Trees start themselves on their first tick; machines are started by
  the base class after `onStart()`. Commands built with `commands(...)`
  in `build()` are scheduled immediately and start on the first loop
  tick.
- `telemetryLogger(telemetry)` writes every log line to OpMode
  telemetry (only one attached at a time; calling again replaces it).
  `enableLogging(telemetry)` is the one-call quiet-by-default version;
  opt module types in with `enableLogging(telemetry, BAType.CMD2)`.
- `runOpMode()` is final: `onInit()`, `build()`, init loop,
  `waitForStart()`, `onStart()`, `startAll()`, then `tickAll()` +
  `onLoop()` + telemetry update per loop, and `invalidateAll()` +
  `onStop()` at the end (even on stop-during-init or an exception).
  Call `interrupt()` to abort everything and end the run early.
- `resetAndInitialize()` clears the built trees/machines/agents,
  resets the shared schedulers in place, and clears the blackboard
  (values and callbacks). `invalidateAll()`/`resetAll()` clear the
  board too, and every run starts with a reset before `onInit()`, so
  board values do not persist across OpModes — copy out anything
  needed later before stop. Only one OpMode/manager may tick the
  shared runtimes at a time: a second `tickAll()` (or a nested one)
  throws instead of double-ticking. `scheduler()` returns
  `SchedulerImpl`, so impl-only accessors need no cast.

`ArchitectureManager` still exists as a deprecated compatibility
wrapper over the same internal runtime behind these delegates — use
the direct methods. (A default-constructed manager uses
`Scheduler.getInstance()`; passing a custom clock or active-supplier
gives it its own `SchedulerImpl` and board, for tests and isolated
drivers.)

## Builders

The tree and state-machine builders live here, grouped under
`com.rmsftc.ftc.Trees` and `com.rmsftc.ftc.StateMachines` (plus the
top-level `com.rmsftc.ftc.stateMachine` function for the Kotlin DSL),
and the command builder `com.rmsftc.ftc.CommandsBuilder`:

```kotlin
// Kotlin
val tree = Trees.KotlinBuilder.rootTree(board) { action("ok") { NodeStatus.SUCCESS } }
val machine = stateMachine { case("intake") { onExecute { } } }
val cmd = commands {
    runOnce("intake") { intake.start() }
    waitMs(500)
    parallel {
        runOnce("shooter") { shooter.fire() }
        runOnce("drive") { drive.stop() }
    }
}
schedule(cmd) // in ArchitecturalOpMode.build()
```

```java
// Java — in an ArchitecturalOpMode, the plain names take Java lambdas directly
ReactiveSelectorNode tree = tree(b -> b
        .action("score", () -> NodeStatus.SUCCESS));
StateMachine machine = stateMachine(b -> b
        .instant("go", () -> intake.start())
        .waitMs("wait", 500));
CommandBase cmd = commands(b -> b
        .runOnce(() -> intake.start(), "intake")
        .waitMs(500));
// Standalone builders work the same way:
ReactiveSelectorNode tree2 = Trees.JavaBuilder.rootTree(board, root -> ...);
StateMachine machine2 = StateMachines.JavaBuilder.stateMachine(b -> b.waitMs(State.of("wait"), 500));
// Build a standalone command without scheduling it:
CommandBase auto = CommandsBuilder.build(b -> b
        .runOnce(() -> intake.start(), "intake")
        .waitMs(500)
        .runOnce(() -> shooter.fire(), "shooter"));
schedule(auto); // in ArchitecturalOpMode.build()
```

The standalone Kotlin `commands { }` and Java
`CommandsBuilder.build(b -> ...)` only build; no action runs until the
command is executed. Kotlin action steps accept requirements before a
trailing lambda: `runOnce("intake") { ... }`, `run("drive") { ... }`, and
`defer("drive") { buildDriveCommand() }`. For two callbacks, name the
first: `runEnd("shooter", run = { shooter.spin() }) { shooter.stop() }`,
`startEnd("arm", start = { arm.start() }) { arm.stop() }`, or
`startRun("drive", start = { drive.start() }) { drive.update() }`.
Existing action-first calls and Java overloads remain supported.

Build through the OpMode delegates when the tree, machine, or command
should share the shared board and be ticked by `tickAll()` —
`commands(...)` builds a command with `CommandsBuilder` and schedules
it in one step. Standalone builders only build; nothing runs until you
schedule/tick the result yourself.

## ArchitectureConverter

Switch between architectures — a machine as a command, a command as a
case, a tree as a command, and so on:

```kotlin
val command = ArchitectureConverter.toCommand(machine)   // StateMachine -> CommandBase
val case = ArchitectureConverter.toCase(command, State.of("run"))  // Command -> Case
val node = ArchitectureConverter.toNode(machine, board)   // StateMachine -> BehaviorNode
val agentCmd = ArchitectureConverter.toCommand(agent)    // GoapAgent -> cmd1 CommandBase
val stream = ArchitectureConverter.toStream(command)     // cmd1 Command -> cmd2 Stream
val wrapped = ArchitectureConverter.toCommand(stream)    // cmd2 Stream -> cmd1 CommandBase

// Interface/implementation names: Command/Scheduler/GoapAgent/
// DataflowRuntime/ActorSystem/Planner are the interfaces;
// CommandBase is the abstract base you subclass; SchedulerImpl/
// GoapAgentImpl/DataflowRuntimeImpl/ActorSystemImpl/AStarPlanner are
// the concrete implementations you construct (e.g.
// GoapAgentImpl(sense, goal, actions), DataflowRuntimeImpl()).
```

See the converter's docs for the rules: a converted thing runs inline
where it lands (a command-as-case is ticked by the machine, not by a
scheduler, so its requirements are not checked and it keeps its own
blackboard), it must be driven in exactly one place, a single case
converts through a one-case machine (so it can only finish by advancing),
and commands have no FAILURE (a finished command-as-node reports
SUCCESS, a FAILED tree-as-command still counts as finished).

## Tests

```bash
./gradlew :ftc:testDebugUnitTest
./gradlew :ftc:testDebugUnitTest --tests com.rmsftc.ftc.UnitTestAll
```

The JUnit 5 tests (moved builder tests, converter and manager tests) run
under the JUnit Platform; the older JUnit 4 tests keep running through
the vintage engine.
