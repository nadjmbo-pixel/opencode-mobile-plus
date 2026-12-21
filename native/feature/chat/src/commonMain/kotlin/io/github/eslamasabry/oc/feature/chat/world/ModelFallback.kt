package io.github.eslamasabry.oc.feature.chat.world

import io.github.eslamasabry.oc.core.model.ModelPriority
import io.github.eslamasabry.oc.engine.transcript.state.FooterRow
import io.github.eslamasabry.oc.engine.transcript.state.TranscriptRow
import io.github.eslamasabry.oc.feature.chat.presentation.ReplyBlock

/** Picks a replacement model when a chat's chosen model is no longer listed on the server. */
public object ModelFallback {
    /** Models that already answered in this chat, newest first (null timestamps last), without repeats. */
    public fun answered(rows: Iterable<TranscriptRow>): List<ModelKey> =
        rows
            .asSequence()
            .filterIsInstance<FooterRow>()
            .filter { !it.failed && !it.stopped }
            .mapNotNull { row ->
                val provider = row.providerId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val model = row.modelId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                ModelKey(provider, model) to row.createdMs
            }
            .sortedWith(
                compareByDescending<Pair<ModelKey, Long?>> { it.second != null }
                    .thenByDescending { it.second }
            )
            .map { it.first }
            .distinct()
            .toList()

    /** Models refused for regional/country reasons in this chat. */
    public fun refused(rows: Iterable<TranscriptRow>): Set<ModelKey> =
        rows
            .asSequence()
            .filterIsInstance<FooterRow>()
            .filter { it.failed && ReplyBlock.of(it.reason) == ReplyBlock.CountryRefusal }
            .mapNotNull { row ->
                val provider = row.providerId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val model = row.modelId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                ModelKey(provider, model)
            }
            .toSet()

    /** Picks a usable replacement for [gone], preferring an answered model before same-provider fallback. */
    public fun pick(
        gone: ModelKey?,
        answered: List<ModelKey>,
        models: List<ComposerModel>,
        refused: Set<ModelKey> = emptySet(),
    ): ComposerModel? {
        val priority = ModelPriority.state()
        val listed = models.filter { it.enabled && ModelKey(it.providerId, it.modelId) !in refused }
        // The person's Model Manager can disable a model or let it cool down after repeated
        // failures; if that leaves nothing at all, the list stays usable rather than empty.
        val allowed = listed.filter { priority.allows(it.providerId, it.modelId) }
        val enabled = allowed.ifEmpty { listed }
        // Among answered models, the person's fallback order wins; unlisted models keep their
        // newest-first order (stable sort).
        val fromAnswered =
            answered
                .filter { it != gone && it !in refused }
                .sortedBy { priority.rankOf(it.providerId, it.modelId) }
                .firstNotNullOfOrNull { key ->
                    enabled.firstOrNull { it.providerId == key.providerId && it.modelId == key.modelId }
                }
        if (fromAnswered != null) return fromAnswered
        // The gone model's provider first, in priority order.
        val sameProvider =
            gone?.let { g ->
                enabled
                    .filter { it.providerId == g.providerId && it.modelId != g.modelId }
                    .sortedBy { priority.rankOf(it.providerId, it.modelId) }
                    .firstOrNull()
            }
        if (sameProvider != null) return sameProvider
        // Cross-provider auto fallback happens only for models the person explicitly put in their
        // Model Manager priority list (never a provider they did not choose).
        return gone?.let { _ ->
            enabled
                .filter { priority.rankOf(it.providerId, it.modelId) != Int.MAX_VALUE }
                .sortedBy { priority.rankOf(it.providerId, it.modelId) }
                .firstOrNull()
        } ?: enabled.sortedBy { priority.rankOf(it.providerId, it.modelId) }.firstOrNull { priority.rankOf(it.providerId, it.modelId) != Int.MAX_VALUE }
    }
}
