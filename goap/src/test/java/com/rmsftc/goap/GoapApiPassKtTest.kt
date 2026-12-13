package com.rmsftc.goap

import com.rmsftc.goap.core.WorldState
import com.rmsftc.goap.planner.AStarPlanner
import com.rmsftc.goap.planner.PlanResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** User-API pass, Kotlin side: named facts, direct goal facts, shortcuts. */
class GoapApiPassKtTest {
    companion object {
        val HAS_POLLEN = flag("hasPollen")
        val SCORED = integerFact("scored", 0)
        val DISTANCE = numberFact("distanceToGoal", 0.0)
    }

    @Test
    fun namedFactsInternedInKotlin() {
        assertSame(HAS_POLLEN, flag("hasPollen"))
        assertSame(SCORED, integerFact("scored", 0))
        assertEquals("hasPollen", HAS_POLLEN.name)
        assertEquals(
            "{hasPollen=true}",
            WorldState.empty().withTrue(HAS_POLLEN).toString()
        )
    }

    @Test
    fun goalFactsSetDirectlyInBlock() {
        // The spec form: no state { } wrapper needed.
        val goal = goapGoal("score") {
            SCORED to 1
            priority(2.0)
            maxCost(30.0)
        }
        assertEquals(1, goal.state.get(SCORED))
        assertEquals(2.0, goal.priority, 1e-9)
        assertEquals(30.0, goal.maxCost, 1e-9)

        val mixed = goapGoal("mixed") {
            setTrue(HAS_POLLEN)
            set(SCORED, 2)
            state { DISTANCE to 1.5 }
        }
        assertEquals(true, mixed.state.get(HAS_POLLEN))
        assertEquals(2, mixed.state.get(SCORED))
        assertEquals(1.5, mixed.state.get(DISTANCE), 1e-9)
    }

    @Test
    fun requiresTrueEffectTrueDsl() {
        val collect = goapAction("collect") {
            requiresFalse(HAS_POLLEN)
            effectTrue(HAS_POLLEN)
            cost(3.0)
        }
        val shoot = goapAction("shoot") {
            requiresTrue(HAS_POLLEN)
            effect(SCORED, 1)
            effectFalse(HAS_POLLEN)
            cost(1.0)
        }
        val goal = goapGoal("score") { SCORED to 1 }
        val result = AStarPlanner().planWithDiagnostics(
            WorldState.empty(), goal.state, listOf(collect, shoot)
        )
        assertEquals(PlanResult.Status.FOUND, result.status)
        assertEquals(listOf("collect", "shoot"), result.actions.map { it.name })
        assertEquals(4.0, result.totalCost, 1e-9)
    }

    @Test
    fun diagnosticsExplainMissingFact() {
        val shoot = goapAction("shoot") {
            requiresTrue(HAS_POLLEN)
            effect(SCORED, 1)
        }
        val start = worldState { setFalse(HAS_POLLEN) }
        val result = AStarPlanner().planWithDiagnostics(
            start, worldState { SCORED to 1 }, listOf(shoot)
        )
        assertTrue(result.isUnreachable)
        assertTrue(result.explanation.contains("hasPollen=true"), result.explanation)
        assertTrue(result.explanation.contains("Check action effects"), result.explanation)
    }
}
