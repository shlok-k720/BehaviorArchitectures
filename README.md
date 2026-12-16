# BehaviorArchitectures

Ways to organize robot behavior for FTC, in Java and Kotlin. Pick the
style that fits the job; the modules work on their own or together
through the `ftc` module.

## Modules

- `cmd1` — command-based framework: commands, groups, decorators,
  triggers, and a scheduler that resolves requirement conflicts.
- `cmd2` — the second command framework, built around streams: you
  build a stream of work and the scheduler runs it as a command.
- `fsm` — switch/case state machines, ticked by calling `update()`.
- `behaviorTrees` — behavior-tree nodes (sequence, fallback, parallel,
  decorators) that return success, failure, or running each tick.
- `dataflow` — a graph of value nodes; when an input changes, the
  values that depend on it update.
- `actors` — actors that own their state and talk by sending messages,
  with supervision that can restart a failed actor.
- `goap` — goal-oriented action planning: give it actions and a goal,
  and it plans the cheapest sequence of actions that reaches the goal.
- `ftc` — OpMode integration for all of the above: `ArchitectureManager`
  (one entry point that ticks trees, machines, commands, streams,
  actors, dataflow, and GOAP), `ArchitectureConverter` (convert between
  architectures), and `ArchitecturalOpMode` (a `LinearOpMode` base that
  runs everything through one manager).

Shared state and logging for `cmd1`, `fsm`, and `behaviorTrees`
(`Blackboard`, `Logger`) live in
[FTCUtils](https://github.com/shlok-k720/FTCUtils)
(`com.rmsftc.utils.*`).

## Install

Each module is published on JitPack. Add the JitPack repository, then
depend on the modules you want:

```kotlin
repositories {
    maven { url = uri("https://jitpack.io") }
}

dependencies {
    implementation("com.github.shlok-k720.BehaviorArchitectures:cmd1:v1.0.2")
}
```

Replace `cmd1` with any module name from the list above. Depending on
`ftc` brings in every other module, since it builds on all of them.

## Warning: cmd1 and cmd2 disagree on what `execute()` returns

This is easy to get backwards, so read it before mixing the two:

- **cmd1: `execute()` returns `true` while the command is still
  running**, and `false` once it has finished.
- **cmd2: `execute()` returns `true` when the command is finished**,
  and `false` while it is still running.

They are exact opposites. Code moved from one framework to the other
must flip this check.

## Logging

Every module logs its lifecycle events, rejections, and failures —
nothing logs per tick, so a running command, node, or actor does not
flood telemetry. Each event carries a typed `LogType` (which module it
came from) and a `LogLevel` (`DEBUG`/`INFO`/`WARN`/`ERROR`): lifecycle
is INFO, rejected or dropped work is WARN, failures are ERROR.

On a robot, one call wires everything into FTCUtils' `Logger` and
telemetry, quiet by default — only WARN and ERROR reach telemetry:

```kotlin
manager.enableLogging(telemetry)                       // quiet
manager.enableLogging(telemetry, BAType.CMD2, BAType.GOAP)  // opt in
```

`BAType` (in the `ftc` module, implementing FTCUtils' `LogType`) has one value per module: `CMD1`,
`CMD2`, `FSM`, `TREES`, `DATAFLOW`, `ACTORS`, `GOAP`, `DSL` (cmd2 text
scripts), and `FTC` (manager/OpMode). Passing a type also enables its
INFO/DEBUG events; WARN and ERROR from every type always pass, so a
quiet configuration never hides a problem. `manager.wireLogging()`
routes everything to `Logger` with every type enabled (for your own
log systems instead of telemetry), and `wireLogging(BAType.FSM, ...)`
filters the same way without attaching telemetry.

Standalone, without the `ftc` module: cmd1, fsm, and behaviorTrees
forward to FTCUtils' `Logger` by default (attach a `LogSystem` there),
while cmd2, dataflow, actors, and goap are silent until you set a sink
on their `logging.Log` — `Log.setTypedSink((type, level, caption,
message) -> ...)` for typed events, or the legacy
`Log.setSink((caption, message) -> ...)`. Every module's `Log` has the
same surface (`setTypedSink`, `setSink`, `setEnabledTypes(...)`,
`debug/info/warn/error`), in Java and Kotlin alike. A sink that throws
never breaks the caller.

### Faults: counted problems, one telemetry line

Some problems are worth counting, not just logging. Scheduler
rejections (cmd1 and cmd2), actor dead letters, and GOAP no-plan raise
named faults (`BAFault`) into a registry — counted, and active until
the module recovers (next accepted command, actor reset, successful
plan). `enableLogging`/`wireLogging` wire this for you
(`manager.wireFaults()` alone wires only faults), into FTCUtils'
shared fault registry (`Logger.faults()`); only transitions log
(WARN on becoming active, INFO on clearing), never one line per
raise. Show the summary wherever you like:

```kotlin
telemetry.addData("Faults", Faults.telemetryLine())
// faults: GOAP_NO_PLAN x3 (active), CMD2_COMMAND_REJECTED x1
```

`ArchitecturalOpMode` resets the registry at init, so counts are per
run. Loop overruns raise `LOOP_OVERRUN` too: `tickAll()` measures its
own loop time (`manager.lastLoopTimeMs()` / `maxLoopTimeMs()`), and a
tick over `manager.loopOverrunThresholdMs()` (default 50 ms, 0
disables) logs a WARN under `BAType.FTC`, throttled to one line per
second. BA's typed `Faults` surface sits over FTCUtils' registry
behind a small `FaultRegistry` interface, so tests can swap it.

### Session header, file log, crash capture (all opt-in)

`ArchitecturalOpMode` logs a one-line session header after `build()`
(OpMode name, start time, opted-in types, fault line); standalone,
call `manager.logSessionHeader("MyAuto")` after `enableLogging`. The
header is untagged INFO, so it lands even in the quiet configuration.

For a per-run file on the Control Hub instead of one growing log:

```kotlin
val fileLog = manager.enableFileLogging("MyAuto") // /sdcard/FIRST/yyyy-MM-dd_HHmmss_MyAuto.log
// at stop: Logger.removeLogger(fileLog); fileLog?.close()
```

The file gets what telemetry gets (quiet filtering applies), with
FTCUtils' session header at the top, flushed per line. It returns
`null` (with a WARN) if the file cannot be opened — file logging
never crashes the OpMode.

Crash capture is off unless asked for:
`manager.enableLogging(telemetry, true, BAType.CMD2)` or
`manager.installCrashCapture()` installs FTCUtils' crash capture
(logs the trace and recent ring-buffer lines, flushes sinks, chains
to the previous handler — the crash still crashes, it is just
recorded first) and raises the `CRASH` fault.

## Why do cmd2, dataflow, actors, and goap each have their own `logging/Log.java`?

On purpose. Those four modules depend on nothing but the Kotlin
standard library — not on each other, and not on FTCUtils — so each one
can be used on its own. A single shared logging class would force a
dependency between them (or on FTCUtils) just to log a line. Instead,
each module has a tiny `Log` class with a sink hook: by itself it does
nothing, and the `ftc` module points all four sinks at the FTCUtils
`Logger` so the logs end up in one place on the robot. cmd1, fsm, and
behaviorTrees have the same `logging.Log` shape, but their default sink
forwards to `Logger` since they already depend on FTCUtils.
