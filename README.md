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

## Why do cmd2, dataflow, actors, and goap each have their own `logging/Log.java`?

On purpose. Those four modules depend on nothing but the Kotlin
standard library — not on each other, and not on FTCUtils — so each one
can be used on its own. A single shared logging class would force a
dependency between them (or on FTCUtils) just to log a line. Instead,
each module has a tiny `Log` class with a `setSink(...)` hook: by
itself it does nothing, and the `ftc` module points all four sinks at
the FTCUtils `Logger` so the logs end up in one place on the robot.
