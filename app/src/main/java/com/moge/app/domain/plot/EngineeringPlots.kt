package com.moge.app.domain.plot

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.hypot

/** The shaded region is open at its finite edges, in Re(s) or |z|. */
@Serializable
data class ConvergenceRegion(val min: Double? = null, val max: Double? = null)

@Serializable
data class PoleZeroSpec(
    val domain: String,
    val zeros: List<List<Double>> = emptyList(),
    val poles: List<List<Double>> = emptyList(),
    val roc: ConvergenceRegion? = null,
) {
    internal fun validate() {
        require(domain == "s" || domain == "z") { "domain 需为 s 或 z" }
        require(zeros.size + poles.size in 1..64) { "零点与极点总数需为 1～64" }
        require((zeros + poles).all { pair -> pair.size == 2 && pair.all { abs(it) <= 1e12 } }) {
            "零点和极点使用有限的 [实部,虚部] 对"
        }
        val region = roc ?: return
        val edges = listOfNotNull(region.min, region.max)
        require(edges.isNotEmpty() && edges.all { abs(it) <= 1e12 }) { "请提供 ROC 的有限边界" }
        require(region.min == null || region.max == null || region.min < region.max) { "ROC 下界必须小于上界" }
        if (domain == "z") require(edges.all { it >= 0.0 } && region.max != 0.0) { "z 域 ROC 半径无效" }
        require(poles.none { (real, imag) ->
            val x = if (domain == "z") hypot(real, imag) else real
            fun interior(distance: Double) = distance > 1e-9 * maxOf(abs(x), 1e-12)
            (region.min == null || interior(x - region.min)) && (region.max == null || interior(region.max - x))
        }) { "收敛域内部不能包含极点；请将极点置于边界或域外" }
    }

    internal fun extent(): Double {
        val roots = (zeros + poles).maxOf { maxOf(abs(it[0]), abs(it[1])) }
        val bound = listOfNotNull(roc?.min, roc?.max).maxOfOrNull { abs(it) } ?: 0.0
        val radius = maxOf(roots, bound, if (domain == "z") 1.0 else 0.0)
        return if (radius < 1e-12) 1.0 else 1.26 * radius
    }
}

internal val PlotSpec.isEngineering: Boolean
    get() = poleZero != null || bode != null || timing != null

/** Keep incompatible chart families and ignored user settings out of a saved spec. */
internal fun PlotSpec.validateEngineering(): PlotSpec {
    require(listOfNotNull(poleZero, bode, timing).size == 1 && series.isEmpty() && polar == null &&
        voronoi == null && markAreas.isEmpty() && markLines.isEmpty() && shades.isEmpty() && !legend && !equalAspect) {
        "poleZero、bode、timing 分别是独立图种，不能混用其它图元"
    }
    require(title.length <= 80 && title.none { it.isISOControl() }) { "图标题需为不超过 80 字的单行文字" }
    require(widthPx == 960 && heightPx == 560) { "画布尺寸由客户端自动设置" }
    for (axis in listOf(x, y)) {
        if (axis == Axis()) continue
        require(timing == null && axis.copy(min = null, max = null, fixed = false) == Axis()) {
            "仅零极点图和波特图支持设置 x、y 上下界"
        }
        val lo = requireNotNull(axis.min)
        val hi = requireNotNull(axis.max)
        val scale = maxOf(abs(lo), abs(hi))
        // Keep distinct grid ticks and sub-pixel precision after projection even
        // for a very narrow user-defined window far from the origin.
        require(scale <= 1e13 && hi - lo >= maxOf(1e-12, scale * 1e-10)) { "坐标范围无效" }
    }
    poleZero?.let { plane ->
        plane.validate()
        val extent = plane.extent()
        val w = (x.max ?: extent) - (x.min ?: -extent)
        val h = (y.max ?: extent) - (y.min ?: -extent)
        // Neither axis may collapse to a sub-pixel strip after equal-unit projection.
        require(w / h in .05..20.0) { "复平面横纵跨度相差过大，请调整坐标范围" }
    }
    bode?.validate(x)
    timing?.validate()
    return this
}
