# Changelog

All notable changes to this project are documented here, in Keep a Changelog format.
The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.4.1] - 2026-12-23

### Changed

- The `ftc` artifact now explicitly re-exports every FTCUtils runtime
  module (`core`, `logger`, `telemetry`, `health`, `power`, and
  FTCUtils' `ftc`) with `api` dependencies. Depending on
  `BehaviorArchitectures:ftc` alone is enough -- consumers no longer
  need a separate FTCUtils dependency line, even when their code uses
  FTCUtils directly. FTCUtils `test-utils` is deliberately not
  re-exported (it would drag JUnit/Mockito into robot apps); add it
  as `testImplementation` yourself if wanted.

## [1.4.0] - 2026-12-22

- FTCUtils pin bumped `v0.3.1` -> `v0.4.0` (JitPack-verified, all
  modules including the new `:health` and `:power`).

### Added

- Live inspector: read-only snapshots of every architecture, plus a
  UtilDashboard page that renders them live. Each core module gained an
  `inspect` package with typed snapshot types and a `snapshot()` method
  (cmd1/cmd2 `Scheduler.snapshot()` — running/queued/suspended commands,
  requirement holders, conflicts, cmd2 stream values and subsystems;
  `StateMachine.snapshot()`; `BehaviorNode.snapshot()`; dataflow
  `DataflowRuntime.snapshot()` named-node values; `ActorSystem.snapshot()`
  / `Actor.snapshot()` mailbox counts, supervision, dead letters;
  `GoapAgent.snapshot()` goal, plan, replans, planner explanation).
  Snapshots are plain copies, safe to take from a dashboard thread, and
  never tick or change anything.
- ftc module: `com.rmsftc.ftc.inspect` — `Inspector` (register
  schedulers, machines, trees, agents, actors, dataflow, watched
  blackboard keys, custom values; `Inspector.defaults()` wires the
  shared instances), `InspectorSnapshot`, `InspectorJson`, and
  `InspectorPage` (UtilDashboard page at `/inspector`, polls
  `GET /api/page/inspector/data` every 250 ms). Kotlin: `inspector { }`
  / `defaultInspector { }` DSL and `dashboard.addInspectorPage(...)`.
  The page is read-only on purpose (no cancel/restart buttons; the
  dashboard has no password) and refuses non-GET API calls with 405.
- `ArchitecturalOpMode.inspector()` (and the deprecated manager twin):
  the inspector wired to the OpMode's schedulers, machines, trees, and
  agents. `enableDashboard()` now also adds the inspector page.
- Blackboard contents show watched keys only: FTCUtils v0.3.1's
  `Blackboard` cannot list its keys, so register the keys to show with
  `watchBlackboard(name, board, keys...)`. The page says so instead of
  pretending the board is empty.

## [1.3.1] - 2026-12-21

- FTCUtils pin bumped `v0.3.0` -> `v0.3.1` (JitPack-verified, all
  modules; adds core `Clock.instance`).

### Changed (breaking)

- `Clock.instance` everywhere instead of `Clock.SYSTEM` (needs the
  FTCUtils v0.3.1, which adds core `Clock.instance`).
- `setInstance(...)` is back on every shared instance: cmd1
  `Scheduler.setInstance(...)` (Kotlin: `Scheduler.instance = ...`),
  cmd2 `Scheduler.setInstance(...)`, `ActorSystem.setInstance(...)`,
  and `DataflowRuntime.setInstance(...)` replace the shared instance
  (install before building/scheduling anything).
- `ArchitecturalOpMode.scheduler()` / `ArchitectureManager.scheduler()`
  return the `Scheduler` interface, not `SchedulerImpl` — the installed
  instance may be a `QueueScheduler`. Cast for impl-only accessors.
- The runtime always uses the shared scheduler instance; the
  use-shared-scheduler opt-out is deleted, and with it
  `ArchitectureManager(clock, isOpModeActive)`'s second argument.
  Install a custom `SchedulerImpl` (clock/active supplier) or
  `QueueScheduler` via `Scheduler.setInstance(...)` instead.

## [1.3.0] - 2026-12-21

- FTCUtils pin bumped `v0.2.1` -> `v0.3.0` (JitPack-verified, all
  modules).

### Changed (breaking)

- Interfaces drop the `I` prefix and the old concrete class takes
  `Impl` (abstract bases take `Base`, like cmd2/WPILib/FTCLib):
  cmd1 `ICommand` -> `Command` (old abstract `Command` ->
  `CommandBase`), `IScheduler` -> `Scheduler` (old `Scheduler` ->
  `SchedulerImpl`); actors `IActorSystem` -> `ActorSystem` (old ->
  `ActorSystemImpl`), `IMailbox` -> `Mailbox`; dataflow
  `IDataflowRuntime` -> `DataflowRuntime` (old ->
  `DataflowRuntimeImpl`); goap `IGoapAgent` -> `GoapAgent` (old ->
  `GoapAgentImpl`), `IPlanner` -> `Planner`. Declared types with the
  old concrete names now bind to the interface; constructions and
  impl-only members need the `Impl` name, subclasses extend
  `CommandBase`. cmd2 already followed this
  naming (`Scheduler` interface, `StreamScheduler`).
- Use the shared instances: cmd1 `Scheduler.getInstance()` /
  `Scheduler.instance` (was `IScheduler.instance`), cmd2
  `Scheduler.getInstance()`, plus new `ActorSystem.getInstance()` and
  `DataflowRuntime.getInstance()`. Create an `*Impl` directly only
  for isolation (tests).

### Deprecated

- `ArchitectureManager` (and `ArchitecturalOpMode.manager` /
  `build(ArchitectureManager)`): `ArchitecturalOpMode` now carries
  delegate methods for the whole manager utility API (`tree`,
  `stateMachine`, `commands`, `schedule`, `enableLogging`,
  `tickAll`, ...), so build directly on the OpMode. The manager no
  longer creates its own cmd1 scheduler by default — it uses
  `Scheduler.getInstance()` and its blackboard (custom clock /
  active-supplier constructors still get an isolated
  `SchedulerImpl`).

### Fixed

- `ArchitectureManager` is no longer the implementation behind
  `ArchitecturalOpMode`'s delegates: both now forward to one internal
  runtime, and the deprecated manager (including the legacy
  `manager` field / `build(manager)`) is a stateless view of that same
  runtime, so the two entry points cannot diverge.
- Shared state no longer leaks across OpModes: `invalidateAll()`,
  `resetAll()`, and `resetAndInitialize()` clear the blackboard
  (values and callbacks) in addition to resetting the shared
  schedulers/actors/dataflow, and `ArchitecturalOpMode` resets
  everything before `onInit()` on every run. Board values therefore do
  NOT persist across OpModes or resets — copy out anything needed
  later before stop.
- Double-ticking is now an error instead of silent: only one
  OpMode/manager may tick the shared runtimes at a time. A second
  `tickAll()`/`executeScheduler()` before the first is
  invalidated/reset — or a nested one from inside a tree action,
  case, or command — throws `IllegalStateException` rather than
  advancing the shared schedulers, actors, and dataflow twice.
  Cmd1 `SchedulerImpl.reset()` now also drops event listeners (it
  already dropped triggers), so neither leaks into the next OpMode.
- `scheduler()` on `ArchitecturalOpMode`/`ArchitectureManager` returns
  `SchedulerImpl` instead of the `Scheduler` interface (both the shared
  instance and custom-clock schedulers are impls), so impl-only
  accessors (`blackboard()`, `runningCommands()`, `clock()`) need no
  cast. Source-compatible where the result was used as `Scheduler`;
  recompile against the new version (binary-incompatible).

## [1.2.1] - 2026-12-19

### Fixed

- FTCUtils pin bumped `v0.2.0` -> `v0.2.1`. FTCUtils v0.2.0's
  JitPack build failed, so no `logger` artifact was published and
  BA v1.2.0 could not resolve it; v0.2.1 builds and publishes all
  modules. No BA API changes from 1.2.0 — use v1.2.1 instead of
  v1.2.0.

## [1.2.0] - 2026-12-18

Requires FTCUtils v0.2.0 (the `ftcutils` pin in
`gradle/libs.versions.toml`): the `:logger` module, `LogType`
interface, fault registry, crash capture, log sessions, daemons,
UtilDashboard, MotorEx, and the `TelemetryLogger` rename all come
from that release.

### Added

- `ftc`: standalone command blocks with Kotlin `commands { }` and Java
  `CommandsBuilder.build(b -> ...)`, without immediate scheduling.
- `ftc`: Kotlin trailing-lambda steps (`runOnce("intake") { ... }`,
  `run`, `startEnd`, `runEnd`, `startRun`, and `defer`) and tick-only
  tree actions (`action("score") { NodeStatus.SUCCESS }`). Existing
  action-first and Java calls remain supported.
- Typed logging everywhere, directly on FTCUtils' `Logger`: every
  module logs under its own `logging.LogType` (implementing
  FTCUtils' `LogType`) at a `LogLevel` (DEBUG/INFO/WARN/ERROR).
  The per-module `logging.Log`/`logging.LogLevel` wrappers are
  deleted (see Removed); cmd2, dataflow, actors, and goap now depend
  on the lightweight FTCUtils `logger` module, cmd1/fsm/behaviorTrees
  get it through `core`.
- `ftc`: `BAType` enum (implementing FTCUtils' `LogType`) (CMD1, CMD2, FSM, TREES, DATAFLOW, ACTORS,
  GOAP, DSL, FTC) for opt-in filtering.
  `enableLogging(telemetry)` is now quiet by default — only WARN/ERROR
  reach telemetry — and `enableLogging(telemetry, BAType.CMD2, ...)`
  opts those types' INFO/DEBUG in. `wireLogging()` still enables
  everything; `wireLogging(types...)` filters without telemetry.
- Logging coverage: cmd1/cmd2 rejections (with reason and holders),
  queueing, suspension/resume, and command errors; DSL parse
  success/failure and verb re-registration; fsm stop vs finish and
  empty-start warning; dataflow tick/resetter failures and duplicate
  node names; actor spawn/start/stop/respawn, supervision decisions,
  supervisor restarts, and empty-router drops; GOAP goal
  selected/changed/reached and action started/finished/aborted;
  manager and OpMode lifecycle. A throwing sink never breaks the
  caller in any module.

- Fault registry wiring: cmd1/cmd2 scheduler rejections, actor dead
  letters, and GOAP no-plan raise named `BAFault`s (counted,
  active until recovery) into `Faults`, readable as one telemetry
  line (`Faults.telemetryLine()`). Wired by
  `enableLogging`/`wireLogging`, or `manager.wireFaults()` alone,
  into FTCUtils' shared fault registry (`Logger.faults()`); only
  transitions log. Each of those modules gained a typed
  `logging.Fault`/`logging.Faults` hook matching its `Log` shape,
  and BA's typed surface sits behind a small `FaultRegistry`
  interface so tests can swap the registry.
  `ArchitecturalOpMode` resets counts at init.
- Loop-time/overrun logging in `manager.tickAll()`: last/max loop
  time always tracked; a tick over the threshold (default 50 ms,
  `setLoopOverrunThresholdMs`, 0 disables) logs a WARN under
  `BAType.FTC` throttled to 1/second and raises `LOOP_OVERRUN`,
  cleared by the next on-time loop.
- Session header: `manager.logSessionHeader(name)` (logged by
  `ArchitecturalOpMode` after `build()`) — OpMode, start time,
  opted-in types, fault line; untagged INFO so it lands even when
  quiet. `manager.enableFileLogging(name)` attaches a per-OpMode
  FTCUtils session file log
  (`/sdcard/FIRST/yyyy-MM-dd_HHmmss_<name>.log`, session header at
  the top), returning null with a WARN instead of throwing.
- Crash capture, opt-in only: `manager.installCrashCapture()` or
  `enableLogging(telemetry, true, types...)` installs FTCUtils'
  crash capture (trace + ring-buffer lines, flush, chain to the
  previous handler) and raises `CRASH`. Idempotent;
  `CrashCapture.uninstall()` restores.
- `ftc`: opt-in FTCUtils wiring on the manager —
  `enableDaemons()`/`stopDaemons()`/`daemonsRunning()` (daemon
  thread + daemon Clock; off unless called) and
  `enableDashboard()`/`stopDashboard()` (UtilDashboard, port 20373,
  no auth; off unless called). MotorEx and the `TelemetryLogger`
  rename need no BA wiring (no BA motor abstraction; BA already
  used the new telemetry sink) and are documented in the README.

### Removed

- Every module's `logging.Log` and `logging.LogLevel` wrapper, and
  the `ftc` module's `FtcLog`: modules log straight to FTCUtils'
  `Logger` under their `logging.LogType`. Migration:
  `Log.setTypedSink(...)` -> `Logger.attachSink(...)`,
  `Log.setSink(...)` -> `Logger.attachSink(BiConsumer)`,
  `Log.setEnabledTypes(X)` -> `Logger.setEnabledTypes(X)` /
  `Logger.enableType(X)`, `Log.info(caption, msg)` ->
  `Logger.info(LogType.<MODULE>, caption, msg)`. Note the default
  flips to quiet: a module type's INFO/DEBUG only flows after it is
  opted in (WARN/ERROR always pass). `BAType` gained
  `moduleType()` mirroring each module type, and
  `wireLogging`/`enableLogging` enable the module types directly.

### Fixed

- `cmd1`: commands cancelled or suspended earlier in a scheduler tick no
  longer execute from its stale snapshot; self-cancellation is not also
  reported as a natural finish.
- `cmd1`: a self-cancelling `QueueScheduler` command no longer removes
  the next command or throws when the queue becomes empty. Cancelling
  an unscheduled command no longer invalidates it.
- `goap`: completing one goal before selecting another ends the old
  action naturally; deactivating an unsatisfied goal aborts its action.
- `cmd1` documentation: replace removed `status()`/`Status` examples with
  `isRunning()` and point shared utilities at FTCUtils.

### Changed

- behaviorTrees no longer logs `NODE_TICKED` every tick of every node
  (telemetry spam); started/finished bracket each activation. The
  caption constant remains for compatibility.
- `NotifierCommand` failures go to the cmd1 log at ERROR, once per
  failure streak, instead of `printStackTrace()` every period.
- `Streams.print` also logs to the cmd2 log, like cmd1's
  `PrintCommand`.

## [1.1.0] - 2026-12-13

User-API pass across the new modules, plus the multiline-comment work
that was unreleased on main. Java and Kotlin are both first-class.

### Added

- `cmd2`: covariant fluent config (`Streams.run(...).withName("x")
  .withPriority(5)` keeps `Stream<Boolean>`); `runUntil`, `runFor`,
  `waitSeconds`; list-based groups; `Streams.and/or/xor/not`;
  `SelectBuilder`; subsystem `run { }` factories that auto-require the
  subsystem; Trigger fresh-instance bindings (`onTrueFresh`, ...);
  typed DSL verbs (`registerInt("spinup", ...)`) validated by
  `TextScript.check` with line numbers; `AutoScript.using(verbs)`;
  Kotlin `parallelBlock`/`untilTrue`/`onTrueFresh`.
- `cmd2` scripts: `'''` multiline block comments in `.auto` files,
  the checker, the generated editor, and the VS Code extension.
- `actors`: Kotlin single-arg `onMessage<T>` (nested `becomeStacked`
  included) via a `BehaviorBuilder<M>` receiver; Java Runnable/Consumer
  handlers; `behavior<Msg> { }`; supervisor Kotlin DSL;
  `unsupervise`/`requireChild`; `ref.ask(500, replyTo -> ...)`;
  `Actors.stop(ref)`.
- `dataflow`: scalar arithmetic (`power.plus(0.1).div(TICKS)`);
  Int/Long nodes at parity; `BooleanNode.all/any/toggle`;
  `mapToDouble` and friends; `Nodes` constants; Kotlin `intNode { }`,
  `onChange`, scalar-left operators.
- `goap`: named facts (`Fact.flag("hasPollen")`, states print
  `{hasPollen=true}`); `PlanResult` diagnostics naming the missing
  fact; `requiresTrue`/`effectTrue`; goal builder without a pre-built
  `WorldState`; Kotlin `goapGoal("score") { SCORED to 1 }`.
- `ftc`: gamepad triggers (`gamepad1Triggers().getA().onTrue(...)`,
  analog thresholds, cmd2 twin); no-arg `build()` hook;
  `enableLogging(telemetry)`; builder parity; converter bridges
  (GOAP agent to command, cmd1 <-> cmd2).

### Changed

- `ftc`: Java entry points fixed - `manager.tree(...)`,
  `manager.stateMachine(...)`, and `manager.commands(b -> ...)` now
  bind from Java (JVM names `jTree`/`jStateMachine` renamed to the
  plain names; Kotlin call sites unchanged).
- Kotlin `actor { }` receiver is now `BehaviorBuilder<M>`; the old
  two-arg `onMessage<M, T>` still compiles (deprecated).
- `CommandBuilder.requiring` accumulates instead of replacing;
  `setName` deprecated in favor of `named`.
- Invalid input throws eagerly everywhere with messages naming the
  value and the fix: negative durations, `clamp(5, 1)`, blank names,
  `setDefaultCommand` without the requirement, nulls.
- `telemetryLogger` second call replaces instead of doubling.


### Fixed

- `cmd2` text scripts: `TextScript.parseFile` no longer uses
  `java.nio.file` (API 26+), so it works on FTC's minSdk 24. This fix
  is not in a release yet; v1.0.2 still has the old code.

## [1.0.2] - 2026-12-12

### Added

- `actors` Kotlin DSL: `onMessage` for handling messages, and
  `become` / `becomeStacked` handler-table lambdas for switching an
  actor's behavior. (`onMessage` exists because a member `on()` hid the
  extension function of the same name.)

## [1.0.1] - 2026-12-12

### Added

- `cmd2`: a default stream/command now registers its subsystem, so it
  starts on its own; `Stream.subscribe(Command)` (and a supplier form)
  to run a command from a stream.
- `goap`: `maxCost` on goals — a plan that costs more than the budget
  is rejected instead of returned.
- `dataflow`: a Kotlin layer (`node { }`, `booleanNode`, value and
  operator helpers) over the Java nodes.
- `actors`: a `Behavior` handler table with functional spawn, and a
  `Supervisor` with named children, tell/broadcast routing, and restart
  from a factory.
- `cmd2` text scripts: configurable syntax, `parseFile`, a `check()`
  that reports problems without running the script, an HTML editor,
  and a VS Code extension (highlighting and snippets) for `.auto`
  files.

## [1.0.0] - 2026-12-12

### Added

- `cmd2`: the second command framework, built around streams. Streams
  are the main way to build work; they compile down to a basic command
  the scheduler runs. Includes groups, selectors, decorators, triggers,
  a text-script DSL for autos, and bridges to the other architectures
  through `ArchitectureConverter` in `ftc`.
- `dataflow`: a graph of value nodes that update when their inputs
  change.
- `actors`: actors with mailboxes, routing, supervision, and metrics.
- `goap`: goal-oriented action planning with typed facts, an A*
  planner, and a replanning agent.
- Logging hooks: `cmd2`, `dataflow`, `actors`, and `goap` each have a
  small `logging/Log` class with a `setSink(...)` hook (they depend on
  nothing but the Kotlin standard library, so there is no shared
  logging module); `ftc` points all four sinks at the FTCUtils
  `Logger`.

### Changed

- The `cmdlib` module is renamed to `cmd1` (JitPack artifact
  `com.github.shlok-k720.BehaviorArchitectures:cmd1`), and the
  Kotlin/Java package is renamed with it: `com.rmsftc.cmdlib` →
  `com.rmsftc.cmd1`. Consumers must update their imports; only the
  Gradle project/artifact name changed besides the package.

## [0.2.4] - 2026-11-24

### Fixed

- `TimeoutNode` now takes a nanosecond `Clock` (default `Clock.SYSTEM`)
  instead of calling `System.nanoTime()` directly, so tests can drive it
  with a fake clock instead of sleeping. Source-compatible: the clock is
  a defaulted last constructor parameter.
- READMEs referenced the deleted `util` module and the nonexistent
  `com.rmsftc.ftcImpl` package; all references now point at FTCUtils
  (`com.rmsftc.utils.*`) and `com.rmsftc.ftc.*`.

### Added

- `IScheduler.instance` KDoc now warns that nothing in this library
  ticks the default scheduler, so commands scheduled through it (via
  `Trigger`, `ProxyCommand`, `ScheduleCommand`, or `ICommand.schedule`)
  never execute unless the OpMode ticks it itself.
- `ArchitectureManager.resetAndInitialize()` KDoc now notes that triggers
  and scheduler event listeners are dropped along with the old scheduler.
- `ArchitectureDaemon.manager` is now `volatile`: registration may run on
  the OpMode thread while the daemon reads it on the daemon loop.

## [0.2.3] - 2026-11-23

### Fixed

- Bumped the FTCUtils dependency from v0.1.1 to v0.1.2. FTCUtils v0.1.1's
  DaemonFinder rejected daemon methods declared with primitive `void` return
  (it compared against boxed `Void.class`), which broke Sloth scanning of
  FTCUtils' own `ClockManager.daemon()` and this library's
  `ArchitectureDaemon.daemon()`. v0.1.2 accepts both `void` and `Void`, so
  those daemons register correctly again. No API changes in this library.

## [0.2.2] - 2026-11-23

### Fixed

- JitPack builds failed before starting: `gradle/gradle-daemon-jvm.properties`
  pinned the Gradle daemon to Java 21, which JitPack's build images do not
  provide. The file is removed; the daemon now runs on the JDK that launches
  Gradle (17 on JitPack, your local JDK on your machine). No API or behavior
  changes from 0.2.1.

## [0.2.1] - 2026-11-22

### Changed

- The `util` module is gone, replaced by [FTCUtils](https://github.com/shlok-k720/FTCUtils)
  (`com.github.shlok-k720.FTCUtils:core:v0.1.0` for `behaviorTrees`/`cmdlib`/`fsm`,
  `...:ftc:v0.1.0` for `ftc`, which brings core + telemetry transitively). The
  `Blackboard` and `Logger`/`LogSystem` now live in `com.rmsftc.utils.*` with the
  same API; imports changed from `com.rmsftc.util.*` to `com.rmsftc.utils.*`.
  The log caption constants moved out of `Logger` into a per-module `Captions`
  class (`com.rmsftc.bttree.Captions`, `com.rmsftc.fsm.Captions`,
  `com.rmsftc.cmdlib.Captions`) with the same names and values.
- `cmdlib`: trigger debouncing and scheduler timing now use FTCUtils `Clock`
  instead of `Supplier<Long>`.
- Version management is centralized in `gradle/libs.versions.toml` for all
  dependencies and plugins.

### Added

- `ftc`: `ArchitectureDaemon` — optional daemon-driven ticking. Register an
  `ArchitectureManager` once and FTCUtils' daemon loop ticks it (alongside e.g.
  `ClockManager`); unregistered, it is a no-op and OpModes keep ticking manually
  as before.

### Fixed

- `ftc`: FIR/compiler instability from Kotlin metadata mismatch is avoided by
  relaxing metadata version checks for SDK-side dependencies.
- `ftc` tests: unit tests now compile and run against the required SDK runtime
  classes (including telemetry) without `NoClassDefFoundError`.

## [0.2.0] - 2026-11-07

First tagged release of BehaviorArchitectures (tag `v0.2.0`).

### Added

- `behaviorTrees` module (from BehaviorTrees v0.1.0): `InverterNode`,
  `SucceederNode`, `RetryNode`, `RepeatNode`, and `FallbackNode` decorators /
  nodes, with builder methods in both `JavaBuilder` and `KotlinBuilder`;
  `ParallelPolicy.ANY_SUCCESS` and `ParallelPolicy.atLeast(n)` threshold
  policy; `Blackboard.getIfPresent()`, `removeValue()`, `removeCallbacks()`,
  and `putIfAbsent()` (the read has no write side effect; value and callback
  removal are now independent); `NodeStatus.isTerminal()` / `isRunning()`
  helpers; `BehaviorNode.children()`, `forEachNode()`, and `toTreeString()`
  for inspecting and debugging trees; `JavaBuilder.action(name, tick)`
  tick-only overload.
- `cmdlib`: Ivy-style command framework (WPILib v2 lifecycle, untyped token
  requirements, no subsystems): `Scheduler` with priority and interruption
  behavior, groups, selectors, decorators, triggers, and `Commands` factories.
- `fsm`: standalone switch/case state machines, tick-driven via `update()`,
  with Java and Kotlin builders and built-in cases mirroring the cmdlib
  commands.
- `util`: `Blackboard` and `Logger` / `LogSystem`, shared by all modules.
- `ftc`: `ArchitectureManager` — one entry point for trees, machines, and
  commands (shared blackboard, one scheduler, one `tickAll()`), holding the
  `Trees`, `StateMachines`, and `CommandsBuilder` builders;
  `ArchitectureConverter` to convert between all three architectures;
  `ArchitecturalOpMode`, a `LinearOpMode` base class that runs everything
  through one manager; `CommandsBuilder` and
  `ArchitectureManager.commands { }` for building and scheduling commands
  in the manager.

### Removed

- `TreesManager`, removed in favor of `ArchitectureManager` (which covers
  trees plus machines and commands) and `ArchitecturalOpMode`.

### Changed

- `java.time.Duration` is not used in library code (ftc minSdk 24):
  durations are plain `long` milliseconds throughout (`WaitCommand`,
  `withTimeout`, `waitMs`, `debounce`, `TimeoutNode`).
- `Logger.log()` returns early when no loggers are attached, skipping the
  timestamp and iteration on every node tick.

## [0.1.0] - 2026-11-05

First published release (JitPack build verified for `core` and `ftc`).

### Added

- Core behavior-tree nodes: `ActionNode`, `ConditionNode`, `SequenceNode`,
  `ReactiveSelectorNode`, `ParallelNode` (`JOIN` / `SUCCESS` / `FAILURE`),
  `TimeoutNode`.
- `JavaBuilder` and `KotlinBuilder` DSLs, typed `Blackboard` with callbacks,
  and static `Logger` / `LogSystem` lifecycle logging.
- `ftc` module (Android library, FTC SDK 12.0.0 `compileOnly`).
- MIT license.
