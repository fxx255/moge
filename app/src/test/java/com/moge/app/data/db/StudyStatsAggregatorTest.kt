package com.moge.app.data.db

import com.moge.app.data.llm.AnswerUsage
import com.moge.app.data.llm.AnswerUsageCodec
import com.moge.app.data.llm.UsageSample
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyStatsAggregatorTest {
    private val window = StudyWindow(StudyPeriod.WEEK, LocalDate.of(2025, 3, 11), ZoneId.of("America/New_York"))
    private fun day(ago: Long) = window.today.minusDays(ago).atStartOfDay(window.zone).toInstant().toEpochMilli()
    private fun stats(vararg usage: StudyUsage) =
        aggregateStudyStats(window, emptyList(), emptyList(), usage.toList())

    private fun usage(label: String, ms: Long, total: AnswerUsage) =
        StudyUsage(label, AnswerUsageCodec.encode(total), ms)

    @Test fun localCalendarWindowsIncludeTodayWithoutLosingAnHourAtDst() {
        assertEquals(day(6), window.startMs)
        assertEquals(day(-1), window.endMs)
        assertEquals(167L, Duration.ofMillis(window.endMs - window.startMs).toHours())
        assertEquals(day(29), window.copy(period = StudyPeriod.MONTH).startMs)
        assertEquals(Long.MIN_VALUE, window.copy(period = StudyPeriod.ALL).startMs)
        val autumn = window.copy(today = LocalDate.of(2025, 11, 4))
        assertEquals(169L, Duration.ofMillis(autumn.endMs - autumn.startMs).toHours())
    }

    @Test fun streakUsesDistinctLocalDaysWithinHalfOpenWindow() {
        fun study(vararg dates: Long) = aggregateStudyStats(window, emptyList(), dates.toList(), emptyList())
        val yesterday = study(day(7), day(6), day(6) + 1, day(2), day(1), day(1) + 100, day(-1))
        assertEquals(3, yesterday.activeDays)
        assertEquals(2, yesterday.streakDays)
        assertEquals(7, study(*(0L..7L).map(::day).toLongArray()).streakDays)
        assertEquals(1, study(day(-1) - 1).streakDays)
        assertEquals(0, study(day(2), day(3)).streakDays)
        assertTrue(stats().empty)
    }

    @Test fun groupsMergeModesByStableCategoryNotDisplayName() {
        val result = aggregateStudyStats(window, listOf(
            StudyGroup("SOLVE", "a", "数学", 2),
            StudyGroup("CHAT", "a", "数学", 2),
            StudyGroup("CHAT", "b", "数学", 1),
            StudyGroup("SOLVE", null, null, 3),
        ), emptyList(), emptyList())
        assertEquals(5L, result.solved)
        assertEquals(3L, result.chats)
        assertEquals(listOf("a", null, "b"), result.categories.map { it.id })
        assertEquals(listOf(4L, 3L, 1L), result.categories.map { it.count })
    }

    @Test fun countsIncludeAllCallsButSpeedIsDurationWeightedAndCacheNotDoubleCounted() {
        val two = AnswerUsage().plus(UsageSample(90, 45, 40)).plus(UsageSample(10, 2, 20))
        val result = stats(
            usage(" V ", 1_000, two),
            usage("V", 3_000, AnswerUsage().plus(UsageSample(10, 5, 40))),
            usage("X", 0, AnswerUsage().plus(UsageSample(5, null, 0))),
            usage("never started", 0, AnswerUsage()),
        )
        assertEquals(listOf("V", "X"), result.models.map { it.label })
        val model = result.models.first()
        assertEquals(UsageCount(3L, false), model.calls)
        assertEquals(UsageCount(110L, false), model.input)
        assertEquals(UsageCount(100L, false), model.output)
        assertEquals(2_000.0, model.averageAnswerMs!!, 0.0)
        assertEquals(25.0, model.tokensPerSecond!!, 0.0)
        assertNull(result.models.last().tokensPerSecond)
        assertEquals(UsageCount(0, false), result.models.last().output)
    }

    @Test fun legacyAndIncompleteRecordsAreLowerBoundsNotEstimatedTotalsOrZero() {
        val partial = AnswerUsage().plus(UsageSample(5, null, 10)).plus(null)
        val prior = AnswerUsage(priorUsageUnknown = true).plus(UsageSample(6, null, 11))
        val model = stats(
            usage("V", 2_000, partial), usage("V", 1_000, prior),
            StudyUsage("V", """{"inputTokens":10,"cachedInputTokens":5,"outputTokens":14}""", 4000),
            StudyUsage("V", """{"outputTokens":-77}""", -3),
            usage("V", 500, AnswerUsage().plus(UsageSample(1, null, 2))),
        ).models.single()
        assertEquals(UsageCount(6, true), model.calls)
        assertEquals(UsageCount(22, true), model.input)
        assertEquals(UsageCount(37, true), model.output)
        assertEquals(4.0, model.tokensPerSecond!!, 0.0)
        assertEquals(1875.0, model.averageAnswerMs!!, 0.0)
    }

    @Test fun malformedAndFutureVersionsNeverBecomeLegacySamples() {
        val model = stats(
            StudyUsage("", "{", 0),
            StudyUsage("", """{"scope":"answer","version":2,"inputTokens":123}""", 0),
            StudyUsage("", """{"inputTokens":-90,"outputTokens":{}}""", -1),
            StudyUsage("", "", 0),
        ).models.single()
        assertEquals(UsageCount(4, true), model.calls)
        assertEquals(UsageCount(null, true), model.input)
        assertEquals(UsageCount(null, true), model.output)
        assertNull(model.averageAnswerMs)
        assertNull(model.tokensPerSecond)
    }

    @Test fun tokenSumsSaturateWithoutWrapping() {
        val total = AnswerUsage().plus(UsageSample(Long.MAX_VALUE, null, 2))
        val model = stats(usage("V", 1, total), usage("V", 1, total)).models.single()
        assertEquals(UsageCount(Long.MAX_VALUE, true), model.input)
        assertEquals(UsageCount(4, false), model.output)
    }
}
