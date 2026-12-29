package com.moge.app.domain.plot

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.log10
import kotlin.math.pow

/**
 * Exact response of real first-order factors (1+j f/fc), with optional differentiators /
 * integrators. More general systems supply measured [frequency, dB, unwrapped degrees].
 * Frequencies, including the reference frequency 1, all use the same unit.
 */
@Serializable
data class BodeSpec(
    val unit: String = "rad/s",
    val gainDb: Double? = null,
    val originOrder: Int = 0,
    val inverting: Boolean = false,
    val zeros: List<Double> = emptyList(),
    val poles: List<Double> = emptyList(),
    val samples: List<List<Double>> = emptyList(),
    val breaks: List<Double> = emptyList(),
    val slopes: List<Double> = emptyList(),
) {
    internal val corners: List<Double> get() =
        if (samples.isEmpty()) (zeros + poles).distinct().sorted() else breaks

    internal fun validate(x: Axis) {
        require(unit == "rad/s" || unit == "Hz") { "频率单位应为 rad/s 或 Hz" }
        val factors = zeros + poles
        require(factors.size <= 12 && breaks.size <= 12 && (factors + breaks).all { it in 1e-11..1e11 }) {
            "转折频率须为正，各组共不超过 12 个"
        }
        if (samples.isEmpty()) {
            require(breaks.isEmpty() && slopes.isEmpty()) { "解析波特图自动计算转折和斜率" }
            require(gainDb != null || originOrder != 0 || factors.isNotEmpty()) { "缺少传递函数参数或 samples" }
            require(originOrder in -8..8 && abs(gainDb ?: 0.0) <= 10000) { "增益或原点阶次超出范围" }
        } else {
            require(gainDb == null && factors.isEmpty() && originOrder == 0 && !inverting) { "采样和解析参数不能混用" }
            require(samples.size in 2..512 && samples.all { it.size == 3 &&
                it[0] in 1e-12..1e12 && abs(it[1]) <= 1e5 && abs(it[2]) <= 1e6 }) {
                "samples 需提供 2～512 组 [正频率,dB,连续相位角度]"
            }
            require(samples.zipWithNext().all { (a, b) -> a[0] < b[0] }) { "采样频率须严格递增" }
            require(breaks.zipWithNext().all { (a, b) -> a < b } &&
                breaks.all { it > samples.first()[0] && it < samples.last()[0] }) { "转折频率须在采样区间内且严格递增" }
            require(slopes.isEmpty() || slopes.size == breaks.size + 1 && slopes.all { abs(it) <= 1e4 }) {
                "每个频段提供一个斜率（dB/dec）或省略 slopes"
            }
        }
        val (lo, hi) = range(x)
        require(lo in 1e-12..1e12 && hi in 1e-12..1e12 && hi / lo >= 1.00001) { "对数轴需要两个递增的正频率" }
        if (samples.isNotEmpty()) require(hi > samples.first()[0] && lo < samples.last()[0]) { "视窗不包含采样点" }
    }

    internal fun range(x: Axis): Pair<Double, Double> {
        if (x.min != null && x.max != null) return x.min to x.max
        if (samples.isNotEmpty()) return samples.first()[0] to samples.last()[0]
        val edges = corners
        return (edges.firstOrNull() ?: 1.0) / 10.0 to (edges.lastOrNull() ?: 1.0) * 10.0
    }

    internal fun at(frequency: Double): BodePoint {
        require(samples.isEmpty() && frequency > 0 && frequency.isFinite())
        var gain = (gainDb ?: 0.0) + 20.0 * originOrder * log10(frequency)
        var phase = originOrder * 90.0 - (if (inverting) 180.0 else 0.0)
        fun factor(corner: Double, sign: Int) {
            val ratio = frequency / corner
            gain += sign * 10.0 * log10(1.0 + ratio * ratio)
            phase += sign * 180.0 / PI * atan(ratio)
        }
        zeros.forEach { factor(it, 1) }
        poles.forEach { factor(it, -1) }
        return BodePoint(frequency, gain, phase)
    }

    internal fun points(x: Axis): List<BodePoint> {
        if (samples.isNotEmpty()) {
            val rows = samples.map { (f, gain, phase) -> BodePoint(f, gain, phase) }
            if (x.min == null || x.max == null) return rows
            // Clip to the viewport *in log-frequency space*. Even a zoom entirely
            // between two measurements must retain the correct local trace and scale.
            val lo = maxOf(x.min, rows.first().frequency)
            val hi = minOf(x.max, rows.last().frequency)
            require(lo < hi)
            fun edge(f: Double): BodePoint {
                val next = rows.indexOfFirst { it.frequency >= f }
                val b = rows[next]
                if (f == b.frequency) return b
                val a = rows[next - 1]
                val t = log10(f / a.frequency) / log10(b.frequency / a.frequency)
                return BodePoint(f, a.gainDb + (b.gainDb - a.gainDb) * t, a.degrees + (b.degrees - a.degrees) * t)
            }
            return listOf(edge(lo)) + rows.filter { it.frequency > lo && it.frequency < hi } + edge(hi)
        }
        val (lo, hi) = range(x)
        val decades = log10(hi / lo)
        val count = (decades * 80).toInt().coerceIn(240, 960)
        // Include the exact corners and endpoints without an accumulated floating-point drift.
        val frequencies = (1 until count).map { lo * 10.0.pow(decades * it / count) }
        return (frequencies + corners.filter { it in lo..hi } + lo + hi).distinct().sorted().map(::at)
    }

    internal fun asymptote(frequency: Double): Double {
        require(samples.isEmpty() && frequency > 0 && frequency.isFinite())
        fun contribution(edges: List<Double>) = edges.sumOf { maxOf(0.0, log10(frequency / it)) }
        return (gainDb ?: 0.0) + 20.0 * (originOrder * log10(frequency) +
            contribution(zeros) - contribution(poles))
    }

    internal fun slopeAt(frequency: Double): Double? {
        if (samples.isNotEmpty()) return slopes.getOrNull(breaks.count { it <= frequency })
        return 20.0 * (originOrder + zeros.count { it <= frequency } - poles.count { it <= frequency })
    }
}

internal data class BodePoint(val frequency: Double, val gainDb: Double, val degrees: Double)
