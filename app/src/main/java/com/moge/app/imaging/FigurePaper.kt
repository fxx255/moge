package com.moge.app.imaging

/** Opaque ARGB colors shared by on-screen, cached and print-resolution figures. */
data class FigurePaper(
    val dark: Boolean,
    val background: Int,
    val ink: Int,
    val muted: Int,
    val enhanced: Boolean = false,
) {
    val isClassic: Boolean get() = this == classic(dark)

    companion object {
        // Preserve existing notebook / chalk drawings, including old PNG paths.
        val LIGHT = FigurePaper(false, 0xFFFFFFFF.toInt(), 0xFF202B38.toInt(), 0xFF536274.toInt())
        val DARK = FigurePaper(true, 0xFF24332D.toInt(), 0xFFC9C9CE.toInt(), 0xFF8E8E93.toInt())
        fun classic(dark: Boolean) = if (dark) DARK else LIGHT
    }
}
