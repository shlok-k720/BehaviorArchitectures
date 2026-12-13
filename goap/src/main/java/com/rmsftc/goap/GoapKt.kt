package com.rmsftc.goap

import com.rmsftc.goap.agent.GoapGoal
import com.rmsftc.goap.core.Fact
import com.rmsftc.goap.core.GoapAction
import com.rmsftc.goap.core.WorldState
import java.util.function.ToDoubleFunction

/**
 * Kotlin GOAP DSL — a small builder layer over the Java builders:
 * ```kotlin
 * val HAS_POLLEN = Fact.of(false)
 * val SCORED = Fact.of(0)
 *
 * val collect = goapAction("collect") {
 *     requires(HAS_POLLEN, false)
 *     effect(HAS_POLLEN, true)
 *     cost(3.0)
 *     perform { intake.collect() }
 *     doneWhen { intake.hasBall() }
 * }
 *
 * val score = goapGoal("score") {
 *     state { SCORED to 1 }
 *     priority(2.0)
 *     maxCost(30.0)          // only plans that fit a 30s autonomous
 *     activeWhen { !matchOver }
 * }
 *
 * val start = worldState { HAS_POLLEN to false }
 * ```
 * Facts stay typed: `requires(HAS_POLLEN, 1)` does not compile.
 */

/** Builds a [WorldState]: `worldState { HAS_POLLEN to true }`. */
fun worldState(build: WorldStateBuilder.() -> Unit): WorldState =
    WorldStateBuilder().apply(build).build()

class WorldStateBuilder {
    private var state: WorldState = WorldState.empty()

    fun <T> set(fact: Fact<T>, value: T) {
        state = state.with(fact, value)
    }

    /** `HAS_POLLEN to true` inside a [worldState] or goal-state block. */
    infix fun <T> Fact<T>.to(value: T) {
        set(this, value)
    }

    fun build(): WorldState = state
}

/** Builds a [GoapAction]; see the file docs for an example. */
fun goapAction(name: String, build: GoapActionBuilder.() -> Unit): GoapAction =
    GoapActionBuilder(name).apply(build).build()

class GoapActionBuilder(name: String) {
    private val builder: GoapAction.Builder = GoapAction.named(name)

    fun <T> requires(fact: Fact<T>, value: T) {
        builder.requires(fact, value)
    }

    fun <T> effect(fact: Fact<T>, value: T) {
        builder.effect(fact, value)
    }

    /** Fixed cost. Must be >= 0. */
    fun cost(cost: Double) {
        builder.cost(cost)
    }

    /** Cost computed from the world state at planning time. Must return >= 0. */
    fun cost(cost: (WorldState) -> Double) {
        builder.cost(ToDoubleFunction { state -> cost(state) })
    }

    fun perform(block: () -> Unit) {
        builder.perform { block() }
    }

    fun doneWhen(block: () -> Boolean) {
        builder.doneWhen { block() }
    }

    /** Called when the action ends; true if it finished, false if aborted. */
    fun onEnd(block: (finished: Boolean) -> Unit) {
        builder.onEnd { finished -> block(finished) }
    }

    fun build(): GoapAction = builder.build()
}

/** Builds a [GoapGoal]; see the file docs for an example. */
fun goapGoal(name: String, build: GoapGoalBuilder.() -> Unit): GoapGoal =
    GoapGoalBuilder(name).apply(build).build()

class GoapGoalBuilder(private val name: String) {
    private var state: WorldState = WorldState.empty()
    private var priority: Double = 1.0
    private var maxCost: Double = Double.POSITIVE_INFINITY
    private var activeWhen: () -> Boolean = { true }

    /** The goal state: `state { SCORED to 1 }`. */
    fun state(build: WorldStateBuilder.() -> Unit) {
        state = worldState(build)
    }

    /** Higher priority wins when several goals are active. Default 1. */
    fun priority(priority: Double) {
        this.priority = priority
    }

    /** Reject plans costing more than this. Must be >= 0. */
    fun maxCost(maxCost: Double) {
        this.maxCost = maxCost
    }

    fun activeWhen(block: () -> Boolean) {
        activeWhen = block
    }

    fun build(): GoapGoal = GoapGoal.named(name, state)
        .priority(priority)
        .maxCost(maxCost)
        .activeWhen { activeWhen() }
        .build()
}
