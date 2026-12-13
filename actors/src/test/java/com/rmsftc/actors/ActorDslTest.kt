package com.rmsftc.actors

import com.rmsftc.actors.behavior.actor
import com.rmsftc.actors.behavior.become
import com.rmsftc.actors.behavior.becomeStacked
import com.rmsftc.actors.behavior.onMessage
import com.rmsftc.actors.behavior.otherwise
import com.rmsftc.actors.core.Actors
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ActorDslTest {
    open class Msg
    class Add(val value: Int) : Msg()
    class Stop : Msg()
    class Stack : Msg()

    @AfterEach
    fun tearDown() {
        Actors.reset()
    }

    @Test
    fun actorDslDispatchOtherwiseAndBecome() {
        val seen = mutableListOf<String>()
        val ref = actor<Msg>("dsl") {
            onMessage<Msg, Add> { msg -> seen.add("add" + msg.value) }
            onMessage<Msg, Stop> {
                become {
                    onMessage<Msg, Add> { msg -> seen.add("stopped-add" + msg.value) }
                }
            }
            otherwise { seen.add("other") }
        }
        ref.tell(Add(2))
        ref.tell(Msg())
        Actors.tick()
        assertEquals(listOf("add2", "other"), seen)
        ref.tell(Stop())
        Actors.tick()
        ref.tell(Add(3))
        Actors.tick()
        assertEquals(listOf("add2", "other", "stopped-add3"), seen)
    }

    @Test
    fun actorDslBecomeStackedAndUnbecome() {
        val seen = mutableListOf<String>()
        val ref = actor<Msg>("dsl-stacked") {
            onMessage<Msg, Add> { msg -> seen.add("base" + msg.value) }
            onMessage<Msg, Stack> {
                becomeStacked {
                    onMessage<Msg, Add> { msg ->
                        seen.add("stacked" + msg.value)
                        unbecome()
                    }
                }
            }
        }
        ref.tell(Stack())
        ref.tell(Add(1))
        ref.tell(Add(2))
        Actors.tick()
        assertEquals(listOf("stacked1", "base2"), seen)
    }
}
