package com.rmsftc.actors

import com.rmsftc.actors.behavior.actor
import com.rmsftc.actors.behavior.behavior
import com.rmsftc.actors.behavior.become
import com.rmsftc.actors.behavior.becomeStacked
import com.rmsftc.actors.behavior.spawnChildBehavior
import com.rmsftc.actors.core.ActorRef
import com.rmsftc.actors.core.Actors
import com.rmsftc.actors.supervision.supervisor
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Compile-and-run tests for the single-argument onMessage DSL: if the
 * nested form stops compiling, this file stops compiling.
 */
class ActorDslApiTest {
    open class ShooterMessage
    class SpinUp(val velocity: Double) : ShooterMessage()
    class Stop : ShooterMessage()
    class Query(val replyTo: ActorRef<Int>) : ShooterMessage()

    @AfterEach
    fun tearDown() {
        Actors.reset()
    }

    @Test
    fun singleArgOnMessageNestedBecomeStacked() {
        val seen = mutableListOf<String>()
        val shooter = actor<ShooterMessage>("shooter") {
            onMessage<SpinUp> { msg -> seen.add("spin" + msg.velocity) }
            onMessage<Stop> {
                becomeStacked {
                    onMessage<SpinUp> { seen.add("ignored") }
                    onMessage<Stop> { unbecome() }
                }
            }
        }
        shooter.tell(SpinUp(2800.0))
        Actors.tick()
        shooter.tell(Stop())
        Actors.tick()
        shooter.tell(SpinUp(100.0))
        Actors.tick()
        assertEquals(listOf("spin2800.0", "ignored"), seen)
        shooter.tell(Stop())
        Actors.tick()
        shooter.tell(SpinUp(3000.0))
        Actors.tick()
        assertEquals(listOf("spin2800.0", "ignored", "spin3000.0"), seen)
    }

    @Test
    fun singleArgOnMessageNestedBecome() {
        val seen = mutableListOf<String>()
        val ref = actor<ShooterMessage>("become") {
            onMessage<Stop> {
                become {
                    onMessage<SpinUp> { msg -> seen.add("after" + msg.velocity) }
                }
            }
        }
        ref.tell(Stop())
        Actors.tick()
        ref.tell(SpinUp(42.0))
        Actors.tick()
        assertEquals(listOf("after42.0"), seen)
    }

    @Test
    fun standaloneBehaviorTable() {
        val seen = mutableListOf<String>()
        val table = behavior<ShooterMessage> {
            onMessage<SpinUp> { msg -> seen.add("spin" + msg.velocity) }
            onMessage<Stop> { seen.add("stop") }
            otherwise { seen.add("other") }
        }
        val ref = Actors.spawn("table", table)
        ref.tell(SpinUp(1.0))
        ref.tell(Stop())
        ref.tell(ShooterMessage())
        Actors.tick()
        assertEquals(listOf("spin1.0", "stop", "other"), seen)
    }

    @Test
    fun builderMixesJavaStyleOn() {
        val seen = mutableListOf<String>()
        val ref = actor<ShooterMessage>("mixed") {
            on(SpinUp::class.java, java.util.function.BiConsumer { _, msg ->
                seen.add("spin" + msg.velocity)
            })
            on(Stop::class.java) { seen.add("stop") }
        }
        ref.tell(SpinUp(2.0))
        ref.tell(Stop())
        Actors.tick()
        assertEquals(listOf("spin2.0", "stop"), seen)
    }

    @Test
    fun spawnChildFromHandlerTable() {
        val seen = mutableListOf<String>()
        var child: ActorRef<ShooterMessage>? = null
        val parent = actor<ShooterMessage>("parent") {
            onMessage<SpinUp> {
                child = spawnChildBehavior<ShooterMessage>("kid") {
                    onMessage<Stop> { seen.add("kid-stop") }
                }
            }
        }
        parent.tell(SpinUp(1.0))
        Actors.tick()
        child!!.tell(Stop())
        Actors.tick()
        assertEquals(listOf("kid-stop"), seen)
    }

    @Test
    fun supervisorDslChildren() {
        val seen = mutableListOf<String>()
        val robot = supervisor<ShooterMessage>("robot") {
            child("shooter") {
                onMessage<SpinUp> { msg -> seen.add("shooter" + msg.velocity) }
                onMessage<Stop> { seen.add("shooter-stop") }
            }
            child("intake") {
                onMessage<SpinUp> { seen.add("intake") }
            }
        }
        Actors.spawn(robot)
        robot.tell("shooter", SpinUp(2800.0))
        Actors.tick()
        Actors.tick()
        assertEquals(listOf("shooter2800.0"), seen)
        assertEquals("shooter", robot.requireChild("shooter").name)
        robot.broadcast(Stop())
        Actors.tick()
        Actors.tick()
        assertEquals(listOf("shooter2800.0", "shooter-stop"), seen)
    }

    @Test
    fun supervisorDslAutoRestartOff() {
        val robot = supervisor<ShooterMessage>("robot") {
            autoRestart = false
            child("shooter") { onMessage<Stop> { } }
        }
        Actors.spawn(robot)
        Actors.stop(robot.requireChild("shooter"))
        Actors.tick()
        Actors.tick()
        assertEquals(0, robot.restarts())
    }

    @Test
    fun requireChildNamesMissingAndKnown() {
        val robot = supervisor<ShooterMessage>("robot") {
            child("shooter") { onMessage<Stop> { } }
            child("intake") { onMessage<Stop> { } }
        }
        val error = assertThrows(IllegalArgumentException::class.java) {
            robot.requireChild("shootr")
        }
        assertTrue(error.message!!.contains("shootr"))
        assertTrue(error.message!!.contains("shooter"))
        assertTrue(error.message!!.contains("intake"))
    }

    @Test
    fun unsuperviseStopsAndForgetsChild() {
        val seen = mutableListOf<String>()
        val robot = supervisor<ShooterMessage>("robot") {
            child("shooter") { onMessage<SpinUp> { seen.add("spin") } }
        }
        Actors.spawn(robot)
        assertTrue(robot.unsupervise("shooter"))
        assertFalse(robot.unsupervise("shooter"))
        assertNull(robot.child("shooter"))
        robot.tell("shooter", SpinUp(1.0))
        Actors.tick()
        Actors.tick()
        assertEquals(emptyList<String>(), seen)
        assertEquals(0, robot.restarts())
    }

    @Test
    fun askWithTimeoutConvenience() {
        val ref = actor<ShooterMessage>("askable") {
            onMessage<Query> { msg -> msg.replyTo.tell(7) }
        }
        val handle = ref.ask(500) { replyTo -> Query(replyTo) }
        Actors.tick()
        Actors.tick()
        assertTrue(handle.isDone)
        assertEquals(7, handle.get())
        assertFalse(handle.isTimedOut)
    }

    @Test
    fun actorsStopByRef() {
        val seen = mutableListOf<String>()
        val ref = actor<ShooterMessage>("stoppable") {
            onMessage<SpinUp> { seen.add("spin") }
        }
        Actors.stop(ref)
        ref.tell(SpinUp(1.0))
        Actors.tick()
        assertEquals(emptyList<String>(), seen)
        assertEquals(1, Actors.deadLetters().size)
    }

    @Test
    fun blankNamesRejectedWithFix() {
        val actorError = assertThrows(IllegalArgumentException::class.java) {
            actor<ShooterMessage>("  ") { onMessage<Stop> { } }
        }
        assertTrue(actorError.message!!.contains("name"))
        assertTrue(actorError.message!!.contains("blank"))
        val childError = assertThrows(IllegalArgumentException::class.java) {
            supervisor<ShooterMessage>("robot") {
                child("") { onMessage<Stop> { } }
            }
        }
        assertTrue(childError.message!!.contains("name"))
    }
}
