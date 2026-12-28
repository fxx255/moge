package com.moge.app.runtime

import com.moge.app.data.llm.AnswerUsage
import com.moge.app.data.llm.AnswerUsageCodec
import com.moge.app.data.llm.CONTINUATION_ECHO_CHARS
import com.moge.app.data.llm.ChatMessage
import com.moge.app.data.llm.ConversationResponse
import com.moge.app.data.llm.GenerationDiagnostics
import com.moge.app.data.llm.GenerationTimer
import com.moge.app.data.llm.ModelClient
import com.moge.app.data.llm.ModelException
import com.moge.app.data.llm.StreamEvent
import com.moge.app.data.llm.UsageSample
import com.moge.app.data.llm.localizeFigureAnchors
import com.moge.app.data.llm.mergeContinuation
import com.moge.app.data.llm.offsetFigureAnchors
import com.moge.app.data.llm.polishTruncatedTail
import com.moge.app.data.llm.shouldContinueGeneration
import com.moge.app.data.parse.IncrementalReplyDecoder
import com.moge.app.data.parse.ParsedReply
import com.moge.app.data.parse.ReplyFigure
import com.moge.app.data.parse.findFigureAnchors
import com.moge.app.data.parse.orderedFigures
import com.moge.app.domain.ConversationMode
import com.moge.app.runtime.GenerationManager.GenerationDiagnostic
import com.moge.app.runtime.GenerationManager.GenerationRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext

/** One owned attempt may span multiple HTTP rounds. The manager alone owns
 * service protection and terminal arbitration across preparation and execution. */
internal class GenerationAttemptRunner(
    private val modelClient: ModelClient,
    private val diagnostics: GenerationDiagnostics,
    private val figureCompleter: GenerationFigureCompleter,
    private val finalizer: GenerationFinalizer,
    private val timer: GenerationTimer,
    private val requestId: String,
    private val request: GenerationRequest,
    private val persistence: GenerationPersistenceBridge,
    private val status: GenerationStatusProjection,
    private val diagnosticObserver: (GenerationDiagnostic) -> Unit,
) {
    // ── usage 归集 ──
    // **每个真实 HTTP 调用**上报一次：首轮 + 续写 + 自纠正 + 恢复 + 流式不支持回退。
    // 同一请求内的累计块只取最终值（由 UsageAccumulator 保证），绝不累加。
    // 取不到就是「未知」，不冒充 0。
    //
    // totalHttpCalls 就是真实 HTTP 调用总数（含没上报 usage 的那些），
    // 不再用循环轮数冒充 —— 恢复请求与流式不支持回退都不发生在续写循环里，
    // 按轮数统计会整个漏掉。
    private var callsWithUsage = 0
    private var callsWithoutUsage = 0
    private var answerUsage = (request.preparationUsage ?: AnswerUsage()).let {
        it.copy(priorUsageUnknown = it.priorUsageUnknown || request.continuationText.isNotBlank())
    }
    private val collectUsage: (UsageSample?) -> Unit = { sample ->
        answerUsage = answerUsage.plus(sample)
        if (sample == null) {
            callsWithoutUsage++
        } else {
            callsWithUsage++
        }
        // 逐次留痕：失败/缺失也计一次，进入"样本不可得"而不是被丢掉。
        diagnostics.recordHttpUsage(request.usageGroupKey, sample)
    }
    /** 真实 HTTP 调用总数。 */
    private fun totalHttpCalls(): Int = callsWithUsage + callsWithoutUsage
    /** 除首轮之外的实际 HTTP 请求数。 */
    private fun extraHttpCalls(): Int = (totalHttpCalls() - 1).coerceAtLeast(0)

    fun recordOutcome(outcome: String) {
        diagnostics.record(
            GenerationDiagnostics.Entry(
                requestId = requestId,
                // 归集键用**安全端点身份 + 模型 + 协议**：只按模型名会把
                // 「同一模型名挂在两个供应商」的样本混在一起算命中率。
                modelKey = request.usageGroupKey,
                protocol = request.protocol,
                timings = timer.snapshot(),
                extraRequests = extraHttpCalls(),
                outcome = outcome,
            ),
        )
        // 每个真实 HTTP 调用都要留痕（含没上报 usage 的那些）。
        diagnosticObserver(
            GenerationDiagnostic(
                requestId = requestId,
                protocol = request.protocol,
                usageGroupKey = request.usageGroupKey,
                httpCalls = totalHttpCalls(),
                callsWithUsage = callsWithUsage,
                callsWithoutUsage = callsWithoutUsage,
                outcome = outcome,
            ),
        )
    }

    private val response = ConversationResponse(request.policy?.conversationMode ?: ConversationMode.SOLVE)

    suspend fun run() = with(persistence) {
        var confirmedText = request.continuationText
        status.started()
        markRunning()
        status.running()

        var firstRound = true
        var barrenRounds = 0
        var lastResult: ParsedReply? = null
        // 标题与学科取**首个**给出的轮次：续写轮的模型只看到尾部，判断不如首轮可靠。
        var conversationTitle: String? = null
        var shouldStop = false
        // 图表跨轮累积：只用最后一轮的 plots 会丢掉前面轮次已产出的图，
        // 表现为正文写着「见下图」而图整个消失。
        // Interrupted figure specs are not persisted; reserve their slots so fresh figures
        // cannot silently replace an earlier figure referenced by the saved prefix.
        val prefixFigureCount = if (response.mode == ConversationMode.CHAT) 0 else {
            (findFigureAnchors(retainedAnswer) + findFigureAnchors(request.continuationText))
                .mapNotNull { it.number }.maxOrNull()?.coerceIn(0, 512) ?: 0
        }
        val accumulatedFigures = MutableList<ReplyFigure>(prefixFigureCount) { ReplyFigure.Missing }

        while (!shouldStop) {
            val resuming = firstRound && request.continuationText.isNotBlank()
            val (reply, streamedReply) = streamRound(confirmedText, firstRound, resuming, accumulatedFigures.size)
            lastResult = reply
            val figures = reply.orderedFigures()
            var part = response.reconcile(streamedReply, reply.reply)
            if (response.mode == ConversationMode.SOLVE) part = localizeFigureAnchors(part, figures.size)
            // 续写轮里模型不知道前面已画过几张图，锚点通常从 1 重新编号：
            // 按已累积数量平移，保证 [[FIGURE:n]] 始终指向合并列表里的正确下标。
            if (accumulatedFigures.isNotEmpty()) {
                part = offsetFigureAnchors(part, accumulatedFigures.size)
            }

            // A model can spend time reasoning and still return only
            // "见上" (or an empty reply). Neither is a completed answer.
            // Clear the transient placeholder before the existing failure
            // path stores partial text, so the user gets a retry entry
            // instead of a successful empty/placeholder bubble.
            if (part.isBlank() && (confirmedText.isBlank() || resuming) && figures.isEmpty()) {
                partial = confirmedText
                throw ModelException(
                    ModelException.Kind.INVALID_RESPONSE,
                    "模型未返回有效正文，请重试",
                )
            }

            // **保留全部合并正文**：续写必须在前文基础上追加，
            // 绝不能只留最后一轮（那会把用户已经看到的长正文整段抹掉）。
            if (conversationTitle == null) conversationTitle = reply.conversationTitle
            if (firstRound && retainedAnswer.isEmpty()) {
                finalAnswer = offsetFigureAnchors(
                    localizeFigureAnchors(reply.finalAnswer, figures.size), accumulatedFigures.size)
            }
            val previousLength = confirmedText.length
            confirmedText = mergeContinuation(confirmedText, part)
            partial = confirmedText
            // 按轮序累积所有图的槽位（含失败槽位），失败槽位同样占号，
            // 否则后面 [[FIGURE:n]] 的指向会整体错位。
            accumulatedFigures += figures
            val hitLimit = reply.truncated
            // Count newly retained content, not replayed source length. Even a
            // short productive round may have hit the provider's output limit.
            val madeProgress = confirmedText.length > previousLength || figures.isNotEmpty()
            barrenRounds = if (madeProgress) 0 else barrenRounds + 1
            shouldStop = !shouldContinueGeneration(
                truncated = hitLimit,
                barrenRounds = barrenRounds,
            )
            firstRound = false
        }

        // 收尾：正文与请求状态**原子提交**。
        val result = lastResult?.copy(conversationTitle = conversationTitle, finalAnswer = finalAnswer)
            ?: throw ModelException(
                ModelException.Kind.INVALID_RESPONSE,
                "模型没有返回任何内容",
            )
        commit(result, confirmedText, accumulatedFigures)
    }

    private data class Round(val reply: ParsedReply, val streamed: String)

    private suspend fun streamRound(
        confirmedText: String,
        firstRound: Boolean,
        resuming: Boolean,
        figureOffset: Int,
    ): Round = with(persistence) {
        // 每一轮使用独立解码器，不让上一轮的 JSON 状态或回调污染续写。
        val decoder = response.streamDecoder()
        val answerDecoder = IncrementalReplyDecoder("answer")
        val history = if (firstRound && !resuming) {
            request.history
        } else {
            val base = if (request.continuationText.isNotBlank() && request.imageBase64s.isNotEmpty()) {
                val questionIndex = request.history.indexOfLast { it.role == "user" }
                request.history.mapIndexed { index, message ->
                    if (index == questionIndex) message.copy(imageBase64s = request.imageBase64s) else message
                }
            } else request.history
            base +
                ChatMessage("assistant", confirmedText.takeLast(CONTINUATION_ECHO_CHARS)) +
                ChatMessage("user", response.continuationInstruction)
        }
        val roundText = StringBuilder()
        var hasLiveFigures = false
        val reply = modelClient.chatStreaming(
            messages = history,
            solveMode = request.solveMode,
            imageBase64s = if (firstRound && !resuming) request.imageBase64s else emptyList(),
            webSearchEnabled = request.webSearchEnabled && firstRound,
            forceWebSearch = request.forceWebSearch && firstRound,
            // 这一轮 HTTP 调用的 usage：成功/失败/缺失都要计数。
            onUsage = collectUsage,
            // 整轮（含恢复/续写）沿用同一份不可变配置，不重读活动档案。
            policy = request.policy,
        ) { event ->
            when (event) {
                is StreamEvent.Figures -> {
                    hasLiveFigures = event.drafts.isNotEmpty()
                    status.figures(figureOffset, event.drafts)
                }
                is StreamEvent.ReasoningDelta -> {
                    timer.markReasoning()
                    status.reasoning(event.text)
                }
                is StreamEvent.AnswerDelta -> {
                    timer.markAnswerByte()
                    if (response.mode == ConversationMode.SOLVE) answerDecoder.append(event.text)
                    val opening = if (firstRound && finalAnswer.isEmpty() && answerDecoder.valueComplete) {
                        answerDecoder.text.trim()
                    } else ""
                    if (opening.isNotEmpty()) {
                        finalAnswer = opening
                        status.opening(finalAnswer)
                    }
                    // 只推**解码出的可见正文**：外层 JSON、plan_actions、
                    // plots、diagrams、控制标记都不会露给用户。
                    val delta = decoder.append(event.text)
                    if (delta.isNotEmpty()) {
                        timer.markVisibleText()
                        roundText.append(delta)
                        partial = if (request.continuationText.isNotEmpty()) {
                            mergeContinuation(confirmedText, roundText.toString())
                        } else confirmedText + roundText
                        // The tool restarts numbering on a continuation. Only shift this round's
                        // anchors for display, never echoed prose or the raw continuation buffer.
                        val visible = if (hasLiveFigures && figureOffset > 0 && partial.startsWith(confirmedText)) {
                            confirmedText + offsetFigureAnchors(partial.drop(confirmedText.length), figureOffset)
                        } else partial
                        status.answer(delta, visible)
                    }
                    checkpoint(opening.isNotEmpty(), delta.isNotEmpty())
                }
                StreamEvent.AnswerReset -> {
                    decoder.reset()
                    answerDecoder.reset()
                    val clearedOpening = firstRound && finalAnswer != retainedAnswer
                    if (clearedOpening) finalAnswer = retainedAnswer
                    roundText.setLength(0)
                    partial = confirmedText
                    status.reset(partial, finalAnswer)
                    if (clearedOpening) flush()
                }
            }
        }
        Round(reply, decoder.finish())
    }

    private suspend fun commit(
        result: ParsedReply,
        confirmedText: String,
        accumulatedFigures: List<ReplyFigure>,
    ) = with(persistence) {
        // 截断收尾时做修饰并明示（作用于整篇而不是最后一段）。
        val finalText = if (result.truncated) polishTruncatedTail(confirmedText) else confirmedText
        // 已被取消（或被新旧轮抢占）的协程不得宣称成功：忽略取消的慢网络
        // 走到这里会把已经取消的一轮写成 COMPLETED。
        //
        // 这是**第二道**防线：DAO 的 attempt + 终态条件本来就会挡住迟到写入，
        // 但"取消后不得宣称成功"不该只靠存储层的条件成立。
        val currentJob = currentCoroutineContext()[Job] ?: return@with
        if (!currentJob.isActive) {
            throw CancellationException("提交最终结果前这一轮已被取消")
        }
        val imagePaths = figureCompleter.complete(
            finalText, finalAnswer, accumulatedFigures,
            if (response.mode == ConversationMode.SOLVE) FigureCompletionContext(
                request.history, request.imageBase64s, request.solveMode, request.policy, collectUsage,
            ) else null,
        )
        // ── 绘图 + 学科归档 + 最终持久化，全部在管理器内完成 ──
        // 页面此时可能已经销毁；这些工作与页面无关，所以切页回来图还在。
        //
        // 刻意**不**放在 NonCancellable 里：绘图可能很慢，用户取消期间若不让它
        // 收到取消，后面的事务提交就会把一个已取消的轮写成 COMPLETED。
        // 事务提交本身的原子性由 DAO 的单条 @Transaction 保证。
        val renderResult = finalizer.finalizeTurn(
            requestId = requestId,
            attemptId = request.attemptId,
            answerMessageId = request.answerMessageId,
            mergedText = finalText,
            figures = accumulatedFigures,
            result = result,
            modelLabel = request.modelLabel,
            durationMs = timer.elapsedMs(),
            usageJson = AnswerUsageCodec.encode(answerUsage),
            preparedFigurePaths = imagePaths,
        )
        // 绘图期间的取消必须在提交终态之前被看到。
        if (!currentJob.isActive) {
            throw CancellationException("提交最终结果前这一轮已被取消")
        }
        // 保存失败必须上报，不能假成功：库里可能仍是 RUNNING 而没有正文。
        if (!renderResult.saved) {
            throw ModelException(
                ModelException.Kind.INVALID_RESPONSE,
                "回答没能保存到本地，请重试",
            )
        }
        // Stop only after text, figures and answer metadata have committed.
        timer.markCompleted()
        completeDuration(timer)
        status.completed(finalText)
        recordOutcome("COMPLETED")
        status.notifyCompleted(result, timer, renderResult.imagePaths, finalText)
    }
}
