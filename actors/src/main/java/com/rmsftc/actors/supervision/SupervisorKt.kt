package com.rmsftc.actors.supervision

import com.rmsftc.actors.behavior.BehaviorBuilder
import com.rmsftc.actors.behavior.FunctionalActor
import com.rmsftc.actors.behavior.behavior
import com.rmsftc.actors.core.Actor
import com.rmsftc.actors.core.Validate
import java.util.function.Supplier

/**
 * Builds a [Supervisor] with its children:
 * ```
 * val robot = supervisor<RobotMessage>("robot") {
 *     child("shooter") {
 *         onMessage<SpinUp> { msg -> motor.velocity = msg.velocity }
 *         onMessage<Stop> { motor.power = 0.0 }
 *     }
 *     child("intake") {
 *         onMessage<Run> { msg -> intake.power = msg.power }
 *     }
 * }
 * Actors.spawn(robot)
 * robot.tell("shooter", SpinUp(2800.0))
 * ```
 * Children share the supervisor's message type [M], same as the Java
 * [Supervisor.supervise] API. A child defined by a handler table is
 * rebuilt from that table when the supervisor restarts it.
 */
class SupervisorBuilder<M> internal constructor(
    private val supervisor: Supervisor<M>
) {
    /** Recreate stopped children automatically (default true). */
    var autoRestart: Boolean = true
        set(value) {
            field = value
            supervisor.setAutoRestart(value)
        }

    /** Adds a supervised child defined by a handler table. */
    fun child(name: String, build: BehaviorBuilder<M>.() -> Unit): SupervisorBuilder<M> {
        Validate.requireName("name", name)
        supervisor.supervise(name, Supplier { FunctionalActor.of(name, behavior(build)) })
        return this
    }

    /**
     * Adds a supervised child created (and recreated) by [factory],
     * for subclass actors: `childActor("shooter") { ShooterActor() }`.
     * Named apart from [child] so the two lambda forms never clash.
     */
    fun childActor(name: String, factory: () -> Actor<M>): SupervisorBuilder<M> {
        Validate.requireName("name", name)
        supervisor.supervise(name, Supplier { factory() })
        return this
    }

    /** The finished supervisor, ready to spawn. */
    fun toSupervisor(): Supervisor<M> = supervisor
}

/**
 * Kotlin supervisor DSL. Returns the supervisor unspawned, so the
 * caller keeps the handle for tell/broadcast/requireChild:
 * `Actors.spawn(supervisor<Msg>("robot") { child("shooter") { ... } })`
 * or keep it in a val first.
 */
fun <M> supervisor(name: String, build: SupervisorBuilder<M>.() -> Unit): Supervisor<M> {
    Validate.requireName("name", name)
    return SupervisorBuilder(Supervisor.create<M>(name)).apply(build).toSupervisor()
}
