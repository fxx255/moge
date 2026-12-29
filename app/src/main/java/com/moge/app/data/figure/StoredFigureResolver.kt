package com.moge.app.data.figure

import com.moge.app.imaging.FigurePaper
import com.moge.app.data.parse.ReplyFigure
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 把消息里存的图表路径交给对应的 image store 解析成当前主题的变体：
 * 函数图和框图各自认得自己的文件名，都不认识的（比如用户照片）原样返回。
 */
@Singleton
class StoredFigureResolver @Inject constructor(
    private val plots: PlotImageStore,
    private val diagrams: DiagramImageStore,
) : FigurePathResolver {

    override fun readSpec(storedPath: String): ReplyFigure? = when {
        plots.owns(storedPath) -> plots.readSpec(storedPath)?.let(ReplyFigure::Plot)
        diagrams.owns(storedPath) -> diagrams.readSpec(storedPath)?.let(ReplyFigure::Diagram)
        else -> null
    }

    internal fun cache(figure: ReplyFigure, paper: FigurePaper): String? = when (figure) {
        is ReplyFigure.Plot -> plots.render(figure.spec, paper)
        is ReplyFigure.Diagram -> diagrams.render(figure.spec, paper)
        ReplyFigure.Missing -> null
    }

    override fun resolve(storedPath: String, paper: FigurePaper): String? = when {
        plots.owns(storedPath) -> plots.resolve(storedPath, paper)
        diagrams.owns(storedPath) -> diagrams.resolve(storedPath, paper)
        else -> storedPath.takeIf { File(it).let { file -> file.isFile && file.length() > 0 } }
    }
}
