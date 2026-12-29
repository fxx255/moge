package com.moge.app.domain.plot

import kotlinx.serialization.Serializable

@Serializable
data class TimingSignal(
    val name: String,
    val levels: String = "",
    val values: List<String> = emptyList(),
) {
    internal val size: Int get() = if (values.isEmpty()) levels.length else values.size

    /** Merge adjacent identical bus words so a held value never looks like a transition. */
    internal fun runs(): List<TimingRun> = buildList {
        var start = 0
        while (start < values.size) {
            var end = start + 1
            while (end < values.size && values[end] == values[start]) end++
            add(TimingRun(start, end, values[start]))
            start = end
        }
    }
}

internal data class TimingRun(val start: Int, val end: Int, val value: String)

@Serializable
data class TimingMarker(val index: Int, val label: String, val signal: String? = null)

@Serializable
data class TimingSpec(
    val step: Double = 1.0,
    val unit: String = "ns",
    val signals: List<TimingSignal>,
    val markers: List<TimingMarker> = emptyList(),
) {
    internal val steps: Int get() = signals.first().size

    internal fun validate() {
        require(step in 1e-12..1e12 && unit.isShortLabel(8)) { "时间步长必须为正，时间单位最多 8 字" }
        require(signals.size in 1..10 && signals.map { it.name }.distinct().size == signals.size) {
            "时序图需要 1～10 路名称不同的信号"
        }
        require(steps in 2..32 && signals.all { it.size == steps }) { "各路长度必须相同，每路 2～32 拍" }
        for (lane in signals) {
            require(lane.name.isShortLabel(14)) { "信号名称需为 1～14 字的单行文字" }
            require(lane.levels.isEmpty() != lane.values.isEmpty()) { "每路需在 levels 和 values 中二选一" }
            require(lane.levels.all { it in "01XZxz" }) { "电平仅支持 0、1、X 和 Z" }
            require(lane.values.all { it.isShortLabel(12) }) { "总线数据需为 1～12 字的单行文字" }
        }
        require(markers.size <= 8 && markers.map { it.index }.distinct().size == markers.size) {
            "最多标注 8 个不同时刻"
        }
        for (marker in markers) {
            require(marker.index in 0..steps && marker.label.isShortLabel(20)) { "时刻标注越界或过长" }
            val name = marker.signal ?: continue
            val lane = signals.firstOrNull { it.name == name } ?: error("找不到指定跳变信号")
            val edge = marker.index
            require(edge in 1 until lane.levels.length &&
                lane.levels.substring(edge - 1, edge + 1) in listOf("01", "10")) { "标注的信号在该时刻没有确定的跳变沿" }
        }
    }

    private fun String.isShortLabel(limit: Int) = isNotBlank() && length <= limit && none { it.isISOControl() }
}
