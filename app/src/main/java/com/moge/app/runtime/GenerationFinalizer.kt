package com.moge.app.runtime

import com.moge.app.data.db.RequestRepository
import com.moge.app.data.parse.ParsedReply
import com.moge.app.data.parse.ReplyFigure
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 一轮生成的**收尾纯数据引擎**：绘图 → 最终持久化（正文、图、模型名、耗时、usage、标题、学科）。
 *
 * 属于生成管理器、与页面生命周期无关：用户切页/旋转/锁屏后回来，图和学科归档都在。
 */
@Singleton
class GenerationFinalizer @Inject constructor(
    private val requestRepository: RequestRepository,
    private val figureRenderer: FigureRenderer,
) {
    /** 收尾结果：[saved] 为 false 表示持久化被拒（attempt 过期/终态/位置不符）。 */
    data class Result(
        val saved: Boolean,
        val imagePaths: List<String> = emptyList(),
    )

    /**
     * 绘图**可取消**：渲染抛出的 CancellationException 必须原样传播，
     * 绝不能当成「这张图渲染失败」吞掉，否则取消期间仍会走到提交 COMPLETED。
     */
    private suspend fun renderFigures(figures: List<ReplyFigure>): List<String> =
        try {
            figureRenderer.render(figures)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // 渲染整体失败保留空串占位，不能让整轮回答失败。
            figures.map { "" }
        }

    suspend fun finalizeTurn(
        requestId: String,
        attemptId: String,
        answerMessageId: String,
        mergedText: String,
        figures: List<ReplyFigure>,
        result: ParsedReply,
        modelLabel: String = "",
        durationMs: Long = 0,
        usageJson: String = "",
        preparedFigurePaths: List<String>? = null,
    ): Result = withContext(Dispatchers.Default) {
        // 按槽位渲染：失败槽位保留空串占位，绝不能把后面的图往前挪，
        // 否则正文里 [[FIGURE:n]] 的指向会整体错位。
        val imagePaths = preparedFigurePaths ?: renderFigures(figures)
        val saved = requestRepository.complete(
            requestId = requestId,
            attemptId = attemptId,
            answerMessageId = answerMessageId,
            text = mergedText,
            answerImagePaths = imagePaths,
            modelLabel = modelLabel,
            durationMs = durationMs,
            usageJson = usageJson,
            conversationTitle = result.conversationTitle,
            finalAnswer = result.finalAnswer,
        )
        Result(saved = saved, imagePaths = imagePaths)
    }
}
