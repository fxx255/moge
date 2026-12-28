package com.moge.app.data.llm

import android.util.Log
import com.moge.app.data.credential.AiApiProtocol
import com.moge.app.data.credential.AiReasoningEffort
import com.moge.app.data.llm.ModelClient.Citation
import com.moge.app.data.llm.ModelClient.Companion.MAX_REASONING_CAPTURE_CHARS
import com.moge.app.data.llm.ModelClient.Companion.RECOVERY_REASONING_CHARS
import com.moge.app.data.llm.ModelClient.Companion.TAG
import com.moge.app.data.parse.ParsedReply
import com.moge.app.domain.ConversationMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Chat Completions generation, including compatibility negotiation before streaming. */
internal class ChatCompletionsProtocol(private val client: OkHttpClient) {
    suspend fun complete(
        configured: ConfiguredModel,
        messages: List<ChatMessage>,
        imageBase64s: List<String>,
        prompt: PromptSegments,
        response: ConversationResponse,
        chatCompletionsSearch: Boolean,
        searchNote: String?,
        onUsage: (UsageSample?) -> Unit,
        onEvent: suspend (StreamEvent) -> Unit,
    ): ParsedReply {
        val payload = buildChatPayload(
            configured,
            messages,
            imageBase64s,
            prompt,
            stream = true,
            webSearchEnabled = chatCompletionsSearch,
        )
        val request = Request.Builder()
            .url(completionsUrl(configured.baseUrl))
            .header("Authorization", "Bearer ${configured.apiKey}")
            .post(payload.toString().toRequestBody(modelJsonMediaType))
            .build()

        val firstOutput = executeGenerationStreaming(request, payload, onEvent, onUsage)
        val firstParsed = response.parse(firstOutput.answer)
        val firstStreamedReply = response.visible(firstOutput.answer)
        val needsAnswer = firstOutput.answer.isBlank() && (firstOutput.reasoning.isNotBlank() || firstOutput.finishReason == "length") ||
            response.mode == ConversationMode.SOLVE && isPlaceholderReply(firstParsed.reply) && firstStreamedReply.length < MIN_MEANINGFUL_CHARS
        val output = if (needsAnswer) {
            onEvent(StreamEvent.ReasoningDelta("\n\n…正在补全最终回答…\n"))
            onEvent(StreamEvent.AnswerReset)
            try {
                recoverFinalAnswer(
                    configured = configured,
                    messages = messages,
                    imageBase64s = imageBase64s,
                    prompt = prompt,
                    previous = firstOutput,
                    onUsage = onUsage,
                    onEvent = onEvent,
                    instruction = response.recoveryInstruction,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(TAG, "final answer recovery failed", error)
                firstOutput
            }
        } else {
            firstOutput
        }
        val answer = output.answer.trim()
        if (answer.isEmpty() && output.reasoning.isNotBlank()) {
            throw ModelException(
                ModelException.Kind.INVALID_RESPONSE,
                "模型在补充生成后仍未返回最终答案，请重试或降低思考强度；思考过程未作为回答保存",
            )
        }
        if (answer.isEmpty()) {
            throw ModelException(
                ModelException.Kind.INVALID_RESPONSE,
                if (output.finishReason == "length") "模型输出达到长度上限，未生成最终答案" else "模型未返回有效内容",
            )
        }
        val parsedAnswer = response.parse(answer)
        val visibleAnswer = response.reconcile(response.visible(answer), parsedAnswer.reply)
        if (response.mode == ConversationMode.SOLVE && isPlaceholderReply(visibleAnswer)) {
            throw ModelException(
                ModelException.Kind.INVALID_RESPONSE,
                "模型未返回完整正文，请重试；简短的引用说明未作为回答保存",
            )
        }
        val base = parsedAnswer.copy(
            reply = visibleAnswer,
            truncated = output.finishReason == "length",
            rawReasoning = output.reasoning,
            warnings = parsedAnswer.warnings + output.warnings,
        )
        val parsed = if (searchNote == null) base else base.copy(warnings = base.warnings + searchNote)
        return withCitations(parsed, output.citations, prompt.answerLanguage)
    }

    private data class StreamOutput(
        val answer: String,
        val reasoning: String,
        val finishReason: String?,
        val citations: List<Citation>,
        /** 本次 HTTP 请求归一化后的 usage；null = 供应商未提供。 */
        val usage: UsageSample? = null,
        val searched: Boolean = false,
        val warnings: List<String> = emptyList(),
    )

    /** Continues a reasoning-only response in a fresh request so the model has a new output budget. */
    private suspend fun recoverFinalAnswer(
        configured: ConfiguredModel,
        messages: List<ChatMessage>,
        imageBase64s: List<String>,
        prompt: PromptSegments,
        previous: StreamOutput,
        onUsage: (UsageSample?) -> Unit,
        onEvent: suspend (StreamEvent) -> Unit,
        instruction: String,
    ): StreamOutput {
        currentCoroutineContext().ensureActive()
        // Keep the original picture with the original question, not the recovery instruction.
        val recoveryMessages = messages.mapIndexed { index, message ->
            if (index == messages.lastIndex && message.role == "user" && imageBase64s.isNotEmpty()) {
                message.copy(imageBase64s = imageBase64s)
            } else message
        } + listOf(
            ChatMessage(
                role = "assistant",
                content = "上一轮回答与内部分析仅用于补全，不要逐字复述：\n\n" +
                    previous.answer.takeLast(2000) + "\n\n" + previous.reasoning.takeLast(RECOVERY_REASONING_CHARS),
            ),
            ChatMessage(
                role = "user",
                content = instruction,
            ),
        )
        val payload = buildChatPayload(
            configured = configured.copy(reasoningEffort = AiReasoningEffort.LOW, finalAnswer = true),
            messages = recoveryMessages,
            imageBase64s = emptyList(),
            prompt = finalAnswerPrompt(prompt, configured.reasoningEffort),
            stream = true,
            webSearchEnabled = false,
        )
        val request = Request.Builder()
            .url(completionsUrl(configured.baseUrl))
            .header("Authorization", "Bearer ${configured.apiKey}")
            .post(payload.toString().toRequestBody(modelJsonMediaType))
            .build()
        val recovered = executeGenerationStreaming(request, payload, onEvent, onUsage)
        return recovered.copy(
            reasoning = (previous.reasoning + recovered.reasoning).takeLast(MAX_REASONING_CAPTURE_CHARS),
            citations = previous.citations + recovered.citations,
            // 恢复是**另一次 HTTP 请求**，它有自己的 usage：按本次请求记录，不相加。
            usage = recovered.usage,
            searched = previous.searched || recovered.searched,
            warnings = previous.warnings + recovered.warnings,
        )
    }

    private suspend fun executeGenerationStreaming(request: Request, payload: JsonObject,
        onEvent: suspend (StreamEvent) -> Unit, onUsage: (UsageSample?) -> Unit): StreamOutput {
        val negotiation = GenerationParameterNegotiation(payload)
        while (true) {
            try {
                val current = request.newBuilder().post(negotiation.payload.toString().toRequestBody(modelJsonMediaType)).build()
                return executeStreaming(current, onEvent, onUsage)
            } catch (error: ModelException) {
                negotiation.afterRejection(error) ?: throw error
            }
        }
    }

    private suspend fun executeStreaming(
        request: Request,
        onEvent: suspend (StreamEvent) -> Unit,
        /**
         * 每次**真实 HTTP 调用**上报一次：拿到 usage 就上报样本，
         * 供应商没给该字段就上报 `null`（计为「未知」，不是「0 命中」）。
         * 绝不能因为 null 就跳过 —— 那样「缺字段的调用」根本不计入统计。
         */
        onUsage: (UsageSample?) -> Unit = {},
    ): StreamOutput {
        val usageAccumulator = UsageAccumulator("chat-completions")
        try {
            // 取消必须能立刻打断阻塞读：注册在 execute 之前，覆盖整个 response.use。
            val response = withModelNetworkErrors { OkHttpCancellation.execute(client, request) }
            response.use { resp ->
                if (!resp.isSuccessful) {
                    val text = resp.body?.string().orEmpty()
                    val kind = if (resp.code == 401 || resp.code == 403) {
                        ModelException.Kind.UNAUTHORIZED
                    } else {
                        ModelException.Kind.SERVER
                    }
                    throw ModelException(kind, "接口返回 HTTP ${resp.code}：${text.take(2048).ifEmpty { "无返回内容" }}", rejectedHttpStatus = resp.code)
                }
                val body = resp.body ?: throw ModelException(
                    ModelException.Kind.INVALID_RESPONSE,
                    "模型接口没有返回响应体",
                )
                val stream = SseStreamAccumulator(onEvent)
                val citations = mutableListOf<Citation>()
                var finishReason: String? = null
                var sawSse = false
                var sawTerminal = false
                val raw = StringBuilder()
                // 同一请求的累计 usage 只能统计一次：这里保留最后一次有效上报，绝不累加。
                val source = body.source()
                val progress = GenerationProgressWatchdog()
                source.readSseEvents(onRawLine = { raw.append(it); progress.progress() }, onLine = progress::check) { sse ->
                    val data = sse.data
                    if (!sawSse && data.isNotBlank()) sawSse = true
                    if (data == "[DONE]") {
                        sawTerminal = true
                        // 明确终止：不再等 EOF（阻塞读会一直挂着）。
                        return@readSseEvents false
                    }
                    if (data.isBlank()) return@readSseEvents true
                    val chunk = runCatching { Json.parseToJsonElement(data) as? JsonObject }.getOrNull()
                        ?: return@readSseEvents true
                    sawSse = true
                    // usage-only 末块（choices 为空）也要处理：先于 choices 解析。
                    usageAccumulator.accept(UsageParser.parse(chunk, "chat-completions"))
                    citations += extractCitations(chunk["citations"])
                    val choice = (chunk["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
                        ?: return@readSseEvents true
                    val reason = (choice["finish_reason"] as? JsonPrimitive)?.contentOrNull
                    if (reason != null) {
                        progress.progress()
                        finishReason = reason
                        // 有 finish_reason 就是一次合法的收尾（长度上限或被内容过滤都算）。
                        sawTerminal = true
                        // 保留后续 usage-only 末块（choices 为空），直到 [DONE] 或 EOF。
                    }
                    val message = (choice["delta"] as? JsonObject) ?: (choice["message"] as? JsonObject)
                        ?: return@readSseEvents true
                    citations += extractCitations(message["annotations"])
                    citations += extractCitations(message["citations"])
                    // 有的网关把 usage 挂在 choice 上。
                    usageAccumulator.accept(UsageParser.parse(choice, "chat-completions"))
                    extractText(
                        message["reasoning_content"] ?: message["reasoning"] ?: message["reasoning_details"],
                    ).takeIf { it.isNotEmpty() }?.let {
                        progress.progress()
                        stream.appendReasoning(it)
                    }
                    extractText(message["content"]).takeIf { it.isNotEmpty() }?.let {
                        progress.progress()
                        stream.appendAnswer(it)
                    }
                    true
                }
                if (!sawSse) {
                    val root = runCatching { Json.parseToJsonElement(raw.toString()) as? JsonObject }.getOrNull()
                        ?: throw ModelException(ModelException.Kind.INVALID_RESPONSE, "模型返回不是合法 JSON")
                    val choice = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
                    val message = choice?.get("message") as? JsonObject
                    citations += extractCitations(root["citations"])
                    citations += extractCitations(message?.get("annotations"))
                    citations += extractCitations(message?.get("citations"))
                    finishReason = (choice?.get("finish_reason") as? JsonPrimitive)?.contentOrNull
                    usageAccumulator.accept(UsageParser.parse(root, "chat-completions"))
                    val reasoningText = extractText(
                        message?.get("reasoning_content") ?: message?.get("reasoning") ?: message?.get("reasoning_details"),
                    )
                    val answerText = extractText(message?.get("content"))
                    if (reasoningText.isNotEmpty()) stream.appendReasoning(reasoningText)
                    if (answerText.isNotEmpty()) stream.appendAnswer(answerText)
                    sawTerminal = true
                } else if (!sawTerminal) {
                    // 即使已有部分正文，没有终止事件的 EOF 仍是断流，不能保存为完整回答。
                    throw ModelException(
                        ModelException.Kind.NETWORK,
                        "流式响应没有正常结束（未收到终止标记），已按中断处理",
                    )
                }
                // usage 上报：**每次真实 HTTP 调用都要上报一次**。
                // 供应商没给 usage 字段时上报 null（「未知」），不能跳过 ——
                // 跳过会让「缺字段的调用」从统计里凭空消失，覆盖率随之虚高。
                val usage = usageAccumulator.result()
                return StreamOutput(
                    stream.answer.toString(),
                    stream.reasoning.toString(),
                    finishReason,
                    citations,
                    usage,
                )
            }
        } finally {
            onUsage(usageAccumulator.result())
        }
    }

    private fun extractCitations(element: JsonElement?): List<Citation> = (element as? JsonArray).orEmpty()
        .mapNotNull { annotation ->
            if (annotation is JsonPrimitive) {
                val url = annotation.contentOrNull?.trim().orEmpty()
                return@mapNotNull url.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                    ?.let { Citation("", it) }
            }
            val obj = annotation as? JsonObject ?: return@mapNotNull null
            val citation = (obj["url_citation"] as? JsonObject) ?: obj
            val url = (citation["url"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (!url.startsWith("https://") && !url.startsWith("http://")) return@mapNotNull null
            val title = (citation["title"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
            Citation(title, url)
        }

}

internal fun buildChatPayload(
    configured: ConfiguredModel,
    messages: List<ChatMessage>,
    imageBase64s: List<String>,
    prompt: PromptSegments,
    stream: Boolean,
    webSearchEnabled: Boolean = false,
): JsonObject = buildJsonObject {
    put("model", configured.model)
    put("temperature", 0.4)
    put("stream", stream)
    configured.conversationMode?.let { mode ->
        solveOutputFormatFields(mode, configured.capability, AiApiProtocol.CHAT_COMPLETIONS)
            .forEach { (key, value) -> put(key, value) }
    }
    ModelGenerationParameters.fields(
        baseUrl = configured.baseUrl,
        model = configured.model,
        effort = configured.reasoningEffort,
        protocol = AiApiProtocol.CHAT_COMPLETIONS,
        finalAnswer = configured.finalAnswer,
        capability = configured.capability,
    ).forEach { (key, value) -> put(key, value) }
    // Chat Completions 的联网方式各家不同，必须分开写：
    // - 小米 MiMo：在 tools 里声明 web_search（配 force_search 强制检索），已实测可用；
    // - 其它（如 DeepSeek）：tools 只接受 type=function，塞 web_search 会直接 400
    //   （unknown variant `web_search`），改用顶层 web_search 开关字段。
    if (webSearchEnabled) {
        if (isMiMoEndpoint(configured.baseUrl)) {
            put("tools", buildJsonArray {
                add(buildJsonObject { put("type", "web_search"); put("force_search", true) })
            })
        } else {
            put("web_search", buildJsonObject { put("enabled", true) })
        }
    }
    put("messages", buildJsonArray {
        add(buildJsonObject { put("role", "system"); put("content", prompt.stableSystem) })
        promptMessageSequence(messages, imageBase64s, prompt).forEach { message ->
            add(buildJsonObject {
                put("role", message.role)
                if (message.imageBase64s.isNotEmpty()) {
                    put("content", buildJsonArray {
                        if (message.content.isNotBlank()) add(buildJsonObject {
                            put("type", "text"); put("text", message.content)
                        })
                        message.imageBase64s.forEach { base64 -> add(buildJsonObject {
                            put("type", "image_url")
                            put("image_url", buildJsonObject { put("url", "data:image/jpeg;base64,$base64") })
                        }) }
                    })
                } else put("content", message.content)
            })
        }
    })
}

/** 把用户填的接口地址规范化成 chat completions 端点。 */
internal fun completionsUrl(baseUrl: String): String {
    val trimmed = baseUrl.trim().trimEnd('/')
    return if (trimmed.endsWith("/chat/completions")) trimmed else "$trimmed/chat/completions"
}
