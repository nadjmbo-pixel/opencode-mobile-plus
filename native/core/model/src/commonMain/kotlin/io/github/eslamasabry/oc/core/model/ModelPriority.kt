package io.github.eslamasabry.oc.core.model

/** One entry of the person's fallback order: lower rank (earlier in the list) is tried first. */
public data class ModelPriorityRule(
    public val providerId: String,
    public val modelId: String,
    public val enabled: Boolean = true,
)

/**
 * The smart model manager's state: the fallback priority order, how many times a model failed in
 * a row, and which models are cooling down after reaching [failureThreshold]. Rules are explicit
 * data set by the person (Model Manager screen); nothing here talks to a provider or invents one.
 */
public data class ModelPriorityState(
    public val rules: List<ModelPriorityRule> = emptyList(),
    public val failures: Map<String, Int> = emptyMap(),
    public val coolingDown: Set<String> = emptySet(),
    public val failureThreshold: Int = 2,
) {
    /** The key used in [failures] and [coolingDown]; a separator no provider or model id holds. */
    public fun keyOf(providerId: String, modelId: String): String = "$providerId\u0000$modelId"

    public fun ruleFor(providerId: String, modelId: String): ModelPriorityRule? =
        rules.firstOrNull { it.providerId == providerId && it.modelId == modelId }

    /** Rank in the fallback order, or [Int.MAX_VALUE] when the model is not listed. */
    public fun rankOf(providerId: String, modelId: String): Int {
        val index = rules.indexOfFirst { it.providerId == providerId && it.modelId == modelId }
        return if (index < 0) Int.MAX_VALUE else index
    }

    public fun isCoolingDown(providerId: String, modelId: String): Boolean =
        keyOf(providerId, modelId) in coolingDown

    /** False when the person disabled the rule or the model is cooling down; true otherwise. */
    public fun allows(providerId: String, modelId: String): Boolean =
        !isCoolingDown(providerId, modelId) && ruleFor(providerId, modelId)?.enabled != false

    public fun failureCount(providerId: String, modelId: String): Int =
        failures[keyOf(providerId, modelId)] ?: 0

    /** Adds a rule at the end; an existing rule for the same model is replaced in place. */
    public fun withRule(rule: ModelPriorityRule): ModelPriorityState {
        val index = rules.indexOfFirst { it.providerId == rule.providerId && it.modelId == rule.modelId }
        val next =
            if (index < 0) rules + rule
            else rules.toMutableList().also { it[index] = rule }
        return copy(rules = next)
    }

    public fun withoutRule(providerId: String, modelId: String): ModelPriorityState =
        copy(
            rules = rules.filterNot { it.providerId == providerId && it.modelId == modelId },
        )

    public fun withMoved(providerId: String, modelId: String, up: Boolean): ModelPriorityState {
        val index = rules.indexOfFirst { it.providerId == providerId && it.modelId == modelId }
        if (index < 0) return this
        val target = if (up) index - 1 else index + 1
        if (target !in rules.indices) return this
        val next = rules.toMutableList()
        val item = next.removeAt(index)
        next.add(target, item)
        return copy(rules = next)
    }
}

/**
 * The one in-process Model Priority state the chat fallback reads. It is a plain holder with
 * volatile snapshot replacement, so common code needs no coroutines and a reader never sees a
 * half-updated list. The Android layer loads/saves it through the Model Manager screen.
 */
public object ModelPriority {
    @Volatile private var current: ModelPriorityState = ModelPriorityState()

    public fun state(): ModelPriorityState = current

    public fun replace(state: ModelPriorityState) {
        current = state
    }

    public fun reset() {
        current = ModelPriorityState()
    }

    public fun recordFailure(providerId: String, modelId: String): ModelPriorityState {
        val old = current
        val key = old.keyOf(providerId, modelId)
        val count = (old.failures[key] ?: 0) + 1
        val cool =
            if (count >= old.failureThreshold.coerceAtLeast(1)) old.coolingDown + key else old.coolingDown
        val next = old.copy(failures = old.failures + (key to count), coolingDown = cool)
        current = next
        return next
    }

    public fun recordSuccess(providerId: String, modelId: String): ModelPriorityState {
        val old = current
        val key = old.keyOf(providerId, modelId)
        val next =
            old.copy(
                failures = old.failures - key,
                coolingDown = old.coolingDown - key,
            )
        current = next
        return next
    }

    public fun clearCooldowns(): ModelPriorityState {
        val next = current.copy(failures = emptyMap(), coolingDown = emptySet())
        current = next
        return next
    }
}
