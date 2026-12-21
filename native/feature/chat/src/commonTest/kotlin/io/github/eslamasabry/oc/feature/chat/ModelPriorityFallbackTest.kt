package io.github.eslamasabry.oc.feature.chat

import io.github.eslamasabry.oc.core.model.ModelPriority
import io.github.eslamasabry.oc.core.model.ModelPriorityRule
import io.github.eslamasabry.oc.core.model.ModelPriorityState
import io.github.eslamasabry.oc.feature.chat.world.ComposerModel
import io.github.eslamasabry.oc.feature.chat.world.ModelFallback
import io.github.eslamasabry.oc.feature.chat.world.ModelKey
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ModelPriorityFallbackTest {
    private fun model(provider: String, id: String, enabled: Boolean = true) =
        ComposerModel(provider, id, id, supportsAttachments = false, enabled = enabled)

    @AfterTest
    fun reset() {
        ModelPriority.reset()
    }

    @Test
    fun `M-PLUS-006 the person's fallback order picks which answered model replaces a gone one`() {
        val models = listOf(model("a", "m1"), model("b", "m2"), model("c", "m3"))
        val answered = listOf(ModelKey("a", "m1"), ModelKey("b", "m2"), ModelKey("c", "m3"))
        ModelPriority.replace(
            ModelPriorityState(
                rules =
                    listOf(
                        ModelPriorityRule("b", "m2"),
                        ModelPriorityRule("a", "m1"),
                        ModelPriorityRule("c", "m3"),
                    )
            )
        )
        val picked =
            ModelFallback.pick(ModelKey("d", "gone"), answered, models)
        assertEquals("m2", picked?.modelId)
    }

    @Test
    fun `M-PLUS-007 disabled and cooling-down rules are skipped unless nothing else is left`() {
        val models = listOf(model("a", "m1"), model("b", "m2"))
        ModelPriority.replace(
            ModelPriorityState(
                rules = listOf(ModelPriorityRule("a", "m1", enabled = false), ModelPriorityRule("b", "m2")),
                coolingDown = setOf("b\u0000m2"),
            )
        )
        // Both preferred rows are unavailable, so the list stays usable instead of returning null.
        assertEquals(
            "m1",
            ModelFallback.pick(ModelKey("a", "gone"), emptyList(), models)?.modelId,
        )
    }

    @Test
    fun `M-PLUS-008 cross-provider fallback only uses models listed in the manager`() {
        val models = listOf(model("other", "o1"), model("prov", "off", enabled = false))
        val gone = ModelKey("prov", "gone")
        ModelPriority.reset()
        assertNull(ModelFallback.pick(gone, emptyList(), models))
        ModelPriority.replace(ModelPriorityState(rules = listOf(ModelPriorityRule("other", "o1"))))
        assertEquals("o1", ModelFallback.pick(gone, emptyList(), models)?.modelId)
    }
}
