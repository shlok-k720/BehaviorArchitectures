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
- `ftc` — OpMode integration for all of the above: `ArchitecturalOpMode` (a `LinearOpMode` base whose delegate methods
  tick trees, machines, commands, streams, actors, dataflow, and GOAP;
  `ArchitectureManager` is deprecated in its favor) and
  `ArchitectureConverter` (convert between architectures).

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
    implementation("com.github.shlok-k720.BehaviorArchitectures:cmd1:v1.4.0")
}
```

Replace `cmd1` with any module name from the list above. Depending on
`ftc` brings in every other module, since it builds on all of them --
and it also re-exports all of FTCUtils' runtime modules (`core`,
`logger`, `telemetry`, `health`, `power`, and FTCUtils' own `ftc`),
so robot code that uses FTCUtils directly needs no separate FTCUtils
dependency line. (FTCUtils `test-utils` is the one exception: add it
yourself as `testImplementation` if you want it, so JUnit/Mockito do
not end up in your robot app.)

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
enableLogging(telemetry)  // in ArchitecturalOpMode.build()                       // quiet
enableLogging(telemetry, BAType.CMD2, BAType.GOAP)  // opt in
```

`BAType` (in the `ftc` module, implementing FTCUtils' `LogType`) has one value per module: `CMD1`,
`CMD2`, `FSM`, `TREES`, `DATAFLOW`, `ACTORS`, `GOAP`, `DSL` (cmd2 text
scripts), and `FTC` (manager/OpMode). Passing a type also enables its
INFO/DEBUG events; WARN and ERROR from every type always pass, so a
quiet configuration never hides a problem. `wireLogging()`
enables every type in `Logger` (for your own log systems instead of
telemetry), and `wireLogging(BAType.FSM, ...)` filters the same way
without attaching telemetry. Each `BAType` mirrors the module's own
`logging.LogType` (`BAType.CMD2.moduleType()`), because the modules
cannot depend on the `ftc` module; enabling a `BAType` enables its
module type directly.

Standalone, without the `ftc` module: every module logs straight to
FTCUtils' `Logger` under its own `logging.LogType` — there is no
per-module `Log` wrapper. Attach a sink there and opt the type in:

```java
Logger.enableType(com.rmsftc.cmd2.logging.LogType.CMD2);
Logger.attachSink((type, level, caption, message) -> ...);
```

cmd1, fsm, and behaviorTrees get `Logger` through FTCUtils `core`;
cmd2, dataflow, actors, and goap depend only on the lightweight
FTCUtils `logger` module for it. A sink that throws never breaks the
caller.

### Faults: counted problems, one telemetry line

Some problems are worth counting, not just logging. Scheduler
rejections (cmd1 and cmd2), actor dead letters, and GOAP no-plan raise
named faults (`BAFault`) into a registry — counted, and active until
the module recovers (next accepted command, actor reset, successful
plan). `enableLogging`/`wireLogging` wire this for you
(`wireFaults()` alone wires only faults), into FTCUtils'
shared fault registry (`Logger.faults()`); only transitions log
(WARN on becoming active, INFO on clearing), never one line per
raise. Show the summary wherever you like:

```kotlin
telemetry.addData("Faults", Faults.telemetryLine())
// faults: GOAP_NO_PLAN x3 (active), CMD2_COMMAND_REJECTED x1
```

`ArchitecturalOpMode` resets the registry at init, so counts are per
run. Loop overruns raise `LOOP_OVERRUN` too: `tickAll()` measures its
own loop time (`lastLoopTimeMs()` / `maxLoopTimeMs()`), and a
tick over `loopOverrunThresholdMs()` (default 50 ms, 0
disables) logs a WARN under `BAType.FTC`, throttled to one line per
second. BA's typed `Faults` surface sits over FTCUtils' registry
behind a small `FaultRegistry` interface, so tests can swap it.

### Session header, file log, crash capture (all opt-in)

`ArchitecturalOpMode` logs a one-line session header after `build()`
(OpMode name, start time, opted-in types, fault line); standalone,
call `logSessionHeader("MyAuto")` after `enableLogging`. The
header is untagged INFO, so it lands even in the quiet configuration.

For a per-run file on the Control Hub instead of one growing log:

```kotlin
val fileLog = enableFileLogging("MyAuto") // /sdcard/FIRST/yyyy-MM-dd_HHmmss_MyAuto.log
// at stop: Logger.removeLogger(fileLog); fileLog?.close()
```

The file gets what telemetry gets (quiet filtering applies), with
FTCUtils' session header at the top, flushed per line. It returns
`null` (with a WARN) if the file cannot be opened — file logging
never crashes the OpMode.

Crash capture is off unless asked for:
`enableLogging(telemetry, true, BAType.CMD2)` or
`installCrashCapture()` installs FTCUtils' crash capture
(logs the trace and recent ring-buffer lines, flushes sinks, chains
to the previous handler — the crash still crashes, it is just
recorded first) and raises the `CRASH` fault.

## Why does every module depend on FTCUtils' Logger?

Because the alternative was seven copies of the same `Log` wrapper
(sink hook, type filter, levels) that then had to be wired into
FTCUtils' `Logger` anyway. Now each module logs directly:
`Logger.info(LogType.CMD2, caption, message)`, where its
`logging.LogType` implements FTCUtils' `LogType` interface. cmd2,
dataflow, actors, and goap depend on the lightweight FTCUtils
`logger` module only (not all of `core`), so they stay usable
standalone; cmd1, fsm, and behaviorTrees already depended on
`core`, which re-exports `logger`.

## Daemons, dashboard, MotorEx (opt-in, from FTCUtils)

BA never starts a thread or a server for you. If you want FTCUtils'
daemon thread (registered daemons ticked in the background, daemon
`Clock` snapshot first) or its UtilDashboard web UI, opt in on the
manager, e.g. in `build()`, and stop them in `onStop()`:

```kotlin
enableDaemons()     // FTCUtils Daemons thread; stopDaemons() to end
enableDashboard()   // UtilDashboard on port 20373; stopDashboard() to end
```

The daemon Clock's dt is the daemon tick interval, not OpMode loop
dt — BA loop timing still uses the manager's core `Clock`. The
dashboard has no auth; only enable it where that is acceptable.

FTCUtils' `MotorEx` (limiter + power cache over a `DcMotorEx`) comes
in transitively with the `ftc` module's FTCUtils dependency; BA has
no motor abstraction of its own to wire it into, so use it directly
in your hardware code. Likewise FTCUtils' telemetry family is now
`TelemetryLogger` (renamed from `Logger` in the telemetry module;
the `logger` module's `Logger` above is a different class) — BA's
`telemetryLogger(telemetry)` already uses the new wiring.
