package com.moge.app.core

import org.scilab.forge.jlatexmath.Atom
import org.scilab.forge.jlatexmath.Box
import org.scilab.forge.jlatexmath.MacroInfo
import org.scilab.forge.jlatexmath.SpaceAtom
import org.scilab.forge.jlatexmath.TeXConstants
import org.scilab.forge.jlatexmath.TeXEnvironment
import org.scilab.forge.jlatexmath.TeXFormula
import org.scilab.forge.jlatexmath.TeXParser
import org.scilab.forge.jlatexmath.UnderOverAtom
import org.scilab.forge.jlatexmath.XLeftRightArrowFactory

/** Reuse the engine's stretchable arrow and annotation layout for the missing two-headed command. */
internal fun installLatexArrowCompatibility() {
    MacroInfo.Commands["xleftrightarrow"] = object : MacroInfo(1, 1) {
        override fun invoke(parser: TeXParser, args: Array<String>): Atom {
            val above = ArrowLabel(parser, args[1]).root
            val below = args.getOrNull(2)?.takeIf { it.isNotEmpty() }?.let { ArrowLabel(parser, it).root }
            val gapUnit = TeXConstants.UNIT_PIXEL
            return UnderOverAtom(
                BidirectionalArrow(above, below), below, gapUnit, 2f, true, above, gapUnit, 2f, true,
            )
        }
    }
}

private class ArrowLabel(parser: TeXParser, source: String) : TeXFormula(parser, source, false)

private class BidirectionalArrow(private val above: Atom?, private val below: Atom?) : Atom() {
    init {
        type = TeXConstants.TYPE_RELATION
    }

    override fun createBox(env: TeXEnvironment): Box {
        // UnderOverAtom lays both labels out in script style.
        val script = env.subStyle()
        val labelWidth = maxOf(above?.createBox(script)?.width ?: 0f, below?.createBox(script)?.width ?: 0f)
        val padding = .35f * SpaceAtom.getFactor(TeXConstants.UNIT_EM, env)
        return XLeftRightArrowFactory.create(env, labelWidth + padding)
    }
}
