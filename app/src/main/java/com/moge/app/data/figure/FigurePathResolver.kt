package com.moge.app.data.figure

import com.moge.app.imaging.FigurePaper
import com.moge.app.data.parse.ReplyFigure

/** IO only. Old, imported, or bitmap-only images don't have a replayable spec. */
fun interface FigurePathResolver {
    fun resolve(storedPath: String, paper: FigurePaper): String?
    fun readSpec(storedPath: String): ReplyFigure? = null
}
