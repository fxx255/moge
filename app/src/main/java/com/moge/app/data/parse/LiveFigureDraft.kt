package com.moge.app.data.parse

import kotlinx.serialization.json.JsonObject

/**
 * An in-memory view of a tool slot (one-based, like [[FIGURE:n]]).
 * completed means the original, unrepaired arguments passed tool validation.
 * Only the ordinary rendering pipeline can produce a persisted figure.
 */
data class LiveFigureDraft(
    val figureId: Int,
    val type: String,
    val partialSpec: JsonObject,
    val completed: Boolean = false,
)
