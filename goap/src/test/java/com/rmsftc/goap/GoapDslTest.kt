package com.rmsftc.goap

import com.rmsftc.goap.agent.GoapAgentImpl
import com.rmsftc.goap.core.Fact
import com.rmsftc.goap.planner.AStarPlanner
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GoapDslTest {
    companion object {
        val HAS: Fact<Boolean> = Fact.of(false)
        val AT_SPEED: Fact<Boolean> = Fact.of(false)
        val SCORED: Fact<Int> = Fact.of(0)
        val DISTANCE: Fact<Double> = Fact.of(0.0)
    }

    @Test
    fun worldStateDsl() {
        val state = worldState {
            HAS to true
            set(SCORED, 2)
        }
        assertEquals(true, state.get(HAS))
        assertEquals(2, state.get(SCORED))
        assertEquals(false, state.get(AT_SPEED))
    }

    @Test
    fun actionAndGoalDslPlanAndExecute() {
        var has = false
        var speed = false
        var scored = 0
        val ends = mutableListOf<Boolean>()
        val collect = goapAction("collect") {
            requires(HAS, false)
            effect(HAS, true)
            cost(3.0)
            perform { has = true }
            doneWhen { has }
            onEnd { finished -> ends.add(finished) }
        }
        val spinUp = goapAction("spinUp") {
            effect(AT_SPEED, true)
            cost { state -> state.get(DISTANCE) } // dynamic cost
            perform { speed = true }
            doneWhen { speed }
        }
        val shoot = goapAction("shoot") {
            requires(HAS, true)
            requires(AT_SPEED, true)
            effect(SCORED, 1)
            cost(1.0)
            perform { scored = 1 }
            doneWhen { scored == 1 }
        }
        val goal = goapGoal("score") {
            state { SCORED to 1 }
            priority(2.0)
            maxCost(30.0)
            activeWhen { true }
        }
        assertEquals("score", goal.name)
        assertEquals(2.0, goal.priority)
        assertEquals(30.0, goal.maxCost)

        val plan = AStarPlanner().plan(
            worldState { DISTANCE to 1.0 }, goal.state,
            listOf(collect, spinUp, shoot), goal.maxCost
        )
        assertEquals(3, plan.size)
        assertEquals("shoot", plan[2].name)

        val agent = GoapAgentImpl(
            { worldState { HAS to has; AT_SPEED to speed; SCORED to scored } },
            listOf(goal), listOf(collect, spinUp, shoot)
        )
        repeat(10) { if (!agent.goalReached()) agent.tick() }
        assertTrue(agent.goalReached())
        assertEquals(1, agent.replans())
        assertEquals(listOf(true), ends)
    }

    @Test
    fun dslCostValidation() {
        assertThrows(IllegalArgumentException::class.java) {
            goapAction("bad") { cost(-1.0) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            goapGoal("bad") {
                state { SCORED to 1 }
                maxCost(-1.0)
            }
        }
    }
}
