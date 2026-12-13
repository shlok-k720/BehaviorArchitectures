package com.rmsftc.goap

import com.rmsftc.goap.agent.GoapGoal
import com.rmsftc.goap.core.Fact
import com.rmsftc.goap.core.GoapAction
import com.rmsftc.goap.core.WorldState
import java.util.function.ToDoubleFunction

/**
 * Kotlin GOAP DSL — a small builder layer over the Java builders:
 * ```kotlin
 * val HAS_POLLEN = flag("hasPollen")
 * val SCORED = integerFact("scored", 0)
 *
 * val collect = goapAction("collect") {
 *     requiresFalse(HAS_POLLEN)
 *     effectTrue(HAS_POLLEN)
 *     cost(3.0)
 *     perform { intake.collect() }
 *     doneWhen { intake.hasBall() }
 * }
 *
 * val score = goapGoal("score") {
 *     SCORED to 1              // goal facts set directly, no state block
 *     priority(2.0)
 *     maxCost(30.0)            // only plans that fit a 30s autonomous
 *     activeWhen { !matchOver }
 * }
 *
 * val start = worldState { HAS_POLLEN to false }
 * ```
 * Facts stay typed: `requires(HAS_POLLEN, 1)` does not compile.
 * Named facts are interned by name (see [Fact.flag]): the same name
 * always returns the same fact.
 */

/** The named boolean fact [name], defaulting to false. Interned by name. */
fun flag(name: String): Fact<Boolean> = Fact.flag(name)

/** The named boolean fact [name] with the given default. Interned by name. */
fun flag(name: String, defaultValue: Boolean): Fact<Boolean> =
    Fact.flag(name, defaultValue)

/** The named integer fact [name]. Interned by name. */
fun integerFact(name: String, defaultValue: Int): Fact<Int> =
    Fact.integer(name, defaultValue)

/** The named double fact [name]. Interned by name. */
fun numberFact(name: String, defaultValue: Double): Fact<Double> =
    Fact.number(name, defaultValue)

/** Builds a [WorldState]: `worldState { HAS_POLLEN to true }`. */
fun worldState(build: WorldStateBuilder.() -> Unit): WorldState =
    WorldStateBuilder().apply(build).build()

class WorldStateBuilder {
    private var state: WorldState = WorldState.empty()

    fun <T> set(fact: Fact<T>, value: T) {
        state = state.with(fact, value)
    }

    fun setTrue(fact: Fact<Boolean>) {
        state = state.withTrue(fact)
    }

    fun setFalse(fact: Fact<Boolean>) {
        state = state.withFalse(fact)
    }

    /** `HAS_POLLEN to true` inside a [worldState] or goal block. */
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

    /** Shortcut for `requires(fact, true)`. */
    fun requiresTrue(fact: Fact<Boolean>) {
        builder.requiresTrue(fact)
    }

    /** Shortcut for `requires(fact, false)`. */
    fun requiresFalse(fact: Fact<Boolean>) {
        builder.requiresFalse(fact)
    }

    fun <T> effect(fact: Fact<T>, value: T) {
        builder.effect(fact, value)
    }

    /** Shortcut for `effect(fact, true)`. */
    fun effectTrue(fact: Fact<Boolean>) {
        builder.effectTrue(fact)
    }

    /** Shortcut for `effect(fact, false)`. */
    fun effectFalse(fact: Fact<Boolean>) {
        builder.effectFalse(fact)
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

class GoapGoalBuilder(name: String) {
    private val builder: GoapGoal.Builder = GoapGoal.named(name)

    /** Sets a goal fact directly: `set(SCORED, 1)`. */
    fun <T> set(fact: Fact<T>, value: T) {
        builder.set(fact, value)
    }

    /** Sets a goal fact that must be true: `setTrue(HAS_POLLEN)`. */
    fun setTrue(fact: Fact<Boolean>) {
        builder.setTrue(fact)
    }

    /** Sets a goal fact that must be false. */
    fun setFalse(fact: Fact<Boolean>) {
        builder.setFalse(fact)
    }

    /**
     * Sets a goal fact directly in the goal block — no `state { }`
     * wrapper needed: `goapGoal("score") { SCORED to 1 }`.
     */
    infix fun <T> Fact<T>.to(value: T) {
        set(this, value)
    }

    /** Merges a block of goal facts: `state { SCORED to 1 }`. */
    fun state(build: WorldStateBuilder.() -> Unit) {
        builder.state(worldState(build))
    }

    /** Higher priority wins when several goals are active. Default 1. */
    fun priority(priority: Double) {
        builder.priority(priority)
    }

    /** Reject plans costing more than this. Must be >= 0. */
    fun maxCost(maxCost: Double) {
        builder.maxCost(maxCost)
    }

    fun activeWhen(block: () -> Boolean) {
        builder.activeWhen { block() }
    }

    fun build(): GoapGoal = builder.build()
}
