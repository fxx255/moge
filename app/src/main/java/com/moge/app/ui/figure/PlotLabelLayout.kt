package com.moge.app.ui.figure

/** 标签片段：要么是交给 JLatexMath 的公式（[latex]），要么是直接画的普通文字（[text]）。 */
internal data class LabelPiece(val text: String = "", val latex: String? = null)

/**
 * 一段标签的落位方案（由 [planLabelLayout] 纯函数算出）。
 *
 * @param keepCount 实际画出的前几个片段（0 表示一个片段都放不下）
 * @param startX    第一个片段的起点（已夹在 [leftLimit]..[rightLimit] 内）
 * @param truncated 是否被截断（调用方据此在末尾补省略号）
 * @param visible    是否有任何内容可画（false 时调用方直接跳过）
 */
internal data class LabelPlan(
    val keepCount: Int,
    val startX: Float,
    val truncated: Boolean,
    val visible: Boolean,
)

/**
 * 规划一段标签的落位：**把内容收进 `[leftLimit, rightLimit]`**，装不下就截断。
 *
 * 抽成纯函数的原因：这里全是几何决策，与绘图 API 无关，可以精确单测；
 * 而真机之外的环境（Robolectric）`Paint.measureText` 每字符恒返回 1px，
 * 根本量不出真实宽度 ⇒ 任何基于像素的断言都是假绿。
 *
 * 规则（按优先级）：
 * 1. 全部片段都装得下 → 原样画，起点按 [alignCenter] 居中或取 [anchorX]，
 *    随后把整体夹进边界（先贴左，再贴右）；
 * 2. 装不下 → 从左往右保留能装下的片段，**给省略号留出宽度**；
 * 3. 连一个片段 + 省略号都放不下 → 只画省略号；
 * 4. 边界无效（right ≤ left）→ 视为不可见，调用方跳过（防止画到奇怪的位置）。
 */
internal fun planLabelLayout(
    widths: List<Float>,
    gap: Float,
    ellipsisWidth: Float,
    anchorX: Float,
    alignCenter: Boolean,
    leftLimit: Float,
    rightLimit: Float,
): LabelPlan {
    if (widths.isEmpty()) return LabelPlan(0, anchorX, truncated = false, visible = false)
    val available = rightLimit - leftLimit
    if (available <= 0f) return LabelPlan(0, anchorX, truncated = false, visible = false)

    val fullWidth = widths.sum() + gap * (widths.size - 1)
    var keepCount = widths.size
    var total = fullWidth
    var truncated = false
    if (fullWidth > available) {
        truncated = true
        var acc = 0f
        var keep = 0
        for (i in widths.indices) {
            val add = widths[i] + if (i == 0) 0f else gap
            if (acc + add + ellipsisWidth <= available) {
                acc += add
                keep = i + 1
            } else {
                break
            }
        }
        keepCount = keep
        total = if (keep == 0) ellipsisWidth else acc + ellipsisWidth
    }

    var startX = if (alignCenter) anchorX - total / 2f else anchorX
    if (startX < leftLimit) startX = leftLimit
    if (startX + total > rightLimit) startX = rightLimit - total
    if (startX < leftLimit) startX = leftLimit
    return LabelPlan(keepCount, startX, truncated, visible = true)
}

/** `$...$` / `$$...$$` 分组（非贪婪，取第一对定界符之间的内容）。 */
private val DOLLAR_LATEX_GROUP = Regex("""\$\$?(.+?)\$\$?""")

/** 反斜杠命令（`\frac`、`\sum`…）：没有美元符号时用它判断整串是不是公式。 */
/**
 * 数学式特征：下标/上标、LaTeX 命令，或数学运算符。
 *
 * 出现任一就认为这串是**数学式**而不是普通文字，交给公式引擎排版。
 * 刻度与轴标签里 `f_c`、`f_c-B/2`、`-B/2` 这种写法极常见：以前只认反斜杠命令，
 * 于是这类标签被当成纯文本、原样画成 `-f_c-B/2`（下划线还在），
 * 用户看到的就是「坐标轴上的注释没有公式渲染」（v1.0.35 反馈）。
 *
 * 运算符里**故意不含 `-`**：连字符在普通文字里太常见（`state-of-the-art`），
 * 但 `-B/2` 这种带 `/` 的仍会被命中原子的 `/`。
 */
private val LATEX_HINT = Regex("""[_^\\]|[<>=+*/]""")

/**
 * 给 `\frac` 的裸参数补上花括号：`\frac B2` → `\frac{B}{2}`。
 *
 * 标准 LaTeX 允许 `\frac B2`（两个单 token），但 **JLatexMath 不接受**，
 * 会抛 ParseException，图上就只剩一块「公式无法渲染」的灰色占位
 * （用户反馈的那条 `\frac B2<|f|<f_c+\frac B2` 整条渲染失败即是此因）。
 * 这里只补花括号、不动其它结构；本来就是 `\frac{}{}` 的写法是幂等的。
 */
private val FRAC_BRACELESS =
    Regex("""\\frac\s*(\{[^{}]*\}|[A-Za-z0-9])\s*(\{[^{}]*\}|[A-Za-z0-9])""")

/** 规范化图内公式：见 [FRAC_BRACELESS]。 */
internal fun normalizeLatexFractions(latex: String): String =
    FRAC_BRACELESS.replace(latex) { m ->
        val num = m.groupValues[1].removeSurrounding("{", "}")
        val den = m.groupValues[2].removeSurrounding("{", "}")
        """\frac{$num}{$den}"""
    }

/**
 * CJK 及全角标点区间。这类字符**不能**交给 JLatexMath：
 * 其内置字体没有中文字形，字符宽度退化为 0（实测「功率谱」与
 * 「功率谱功率谱功率谱」量出的宽度同为 12px）⇒ 所有汉字堆叠在同一坐标，
 * 图上文字重叠成一团（用户反馈的「文字全挤在一起」）。
 */
private val CJK_RANGE = Regex("""[\u2E80-\u9FFF\uF900-\uFAFF\uFE30-\uFE4F\uFF00-\uFFEF\u3000-\u303F]""")

/** 该串是否含中文字符（含 CJK 标点与全角形式）。 */
internal fun containsCjk(text: String): Boolean = CJK_RANGE.containsMatchIn(text)

/**
 * 把标签切成「公式 / 普通文字」交替的片段。
 *
 * 规则：
 * 1. `$...$` 分组 → 公式片段；**公式体内含中文时退回普通文字**（否则会叠成一团）；
 * 2. 分组之外的内容 → 普通文字片段（含 LaTeX 命令时由 `prettifyPlotLabel` 降级成 Unicode）；
 * 3. 整串没有美元分组、也不含中文、但含数学式特征（`_` / `^` / 反斜杠命令）→ 整串当公式；
 * 4. 其余情况 → 一个普通文字片段（保持旧行为）。
 *
 * 第 3 条是 v1.0.35 补的：以前只认反斜杠命令，于是 `f_c-B/2` 这类**纯符号刻度**
 * 被当纯文本原样画出（下划线还在），用户看到「坐标轴上的注释没有公式渲染」。
 *
 * 所有进公式引擎的串都会先过 [normalizeLatexFractions]，
 * 避免 `\frac B2` 这种写法直接抛 ParseException。
 *
 * 这样「功率谱密度 $S_c(f)$」会拆成两段依次排布，中文与公式各自清晰可读。
 */
internal fun splitLabelPieces(raw: String): List<LabelPiece> {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return emptyList()

    val pieces = mutableListOf<LabelPiece>()
    var cursor = 0
    for (match in DOLLAR_LATEX_GROUP.findAll(trimmed)) {
        val before = trimmed.substring(cursor, match.range.first).trim()
        if (before.isNotEmpty()) pieces += LabelPiece(text = before)
        val body = match.groupValues[1].trim()
        when {
            body.isEmpty() -> Unit
            containsCjk(body) -> pieces += LabelPiece(text = body)
            else -> pieces += LabelPiece(latex = normalizeLatexFractions(body))
        }
        cursor = match.range.last + 1
    }
    val tail = trimmed.substring(cursor).trim()
    if (tail.isNotEmpty()) pieces += LabelPiece(text = tail)

    if (pieces.isEmpty()) return listOf(LabelPiece(text = trimmed))
    if (pieces.size == 1 && pieces[0].latex == null &&
        !containsCjk(trimmed) && LATEX_HINT.containsMatchIn(trimmed)
    ) {
        return listOf(LabelPiece(latex = normalizeLatexFractions(trimmed)))
    }
    return pieces
}
