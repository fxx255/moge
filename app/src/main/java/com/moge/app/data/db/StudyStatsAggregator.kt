package com.moge.app.data.db

import com.moge.app.data.llm.AnswerUsage
import com.moge.app.data.llm.AnswerUsageCodec
import com.moge.app.data.llm.legacyUsageSample
import com.moge.app.data.llm.timedOutputTokens
import com.moge.app.domain.ConversationMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class StudyGroup(val mode: String, val categoryId: String?, val categoryName: String?, val conversations: Long)
data class StudyUsage(val model: String, val usageJson: String, val durationMs: Long)

internal enum class StudyPeriod(val days: Long?) { WEEK(7), MONTH(30), ALL(null) }

/** Calendar days in the reader's zone, not rolling 24-hour intervals. */
internal data class StudyWindow(val period: StudyPeriod, val today: LocalDate, val zone: ZoneId) {
    val startMs = period.days?.let { today.minusDays(it - 1).atStartOfDay(zone).toInstant().toEpochMilli() }
        ?: Long.MIN_VALUE
    val endMs = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
}

internal data class StudyCategory(val id: String?, val name: String?, val count: Long)
internal data class UsageCount(val value: Long?, val partial: Boolean)
internal data class ModelStudyStats(
    val label: String,
    val calls: UsageCount,
    val input: UsageCount,
    val output: UsageCount,
    val averageAnswerMs: Double?,
    val tokensPerSecond: Double?,
)

internal data class StudyStats(
    val solved: Long,
    val chats: Long,
    val streakDays: Int,
    val activeDays: Int,
    val categories: List<StudyCategory>,
    val models: List<ModelStudyStats>,
) {
    val empty get() = solved == 0L && chats == 0L && models.isEmpty()
}

internal fun aggregateStudyStats(
    window: StudyWindow, groups: List<StudyGroup>, times: List<Long>, usage: List<StudyUsage>,
): StudyStats {
    val days = times.asSequence().filter { it >= window.startMs && it < window.endMs }
        .map { Instant.ofEpochMilli(it).atZone(window.zone).toLocalDate() }.toSet()
    // An unfinished day does not break yesterday's streak.
    var cursor = if (window.today in days) window.today else window.today.minusDays(1)
    var streak = 0
    while (cursor in days) {
        streak++
        cursor = cursor.minusDays(1)
    }
    val categories = groups.groupBy { it.categoryId }.map { (id, rows) ->
        StudyCategory(id, rows.first().categoryName, rows.sumOf { it.conversations })
    }.sortedWith(compareByDescending<StudyCategory> { it.count }.thenBy { it.name }.thenBy { it.id })
    val models = mutableMapOf<String, ModelCounter>()
    for (row in usage) {
        val total = if (row.usageJson.isBlank()) null else AnswerUsageCodec.decode(row.usageJson)
        if (total != null && total.requestCount <= 0 && !total.priorUsageUnknown) continue
        models.getOrPut(row.model.trim()) { ModelCounter() }.record(row, total)
    }
    val chats = groups.filter { it.mode == ConversationMode.CHAT.name }.sumOf { it.conversations }
    return StudyStats(
        solved = groups.sumOf { it.conversations } - chats, chats = chats,
        streakDays = streak, activeDays = days.size, categories = categories,
        models = models.map { (key, value) -> value.stats(key) }
            .sortedWith(compareByDescending<ModelStudyStats> { it.calls.value }.thenBy { it.label }),
    )
}

/** Unknown samples are not zeros. Saturate malformed or oversized totals instead of wrapping. */
private class UsageCounter {
    private var value: Long? = null
    private var partial = false

    fun add(amount: Long?, complete: Boolean) {
        if (!complete || amount == null || amount < 0L) partial = true
        if (amount == null || amount < 0L) return
        val previous = value ?: 0L
        if (amount > Long.MAX_VALUE - previous) {
            value = Long.MAX_VALUE
            partial = true
        } else value = previous + amount
    }

    fun result() = UsageCount(value, partial)
}

private class ModelCounter {
    private val calls = UsageCounter()
    private val input = UsageCounter()
    private val output = UsageCounter()
    private var timeMs = 0.0
    private var answersWithTime = 0
    private var timedTokens = 0.0
    private var timedMs = 0.0

    fun record(row: StudyUsage, total: AnswerUsage?) {
        val legacy = if (total == null) legacyUsageSample(row.usageJson) else null
        val count = total?.requestCount?.takeIf { it > 0 }
        val complete = total != null && count != null && !total.priorUsageUnknown
        // An older answer without a request count proves at least one call, no more.
        calls.add(count?.toLong() ?: 1L, complete)
        input.add(total?.inputTokens ?: legacy?.inputTokens, complete && total?.inputSamples == count)
        output.add(total?.outputTokens ?: legacy?.outputTokens, complete && total?.outputSamples == count)
        if (row.durationMs > 0) {
            timeMs += row.durationMs
            answersWithTime++
        }
        // A speed is meaningful only when both numerator and denominator cover the
        // same answers. Never mix partial token samples with full durations.
        total?.timedOutputTokens(row.durationMs)?.let {
            timedMs += row.durationMs
            timedTokens += it
        }
    }

    fun stats(label: String) = ModelStudyStats(
        label, calls.result(), input.result(), output.result(),
        if (answersWithTime == 0) null else timeMs / answersWithTime,
        if (timedMs == 0.0) null else 1000 * timedTokens / timedMs,
    )
}
