package com.moge.app.core

import com.moge.app.data.parse.extendedArrowCommands
import org.scilab.forge.jlatexmath.Atom
import org.scilab.forge.jlatexmath.Box
import org.scilab.forge.jlatexmath.HorizontalBox
import org.scilab.forge.jlatexmath.MacroInfo
import org.scilab.forge.jlatexmath.SpaceAtom
import org.scilab.forge.jlatexmath.StrutBox
import org.scilab.forge.jlatexmath.SymbolAtom
import org.scilab.forge.jlatexmath.TeXConstants
import org.scilab.forge.jlatexmath.TeXEnvironment
import org.scilab.forge.jlatexmath.TeXFormula
import org.scilab.forge.jlatexmath.TeXParser
import org.scilab.forge.jlatexmath.UnderOverAtom
import org.scilab.forge.jlatexmath.XLeftRightArrowFactory
import kotlin.math.ceil

internal fun installLatexArrowCompatibility() {
    for (command in extendedArrowCommands) {
        MacroInfo.Commands[command] = AnnotatedArrowMacro(command)
    }
}

private class AnnotatedArrowMacro(private val command: String) : MacroInfo(1, 1) {
    override fun invoke(parser: TeXParser, args: Array<String>): Atom {
        val above = ArrowLabel(parser, args[1]).root
        val below = args.getOrNull(2)?.takeIf { it.isNotEmpty() }?.let { ArrowLabel(parser, it).root }
        val gapUnit = TeXConstants.UNIT_PIXEL
        return UnderOverAtom(
            AnnotatedArrow(command, above, below), below, gapUnit, 2f, true, above, gapUnit, 2f, true,
        )
    }
}

private class ArrowLabel(parser: TeXParser, source: String) : TeXFormula(parser, source, false)

private class AnnotatedArrow(private val command: String, private val above: Atom?, private val below: Atom?) : Atom() {
    init {
        type = TeXConstants.TYPE_RELATION
    }

    override fun createBox(env: TeXEnvironment): Box {
        // UnderOverAtom lays both labels out in script style.
        val script = env.subStyle()
        val labelWidth = maxOf(above?.createBox(script)?.width ?: 0f, below?.createBox(script)?.width ?: 0f)
        val padding = .35f * SpaceAtom.getFactor(TeXConstants.UNIT_EM, env)
        val width = labelWidth + padding
        if (command == "xleftrightarrow") return XLeftRightArrowFactory.create(env, width)

        // Match TeX's \Longrightarrow = \Relbar\joinrel\Rightarrow. Only extend
        // the shaft, keeping the original double-line glyphs and their math axis.
        val left = if (command != "xRightarrow") SymbolAtom.get("Leftarrow").createBox(env) else null
        val right = if (command != "xLeftarrow") SymbolAtom.get("Rightarrow").createBox(env) else null
        val bar = SymbolAtom.get("Relbar").createBox(env)
        val overlap = 3f * SpaceAtom.getFactor(TeXConstants.UNIT_MU, env)
        val heads = (left?.width ?: 0f) + (right?.width ?: 0f)
        val twoHeads = left != null && right != null
        val minimum = if (twoHeads) 0 else 1
        val base = if (twoHeads) heads - overlap else heads
        // Bound work for pathological spacing commands in model output.
        val count = ceil((width - base) / (bar.width - overlap)).toInt().coerceIn(minimum, 128)
        return HorizontalBox().apply {
            fun join(part: Box) {
                if (this@apply.width > 0f) add(StrutBox(-overlap, 0f, 0f, 0f))
                add(part)
            }
            left?.let(::join)
            repeat(count) { join(bar) }
            right?.let(::join)
        }
    }
}
