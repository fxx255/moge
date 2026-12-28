package com.moge.app.data.figure

import com.moge.app.data.parse.ReplyFigure

/** IO only. Old, imported, or bitmap-only images don't have a replayable spec. */
fun interface FigurePathResolver {
    fun resolve(storedPath: String, dark: Boolean): String?
    fun readSpec(storedPath: String): ReplyFigure? = null
}
