package com.moge.app.data.llm

import com.moge.app.data.credential.AiApiProtocol
import com.moge.app.data.credential.AiReasoningEffort
import com.moge.app.data.llm.ModelClient.Citation
import com.moge.app.data.llm.ModelClient.Companion.MAX_REASONING_CAPTURE_CHARS
import com.moge.app.data.llm.ModelClient.Companion.RECOVERY_REASONING_CHARS
import com.moge.app.data.parse.ParsedReply
import com.moge.app.domain.ConversationMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Responses has its own event vocabulary, terminal conditions and fallback rules. */
internal class ResponsesProtocol(private val client: OkHttpClient) {
    suspend fun complete(
        model: ConfiguredModel,
        messages: List<ChatMessage>,
        imageBase64s: List<String>,
        prompt: PromptSegments,
        forceWebSearch: Boolean,
        onUsage: (UsageSample?) -> Unit,
        onEvent: suspend (StreamEvent) -> Unit,
        webSearchEnabled: Boolean = true,
        responseFormat: ConversationResponse = ConversationResponse(ConversationMode.SOLVE),
        allowRecovery: Boolean = true,
    ): ParsedReply {
        val configured = model.copy(requestWebSearch = webSearchEnabled)
        suspend fun finish(output: DeepSeekResponsesOutput, warning: String? = null): ParsedReply {
            if (allowRecovery && output.text.isBlank() && (output.thinking.isNotBlank() || output.truncated)) {
                onEvent(StreamEvent.ReasoningDelta("\n\n…正在补全最终回答…\n"))
                onEvent(StreamEvent.AnswerReset)
                val recoveryMessages = messages.mapIndexed { index, message ->
                    if (index == messages.indexOfLast { it.role == "user" } && imageBase64s.isNotEmpty()) message.copy(imageBase64s = imageBase64s) else message
                } + listOf(ChatMessage("assistant", "上一轮分析仅供核对：\n" + output.thinking.takeLast(RECOVERY_REASONING_CHARS)),
                    ChatMessage("user", responseFormat.recoveryInstruction))
                val recovered = complete(configured.copy(reasoningEffort = AiReasoningEffort.LOW, finalAnswer = true),
                    recoveryMessages, emptyList(), finalAnswerPrompt(prompt, configured.reasoningEffort), false,
                    onUsage, onEvent, false, responseFormat, allowRecovery = false)
                return withCitations(recovered.copy(rawReasoning = (output.thinking + recovered.rawReasoning).takeLast(MAX_REASONING_CAPTURE_CHARS)), output.citations, prompt.answerLanguage)
            }
            return finalizeResponsesReply(output, warning, webSearchEnabled, responseFormat, prompt.answerLanguage)
        }
        // 先尝试**真正的逐片流式**：Responses 端点支持 stream 时，
        // response.output_text.delta 会随生成逐片到达，用户能在结束前看到正文。
        //
        // 回退条件被刻意收得很窄（见 [StreamUnsupportedSignal] 的抛出点）：
        // 只有「端点明确拒绝 stream 参数」或「端点根本没按 SSE 回、且尚未产出任何正文」
        // 才回退。401/403/429、超时、response.failed、已产生正文后的断流
        // 都是**真实错误**，直接中断，绝不换协议重发（那会重复计费并混合两部分正文）。
        val streamed = try {
            executeResponsesStreaming(
                configured, messages, imageBase64s, prompt, forceWebSearch, onUsage, onEvent,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: StreamUnsupportedSignal) {
            null
        } catch (e: StreamNonSseSignal) {
            // 端点回了 HTTP 200 + JSON（忽略了 stream 参数）：**就地解析**，
            // 不再发第二次请求。早先这里把已经拿到的 200 JSON 丢掉重发一次，
            // 等于白花一次计费请求。
            return finish(
                e.parsed,
                warning = "Responses 接口未启用流式，本次正文在生成结束后展示",
            )
        }
        if (streamed != null) {
            return finish(streamed.output)
        }
        // 走到这里说明流式请求被端点**明确拒绝**（StreamUnsupportedSignal）：
        // 才允许再发一次非流式请求。
        val payload = buildDeepSeekResponsesPayload(
            configured, messages, imageBase64s, prompt, forceWebSearch,
        )
        val request = Request.Builder()
            .url(deepSeekResponsesUrl(configured.baseUrl))
            .header("Authorization", "Bearer ${configured.apiKey}")
            .post(payload.toString().toRequestBody(modelJsonMediaType))
            .build()
        val body = executeBudgetedJsonRequest(client, request, payload, "responses", onUsage)
        return finish(parseDeepSeekResponses(body.toString()),
            warning = "Responses 接口未启用流式，本次正文在生成结束后展示")
    }

    /** Responses 流式路径中「端点不支持」的信号，用于静默回退完整读取。 */
    private class StreamUnsupportedSignal(message: String) : Exception(message)

    /**
     * 端点返回了 HTTP 200 但**不是 SSE**（忽略了 `stream` 参数）。
     *
     * 携带**已经解析好的**输出，调用方就地使用 —— 不再发第二次请求。
     */
    private class StreamNonSseSignal(
        val parsed: DeepSeekResponsesOutput,
        val usage: UsageSample?,
        message: String,
    ) : Exception(message)

    private data class ResponsesStreamResult(
        val output: DeepSeekResponsesOutput,
        val usage: UsageSample?,
    )

    /**
     * Responses API 的真实流式读取。
     *
     * 只解析**实际事件**（SSE `event:`/`data:` 对），把
     * `response.output_text.delta` 作为增量正文、`response.reasoning_summary_text.delta`
     * 作为增量推理分别上报；`response.output_text.annotation.added` 收集来源；
     * `response.completed` 里取最终 usage。
     *
     * 抛 [StreamUnsupportedSignal] 表示「这个端点不支持流式」，由调用方回退。
     */
    private suspend fun executeResponsesStreaming(
        configured: ConfiguredModel,
        messages: List<ChatMessage>,
        imageBase64s: List<String>,
        prompt: PromptSegments,
        forceWebSearch: Boolean,
        onUsage: (UsageSample?) -> Unit,
        onEvent: suspend (StreamEvent) -> Unit,
        negotiation: GenerationParameterNegotiation? = null,
    ): ResponsesStreamResult {
        val parameters = negotiation ?: GenerationParameterNegotiation(JsonObject(
            buildDeepSeekResponsesPayload(
                configured, messages, imageBase64s, prompt, forceWebSearch,
            ) + ("stream" to JsonPrimitive(true)),
        ))
        val payload = parameters.payload
        val request = Request.Builder()
            .url(deepSeekResponsesUrl(configured.baseUrl))
            .header("Authorization", "Bearer ${configured.apiKey}")
            .post(payload.toString().toRequestBody(modelJsonMediaType))
            .build()
        val usageAccumulator = UsageAccumulator("responses")
        var usageReported = false
        currentCoroutineContext().ensureActive()
        try {
        val response = withModelNetworkErrors { OkHttpCancellation.execute(client, request) }
        return response.use { resp ->
            if (!resp.isSuccessful) {
                val body = resp.body?.string().orEmpty()
                if (resp.code == 404) throw ModelException(
                    ModelException.Kind.SERVER,
                    "Responses 请求返回 HTTP 404；请核对接口地址和模型名。若此网关仅提供 Chat Completions，请在模型设置切换接口协议",
                )
                // 401/403/429 是**鉴权或限流**问题，换一种协议再发一次毫无意义，
                // 而且会重复计费。只有明确的「不支持该参数/工具」才允许回退。
                if (resp.code == 401 || resp.code == 403) {
                    throw ModelException(
                        ModelException.Kind.UNAUTHORIZED,
                        "API 密钥被拒绝（HTTP ${resp.code}）",
                    )
                }
                if (resp.code == 429) {
                    throw ModelException(
                        ModelException.Kind.SERVER,
                        "请求被限流（HTTP 429）：${body.take(200).ifEmpty { "请稍后重试" }}",
                    )
                }
                if (isStreamUnsupportedResponse(resp.code, body)) {
                    throw StreamUnsupportedSignal("HTTP ${resp.code}: ${body.take(160)}")
                }
                // 其余 4xx/5xx 都是**真实错误**，直接中断，不再换协议重发。
                throw ModelException(
                    ModelException.Kind.SERVER,
                    "模型接口返回 HTTP ${resp.code}：${body.take(2048).ifEmpty { "无返回内容" }}",
                    rejectedHttpStatus = resp.code,
                )
            }
            val body = resp.body ?: throw ModelException(
                ModelException.Kind.INVALID_RESPONSE,
                "DeepSeek 没有返回响应体",
            )
            val contentType = resp.header("Content-Type").orEmpty()
            val stream = SseStreamAccumulator(onEvent)
            val text = stream.answer
            val thinking = stream.reasoning
            var truncated = false
            val citations = mutableListOf<Citation>()
            var searched = false
            var sawEvent = false
            var sawCompleted = false
            var streamError: String? = null
            var failedTerminal = false
            // 非 SSE 的 200 响应体：原样留存，供就地解析（不重发请求）。
            val rawStreamBody = StringBuilder()
            val source = body.source()
            val progress = GenerationProgressWatchdog()
            source.readSseEvents(onRawLine = { rawStreamBody.append(it); progress.progress() }, onLine = progress::check) { sse ->
                val data = sse.data
                if (data.isEmpty() || data == "[DONE]") return@readSseEvents true
                val chunk = runCatching { Json.parseToJsonElement(data) as? JsonObject }.getOrNull()
                    ?: return@readSseEvents true
                sawEvent = true
                // JSON 里没有 type 时，用 SSE 的 event 名当类型。
                val type = (chunk["type"] as? JsonPrimitive)?.contentOrNull ?: sse.name.orEmpty()
                when (type) {
                    "response.output_text.delta" -> {
                        val delta = (chunk["delta"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                        if (delta.isNotEmpty()) {
                            progress.progress()
                            stream.appendAnswer(delta)
                        }
                    }
                    "response.reasoning_summary_text.delta", "response.reasoning_text.delta" -> {
                        val delta = (chunk["delta"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                        if (delta.isNotEmpty()) {
                            progress.progress()
                            stream.appendReasoning(delta)
                        }
                    }
                    "response.output_text.annotation.added" -> {
                        extractDeepSeekCitations(chunk["annotation"], citations)
                        searched = true
                    }
                    "response.web_search_call.searching", "response.web_search_call.completed" -> searched = true
                    "response.completed" -> {
                        sawCompleted = true
                        val respObj = chunk["response"] as? JsonObject
                        usageAccumulator.accept(
                            (respObj?.get("usage") as? JsonObject)?.let {
                                UsageParser.parseUsageObject(it, "responses")
                            },
                        )
                        // completed 里带有完整的 output：用它补齐 citations 与 searched 标记，
                        // 但**正文以增量累积为准**（两者应一致，增量已实时展示过）。
                        respObj?.let { final ->
                            val parsed = parseDeepSeekResponses(final.toString())
                            citations += parsed.citations
                            if (parsed.searched) searched = true
                            if (text.isEmpty() && parsed.text.isNotEmpty()) {
                                stream.appendAnswer(parsed.text)
                            }
                            if (thinking.isEmpty() && parsed.thinking.isNotEmpty()) {
                                stream.appendReasoning(parsed.thinking)
                            }
                        }
                        // 成功终态已收齐（usage 也在上面取过）：不再等 EOF。
                        return@readSseEvents false
                    }
                    "response.failed", "error" -> {
                        failedTerminal = true
                        streamError = (chunk["message"] as? JsonPrimitive)?.contentOrNull
                            ?: ((chunk["error"] as? JsonObject)?.get("message") as? JsonPrimitive)?.contentOrNull
                            ?: "服务端报告失败"
                    }
                    // 明确的不完整终态：同样不得重发，按失败处理。
                    "response.incomplete" -> {
                        val terminal = chunk["response"] as? JsonObject
                        if ((terminal?.get("incomplete_details") as? JsonObject)?.get("reason")?.jsonPrimitive?.contentOrNull == "max_output_tokens") {
                            truncated = true
                            sawCompleted = true
                            usageAccumulator.accept(terminal["usage"]?.let { it as? JsonObject }?.let { UsageParser.parseUsageObject(it, "responses") })
                            val parsed = parseDeepSeekResponses(terminal.toString())
                            citations += parsed.citations
                            searched = searched || parsed.searched
                            if (text.isEmpty() && parsed.text.isNotEmpty()) stream.appendAnswer(parsed.text)
                            if (thinking.isEmpty()) stream.appendReasoning(parsed.thinking, publish = false)
                            return@readSseEvents false
                        } else {
                            failedTerminal = true
                            streamError = "服务端返回了不完整的结果（response.incomplete）"
                        }
                    }
                    else -> Unit
                }
                // 失败/不完整终态已是明确结论：停止读取（keep-open 连接不能等 EOF），
                // 错误由下面的既有失败路径抛出，绝不重发。
                !failedTerminal
            }
            // 兼容路径判据：Content-Type 明确是 JSON 且不是 event-stream。
            // 只有在这种「端点根本没按 SSE 回」的情况下才允许就地解析，
            // 且必须**尚未产生任何正文**（否则会丢掉已经展示给用户的内容）。
            val looksJson = contentType.contains("application/json", ignoreCase = true) &&
                !contentType.contains("event-stream", ignoreCase = true)
            // response.failed / error：这是服务端明确的失败终态，**不得**协议回退重发。
            streamError?.let {
                throw ModelException(ModelException.Kind.SERVER, "联网搜索请求失败：$it")
            }
            // 端点忽略 stream 参数、直接回完整 JSON：**就地解析**这份 200 响应体，
            // 绝不丢弃后重发（那会白花一次计费请求）。
            // 只有在**没有任何正文**时才允许这样做。
            if (looksJson && !sawEvent && text.isEmpty() && thinking.isEmpty()) {
                val jsonText = rawStreamBody.toString()
                val usage = runCatching {
                    val root = Json.parseToJsonElement(jsonText) as? JsonObject
                    (root?.get("usage") as? JsonObject)?.let {
                        UsageParser.parseUsageObject(it, "responses")
                    }
                }.getOrNull()
                usageAccumulator.accept(usage)
                val parsed = parseDeepSeekResponses(jsonText)
                throw StreamNonSseSignal(
                    parsed = parsed,
                    usage = usage,
                    message = "端点未按 SSE 返回（Content-Type=$contentType）",
                )
            }
            // 有 event 但从未出现 completed：EOF 属于**断流**，不能当成功保存。
            if (sawEvent && !sawCompleted && !failedTerminal) {
                throw ModelException(
                    ModelException.Kind.NETWORK,
                    "流式响应没有正常结束（未收到 response.completed），已按中断处理",
                )
            }
            if (!sawEvent && text.isEmpty() && thinking.isEmpty()) {
                // 既没有事件、也没有正文、也不是明确 JSON：空响应。
                throw ModelException(
                    ModelException.Kind.INVALID_RESPONSE,
                    "DeepSeek 返回了空响应体",
                )
            }
            ResponsesStreamResult(
                DeepSeekResponsesOutput(
                    text = text.toString(),
                    thinking = thinking.toString(),
                    citations = citations,
                    searched = searched || citations.isNotEmpty(),
                    truncated = truncated,
                ),
                usageAccumulator.result(),
            )
        }
        } catch (error: ModelException) {
            val compatible = parameters.afterRejection(error)
            if (compatible == null) throw error
            // Record the rejected HTTP before the retry, in request order.
            usageReported = true
            onUsage(usageAccumulator.result())
            return executeResponsesStreaming(configured, messages, imageBase64s, prompt, forceWebSearch,
                onUsage, onEvent, parameters)
        } finally {
            if (!usageReported) onUsage(usageAccumulator.result())
        }
    }

    /**
     * 这个 4xx 是否**明确表示端点不接受 stream**。
     *
     * 判据必须窄：只有响应体里出现「不支持/未知参数 `stream`」这类**明确措辞**
     * 才算。早先的实现把所有非 401/403 的 4xx 都当成「不支持流式」并重发一次，
     * 于是限流(429)、参数错误、内容策略拒绝都会**多花一次计费请求**。
     */
    /**
     * 这个 4xx 是否**明确表示端点不接受 `stream` 参数**。
     *
     * 回退（换协议重发一次）的代价是**多一次计费请求**，而且如果第一次其实
     * 已经开始输出，两次响应的正文还会被混在一起。所以判据必须很窄 ——
     * 只有响应体**明确点名 `stream` 参数**才算：
     *
     * - ✅ `Unknown parameter: 'stream'` / `unsupported parameter: stream`
     *   / `stream is not supported` / API 文档式的「不支持 stream」；
     * - ❌ 泛化的 `invalid_request_error`、`unsupported`、`unknown parameter`
     *   —— 这些是 OpenAI 兼容端点的**通用错误外壳**，出现在几乎所有 400 上
     *   （提示词非法、参数类型错、内容策略拒绝……）。早先只要正文里同时出现
     *   "stream" 和 "invalid_request_error" 就回退，于是**任意 400 都会重发一次**。
     */
    private fun isStreamUnsupportedResponse(code: Int, body: String): Boolean =
        isStreamParameterRejected(code, body)

    /** Responses 路径共用的收尾：正文、来源与联网说明。 */
    private fun finalizeResponsesReply(
        output: DeepSeekResponsesOutput,
        extraWarning: String? = null,
        webSearchRequested: Boolean = true,
        response: ConversationResponse = ConversationResponse(ConversationMode.SOLVE),
        language: com.moge.app.data.prefs.AppLanguage,
    ): ParsedReply {
        val answer = output.text.trim()
        if (answer.isEmpty()) {
            throw ModelException(
                ModelException.Kind.INVALID_RESPONSE,
                "DeepSeek 未返回有效内容",
            )
        }
        val parsed = try {
            response.parse(answer)
        } catch (e: Exception) {
            throw ModelException(
                ModelException.Kind.INVALID_RESPONSE,
                "无法解析模型返回：${e.message ?: "未知错误"}",
            )
        }
        val warnings = buildList {
            if (webSearchRequested && !output.searched) {
                add(
                    "已按联网模式请求，但服务端没有返回任何搜索记录或来源" +
                        "（接口可能忽略了 web_search 工具），本次实际是离线回答",
                )
            }
            if (extraWarning != null) add(extraWarning)
        }
        val noted = if (warnings.isEmpty()) parsed else parsed.copy(warnings = parsed.warnings + warnings)
        return withCitations(noted.copy(rawReasoning = output.thinking, truncated = output.truncated), output.citations, language)
    }

}

internal fun buildDeepSeekResponsesPayload(
    configured: ConfiguredModel,
    messages: List<ChatMessage>,
    imageBase64s: List<String>,
    prompt: PromptSegments,
    forceWebSearch: Boolean,
): JsonObject = buildJsonObject {
    put("model", configured.model)
    ModelGenerationParameters.fields(configured.baseUrl, configured.model, configured.reasoningEffort,
        AiApiProtocol.RESPONSES, configured.finalAnswer, configured.capability).forEach { (key, value) -> put(key, value) }
    configured.conversationMode?.let { mode ->
        solveOutputFormatFields(mode, configured.capability, AiApiProtocol.RESPONSES)
            .forEach { (key, value) -> put(key, value) }
    }
    // Fixed rules stay in instructions; each historical turn keeps its original context in input.
    put("instructions", prompt.stableSystem)
    if (configured.requestWebSearch) put("tools", buildJsonArray { add(buildJsonObject { put("type", "web_search") }) })
    // 用户明确开启搜索时强制调用：默认 auto 时模型可能完全不用这个工具。
    if (forceWebSearch) {
        put("tool_choice", buildJsonObject { put("type", "web_search") })
    }
    put("input", buildJsonArray {
        promptMessageSequence(messages, imageBase64s, prompt).forEach { message ->
            add(buildJsonObject {
                put("role", message.role)
                if (message.imageBase64s.isNotEmpty()) {
                    put("content", buildJsonArray {
                        if (message.content.isNotBlank()) add(buildJsonObject {
                            put("type", "input_text"); put("text", message.content)
                        })
                        message.imageBase64s.forEach { base64 -> add(buildJsonObject {
                            put("type", "input_image"); put("image_url", "data:image/jpeg;base64,$base64")
                        }) }
                    })
                } else put("content", message.content)
            })
        }
    })
}

/**
 * 这个 4xx 是否**明确表示端点不接受 `stream` 参数**（是否可以安全回退）。
 *
 * 抽成纯函数是为了能直接单测：回退一次 = 多一次计费请求，
 * 判宽了会重复计费，判窄了会让兼容端点无法工作。
 *
 * 判据（见 [AssistantModelClient.isStreamUnsupportedResponse] 的说明）：
 * 必须**同时**满足「点名了 stream 参数」与「明确说不支持/未知」。
 * 泛化的 `invalid_request_error` / `unsupported` 单独出现**不算** ——
 * 它们是 OpenAI 兼容端点的通用错误外壳，几乎出现在所有 400 上。
 */
internal fun isStreamParameterRejected(code: Int, body: String): Boolean {
    // 401/403 鉴权、429 限流都**不是**「不支持 stream」：换协议重发毫无意义，
    // 而且会多花一次请求（限流下还会加重限流）。
    if (code !in 400..499) return false
    if (code == 401 || code == 403 || code == 429) return false
    val lower = body.lowercase()
    // ① 必须点名 `stream` 参数本身。
    val namesStreamParameter = listOf(
        "stream'", "stream\"", "stream`",
        "parameter stream", "parameter: stream",
        "stream parameter", "stream 参数",
    ).any { it in lower } || lower.trim().endsWith("stream") ||
        Regex("\\bstream\\s+(?:is\\s+)?(?:not supported|unsupported)\\b|(?:does not support|unsupported)\\s+stream\\b").containsMatchIn(lower)
    if (!namesStreamParameter) return false
    // ② 必须明确表达「不支持 / 未知 / 不接受」。
    return listOf(
        "unsupported", "not supported", "does not support", "不支持",
        "未知参数", "unknown parameter", "unrecognized parameter",
        "unrecognised parameter", "invalid parameter", "不接受的参数",
    ).any { it in lower }
}

/** 归一化到 DeepSeek OpenAI Responses API 端点。 */
internal fun deepSeekResponsesUrl(baseUrl: String): String {
    val trimmed = baseUrl.trim().trimEnd('/')
        .removeSuffix("/chat/completions")
        .removeSuffix("/v1")
    return "${trimmed.trimEnd('/')}/v1/responses"
}
