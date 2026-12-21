package io.github.eslamasabry.oc.core.model

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModelPriorityTest {
    @AfterTest
    fun reset() {
        ModelPriority.reset()
    }

    @Test
    fun `M-PLUS-001 an empty manager allows every model at the same rank`() {
        val state = ModelPriorityState()
        assertTrue(state.allows("openai", "gpt-4"))
        assertEquals(Int.MAX_VALUE, state.rankOf("openai", "gpt-4"))
        assertEquals(0, state.failureCount("openai", "gpt-4"))
    }

    @Test
    fun `M-PLUS-002 rules rank models in the person's order and disabled rules are skipped`() {
        val state =
            ModelPriorityState()
                .withRule(ModelPriorityRule("anthropic", "claude", enabled = true))
                .withRule(ModelPriorityRule("openai", "gpt-4", enabled = false))
                .withRule(ModelPriorityRule("google", "gemini"))
        assertEquals(0, state.rankOf("anthropic", "claude"))
        assertEquals(1, state.rankOf("openai", "gpt-4"))
        assertEquals(2, state.rankOf("google", "gemini"))
        assertTrue(state.allows("anthropic", "claude"))
        assertFalse(state.allows("openai", "gpt-4"))
        assertTrue(state.allows("unknown", "model"))
    }

    @Test
    fun `M-PLUS-003 moving a rule changes the order and removing drops it`() {
        val base =
            ModelPriorityState()
                .withRule(ModelPriorityRule("a", "1"))
                .withRule(ModelPriorityRule("b", "2"))
                .withRule(ModelPriorityRule("c", "3"))
        val moved = base.withMoved("c", "3", up = true)
        assertEquals(listOf("a", "c", "b"), moved.rules.map { it.providerId })
        val removed = moved.withoutRule("a", "1")
        assertEquals(listOf("c", "b"), removed.rules.map { it.providerId })
    }

    @Test
    fun `M-PLUS-004 repeated failures cool a model down and success clears it`() {
        ModelPriority.replace(ModelPriorityState(failureThreshold = 2))
        ModelPriority.recordFailure("openai", "gpt-4")
        assertFalse(ModelPriority.state().isCoolingDown("openai", "gpt-4"))
        assertEquals(1, ModelPriority.state().failureCount("openai", "gpt-4"))
        ModelPriority.recordFailure("openai", "gpt-4")
        assertTrue(ModelPriority.state().isCoolingDown("openai", "gpt-4"))
        assertFalse(ModelPriority.state().allows("openai", "gpt-4"))
        ModelPriority.recordSuccess("openai", "gpt-4")
        assertTrue(ModelPriority.state().allows("openai", "gpt-4"))
        assertEquals(0, ModelPriority.state().failureCount("openai", "gpt-4"))
    }

    @Test
    fun `M-PLUS-005 clearing cooldowns forgets every failure count`() {
        ModelPriority.replace(ModelPriorityState(failureThreshold = 1))
        ModelPriority.recordFailure("a", "1")
        ModelPriority.recordFailure("b", "2")
        assertTrue(ModelPriority.state().coolingDown.size == 2)
        ModelPriority.clearCooldowns()
        assertTrue(ModelPriority.state().coolingDown.isEmpty())
        assertTrue(ModelPriority.state().failures.isEmpty())
    }
}
