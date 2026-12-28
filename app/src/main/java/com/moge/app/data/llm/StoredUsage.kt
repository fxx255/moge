package com.moge.app.data.llm

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Pre-v1 history stored only the last raw sample, not an answer-wide total. */
internal fun legacyUsageSample(raw: String): UsageSample? {
    if (raw.isBlank()) return null
    val obj = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
    if ("scope" in obj) return null
    fun field(name: String) = (obj[name] as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 }
    val sample = UsageSample(field("inputTokens"), field("cachedInputTokens"), field("outputTokens"))
    return sample.takeIf { it.inputTokens != null || it.cachedInputTokens != null || it.outputTokens != null }
}

internal fun AnswerUsage.timedOutputTokens(durationMs: Long): Long? {
    if (durationMs <= 0 || requestCount <= 0 || priorUsageUnknown || outputSamples != requestCount) return null
    return outputTokens?.takeIf { it >= 0 }
}
