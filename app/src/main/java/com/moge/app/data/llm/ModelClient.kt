package com.moge.app.data.llm

import android.util.Log
import com.moge.app.core.IoDispatcher
import com.moge.app.data.credential.AiApiProtocol
import com.moge.app.data.credential.AiCredentialStore
import com.moge.app.data.credential.AiReasoningEffort
import com.moge.app.data.credential.AiSearchProtocol
import com.moge.app.data.document.DocumentAgentClient
import com.moge.app.data.llm.tools.SolveToolClient
import com.moge.app.data.parse.ParsedReply
import com.moge.app.data.prefs.SettingsRepository
import com.moge.app.domain.ConversationMode
import com.moge.app.domain.SolveMode
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** 直连大模型异常。界面据此给出「未配置 / 密钥错误 / 网络 / 服务异常」等提示。 */
class ModelException(
    val kind: Kind,
    message: String,
    /**
     * 是否允许回退到「离线 Chat Completions」路径。
     *
     * **默认 false**：绝大多数错误（401/403/429、超时、断流、服务端失败）
     * 换协议重发都会重复计费，甚至把两次响应的正文混在一起。
     * 只有「联网搜索这一层明确不可用」这类兼容性信号才置 true。
     */
    val isSearchFallbackAllowed: Boolean = false,
    /** Status of a rejected HTTP request, before any generated content. */
    val rejectedHttpStatus: Int? = null,
) : Exception(message) {
    enum class Kind { NOT_CONFIGURED, CONFIG_INVALID, UNAUTHORIZED, NETWORK, SERVER, INVALID_RESPONSE }
}

/** 流式输出的增量事件。 */
sealed interface StreamEvent {
    data class ReasoningDelta(val text: String) : StreamEvent
    data class AnswerDelta(val text: String) : StreamEvent
    data object AnswerReset : StreamEvent
    data class Figures(val drafts: Map<Int, com.moge.app.data.parse.LiveFigureDraft>) : StreamEvent
}

/**
 * App 直连 OpenAI 兼容 大模型接口。
 *
 * 接口地址、模型名、密钥全部由用户在设置页填写，换任意一家 OpenAI 兼容服务
 * （DeepSeek / 月之暗面 / 智谱 / OpenAI / OpenRouter 等）都不需要改代码。
 * 密钥由 [AiCredentialStore] 用 Android Keystore 加密，不进备份。
 *
 * 系统提示词内置在 [SYSTEM_PROMPT]，由 [PromptAssembler] 分段组装后随请求发出。
 */
@Singleton
class ModelClient @Inject constructor(
    private val settings: SettingsRepository,
    private val credentialStore: AiCredentialStore,
    @param:IoDispatcher private val io: CoroutineDispatcher,
    private val documentAgent: DocumentAgentClient? = null,
    private val solveToolClient: SolveToolClient? = null,
) {
    private val capabilityCatalog = ModelCapabilityCatalog()

    /** Allow slow first tokens and pauses in reasoning; cancellation still closes the socket immediately. */
    private val client = ModelTransport.create()

    private val modelList = ModelListFetcher(credentialStore, capabilityCatalog)
    private val probe get() = ModelConnectionProbe(client, credentialStore, capabilityCatalog, modelList, io)

    /** Model operations share the IO dispatcher and classify failures throughout body consumption. */
    private suspend fun <T> modelRequest(block: suspend () -> T): T = withContext(io) {
        withModelNetworkErrors { block() }
    }

    suspend fun isConfigured(): Boolean = withContext(io) { credentialStore.resolveActiveIdentity() != null }

    suspend fun isVisionEnabled(): Boolean = withContext(io) {
        credentialStore.activeProfile()?.visionEnabled ?: false
    }

    /**
     * 流式发送一轮对话，结束后解析结构化回复。
     *
     * [imageBase64s] 非空时，以 OpenAI 兼容的 vision 内容块附在当前问题上；
     * 只有多模态模型才应传图（由准备阶段按照片路线决定）。
     *
     * [webSearchEnabled] 为 true 且协议未关闭时：
     * - Responses 协议 → 走服务端内置联网搜索；
     * - Chat Completions 协议 → 注入 web_search 工具（如小米 MiMo）。
     *
     * 联网降级与「服务端没真的搜索」都会在 [ParsedReply.warnings] 里留下说明，
     * 最终由界面展示给用户——静默降级会让联网问题完全无法定位。
     */
    suspend fun chatStreaming(
        messages: List<ChatMessage>,
        imageBase64s: List<String> = emptyList(),
        solveMode: SolveMode = SolveMode.DETAILED,
        webSearchEnabled: Boolean = false,
        forceWebSearch: Boolean = false,
        /** 每次**真实 HTTP 调用**上报一次本次 usage（缺失上报 null）。 */
        onUsage: (UsageSample?) -> Unit = {},
        /**
         * 重试/续写用的**不可变请求策略**：钉下档案 id、安全端点身份与推理档位。
         * null 表示走当前活动档案（新提交）。整轮 HTTP（含恢复/回退）只用
         * 这里解析出的那一份配置，中途绝不重读活动档案。
         */
        policy: RequestPolicy? = null,
        onEvent: suspend (StreamEvent) -> Unit,
    ): ParsedReply = NetworkAnswerRecovery.run(
        ConversationResponse(policy?.conversationMode ?: ConversationMode.SOLVE), policy?.autoResumeOnNetworkLoss == true,
        messages, imageBase64s, onEvent, turnContext = policy?.prompt?.volatileSystem.orEmpty(),
    ) { history, images, recovering, events ->
        chatStreamingOnce(history, images, solveMode, webSearchEnabled && !recovering, forceWebSearch && !recovering, onUsage, policy, events)
    }

    private suspend fun chatStreamingOnce(
        messages: List<ChatMessage>, imageBase64s: List<String>, solveMode: SolveMode,
        webSearchEnabled: Boolean, forceWebSearch: Boolean, onUsage: (UsageSample?) -> Unit,
        policy: RequestPolicy?, onEvent: suspend (StreamEvent) -> Unit,
    ): ParsedReply = modelRequest {
        val response = ConversationResponse(policy?.conversationMode ?: ConversationMode.SOLVE)
        val configured = resolveConfigured(policy).copy(conversationMode = response.mode)
        var prompt = PromptAssembler.reusablePrompt(policy?.prompt, solveMode, response.mode) ?: settings.current().let { prefs -> PromptAssembler.assemble(
            protocol = SYSTEM_PROMPT,
            nickname = prefs.nickname,
            reasoningEffort = configured.reasoningEffort,
            solveMode = solveMode,
            conversationMode = response.mode,
            answerLanguage = policy?.prompt?.answerLanguage ?: prefs.answerLanguage,
        ) }
        val searchProtocol = effectiveSearchProtocol(configured.baseUrl, configured.searchProtocol)
        // 联网开关用**本轮生效值**（重试时来自快照，不是当前设置）。
        val webSearchOn = webSearchEnabled &&
            configured.effectiveWebSearchEnabled &&
            searchProtocol != AiSearchProtocol.OFF
        val apiProtocol = configured.apiProtocol ?: when {
            webSearchOn && searchProtocol == AiSearchProtocol.RESPONSES -> AiApiProtocol.RESPONSES
            else -> AiApiProtocol.CHAT_COMPLETIONS
        }
        var toolFallback = false
        if (response.mode == ConversationMode.SOLVE && solveToolClient != null && configured.capability?.supportsFunctionTools != false) {
            val payload = if (apiProtocol == AiApiProtocol.RESPONSES) buildDeepSeekResponsesPayload(
                configured.copy(requestWebSearch = webSearchOn), messages, imageBase64s, prompt, forceWebSearch && webSearchOn,
            ) else buildChatPayload(configured, messages, imageBase64s, prompt, stream = true,
                webSearchEnabled = webSearchOn && searchProtocol == AiSearchProtocol.CHAT_COMPLETIONS)
            val request = Request.Builder()
                .url(if (apiProtocol == AiApiProtocol.RESPONSES) deepSeekResponsesUrl(configured.baseUrl) else completionsUrl(configured.baseUrl))
                .header("Authorization", "Bearer ${configured.apiKey}")
                .post(payload.toString().toRequestBody(modelJsonMediaType)).build()
            val result = solveToolClient.run(client, request, payload, apiProtocol, messages, configured.visionEnabled,
                ModelGenerationParameters.fields(configured.baseUrl, configured.model, configured.reasoningEffort,
                    apiProtocol, finalAnswer = true, capability = configured.capability), onUsage, onEvent,
                recoverySystem = finalAnswerPrompt(prompt, configured.reasoningEffort).stableSystem,
                autoResumeOnNetworkLoss = policy?.autoResumeOnNetworkLoss == true)
            if (result != null) return@modelRequest withCitations(result.reply, result.citations, prompt.answerLanguage)
            toolFallback = true
        }
        // Legacy/test clients and declared/rejected endpoints keep the complete inline figure contract.
        if (response.mode == ConversationMode.SOLVE) prompt = prompt.copy(
            stableSystem = prompt.stableSystem.replace(SOLVE_SYSTEM_PROMPT, LEGACY_SOLVE_SYSTEM_PROMPT),
        )
        fun noteCompatibility(reply: ParsedReply): ParsedReply = if (toolFallback) reply.copy(
            warnings = reply.warnings + "当前接口不支持绘图工具，已使用兼容绘图协议",
        ) else reply
        if (messages.any { it.documentPaths.isNotEmpty() }) {
            return@modelRequest noteCompatibility(run {
                (documentAgent ?: throw ModelException(ModelException.Kind.CONFIG_INVALID, "文档分析模块不可用"))
                    .run(client, configured.baseUrl, configured.model, configured.apiKey, apiProtocol,
                    configured.visionEnabled, promptMessageSequence(messages, imageBase64s, prompt), emptyList(),
                    prompt.stableSystem,
                    webSearchOn, forceWebSearch, onUsage, onEvent,
                    requireRead = messages.lastOrNull { it.role == "user" }?.documentReadRequired == true,
                    conversationMode = response.mode, reasoningEffort = configured.reasoningEffort,
                    capability = configured.capability)
            })
        }
        var searchNote: String? = null
        if (apiProtocol == AiApiProtocol.RESPONSES) {
            try {
                return@modelRequest noteCompatibility(ResponsesProtocol(client).complete(
                    configured, messages, imageBase64s, prompt, forceWebSearch, onUsage, onEvent, webSearchOn, response,
                ))
            } catch (e: CancellationException) {
                throw e
            } catch (e: ModelException) {
                // ⚠️ **真实的服务端/鉴权/网络错误不降级**：换协议重发会
                // ①重复计费 ②把两次响应的正文混在一起。这里只允许
                // 「联网搜索这一层不可用」的明确信号回退。
                if (!e.isSearchFallbackAllowed || configured.apiProtocol == AiApiProtocol.RESPONSES) throw e
                Log.w(TAG, "联网搜索不可用，改用离线回答", e)
                searchNote = "联网搜索未生效，已改用离线回答（${e.message ?: "未知原因"}）"
            }
        }
        val chatCompletionsSearch = webSearchOn && searchProtocol == AiSearchProtocol.CHAT_COMPLETIONS
        noteCompatibility(ChatCompletionsProtocol(client).complete(
            configured, messages, imageBase64s, prompt, response, chatCompletionsSearch, searchNote, onUsage, onEvent,
        ))
    }

    /**
     * Fetches model ids with the selected provider's native headers and endpoint.
     *
     * [apiKey] 可以为空：此时依次回退到 [profileId] 对应配置已保存的密钥、
     * 以及当前生效配置的密钥。这样编辑已有配置时（密钥框出于安全不回显，
     * 始终为空）也能随时获取模型列表，且可重复点击。
     */
    suspend fun fetchModels(
        baseUrl: String,
        apiKey: String = "",
        profileId: String? = null,
        protocol: AiSearchProtocol? = null,
    ): List<String> = fetchModelCatalog(baseUrl, apiKey, profileId, protocol).ids

    suspend fun fetchModelCatalog(
        baseUrl: String,
        apiKey: String = "",
        profileId: String? = null,
        protocol: AiSearchProtocol? = null,
    ): ModelCatalog = modelRequest {
        modelList.fetch(client, baseUrl, apiKey, profileId)
    }

    /**
     * 用一次最小请求测试连通性与密钥，返回给用户看的一句话结果。
     *
     * [profileId] 为空时测当前生效配置；设置页编辑某个配置时传它的 id。
     */
    suspend fun testConnection(profileId: String? = null): String = probe.testConnection(profileId)

    /**
     * 联网搜索自检：用一条必须依赖实时信息的问题打一次请求，报告
     * HTTP 状态、服务端是否真的发起搜索、拿到几条来源。
     *
     * 正式对话里联网失败是静默降级的（自动退回普通对话、界面无提示），
     * 没有这个入口就无法区分到底是开关、协议、模型还是服务端的问题。
     */
    suspend fun testWebSearch(
        baseUrl: String? = null,
        apiKey: String? = null,
        model: String? = null,
        protocol: AiSearchProtocol? = null,
        profileId: String? = null,
    ): String = probe.testWebSearch(baseUrl, apiKey, model, protocol, profileId)

    /**
     * 以指定模型配置做一次非流式调用（不占用当前激活配置）。
     * 用于识题模型的题目转写。
     */
    suspend fun completeWithProfile(
        profileId: String,
        systemPrompt: String,
        userText: String,
        imageBase64s: List<String> = emptyList(),
        maxTokens: Int? = null,
        onUsage: (UsageSample?) -> Unit = {},
    ): String = modelRequest {
        val credentials = credentialStore.credentialsFor(profileId)
            ?: throw ModelException(
                ModelException.Kind.NOT_CONFIGURED,
                "所选多模态模型配置不存在或缺少密钥，请在设置页重新选择",
            )
        val capability = capabilityCatalog.resolve(client, credentials.baseUrl, credentials.apiKey, credentials.model)
        if (credentials.apiProtocol == AiApiProtocol.RESPONSES) {
            val payload = buildJsonObject {
                put("model", credentials.model); put("instructions", systemPrompt)
                put("stream", false); put("store", false)
                ModelGenerationParameters.fields(credentials.baseUrl, credentials.model, credentials.reasoningEffort,
                    AiApiProtocol.RESPONSES, capability = capability).forEach { (key, value) -> put(key, value) }
                maxTokens?.let { put("max_output_tokens", it) }
                put("input", buildJsonArray { add(buildJsonObject {
                    put("role", "user"); put("content", buildJsonArray {
                        add(buildJsonObject { put("type", "input_text"); put("text", userText) })
                        imageBase64s.forEach { encoded -> add(buildJsonObject {
                            put("type", "input_image"); put("image_url", "data:image/jpeg;base64,$encoded")
                        }) }
                    })
                }) })
            }
            val request = Request.Builder().url(deepSeekResponsesUrl(credentials.baseUrl))
                .header("Authorization", "Bearer ${credentials.apiKey}")
                .post(payload.toString().toRequestBody(modelJsonMediaType)).build()
            val raw = executeBudgetedJsonRequest(client, request, payload, "responses", onUsage)
            return@modelRequest parseDeepSeekResponses(raw.toString()).text.trim().ifEmpty {
                throw ModelException(ModelException.Kind.INVALID_RESPONSE, "多模态模型未返回有效内容")
            }
        }
        val payload = buildJsonObject {
            put("model", credentials.model)
            put("temperature", 0.2)
            ModelGenerationParameters.fields(credentials.baseUrl, credentials.model, credentials.reasoningEffort,
                AiApiProtocol.CHAT_COMPLETIONS, capability = capability).forEach { (key, value) -> put(key, value) }
            maxTokens?.let { put(capability?.chatOutputParameter ?: "max_tokens", it) }
            put("stream", false)
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", systemPrompt) })
                add(buildJsonObject {
                    put("role", "user")
                    if (imageBase64s.isEmpty()) {
                        put("content", userText)
                    } else {
                        put("content", buildJsonArray {
                            if (userText.isNotBlank()) add(buildJsonObject { put("type", "text"); put("text", userText) })
                            imageBase64s.forEach { base64 ->
                                add(buildJsonObject {
                                    put("type", "image_url")
                                    put("image_url", buildJsonObject { put("url", "data:image/jpeg;base64,$base64") })
                                })
                            }
                        })
                    }
                })
            })
        }
        val request = Request.Builder()
            .url(completionsUrl(credentials.baseUrl))
            .header("Authorization", "Bearer ${credentials.apiKey}")
            .post(payload.toString().toRequestBody(modelJsonMediaType))
            .build()
        val root = executeBudgetedJsonRequest(client, request, payload, "chat-completions", onUsage)
        val message = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject
            ?: throw ModelException(ModelException.Kind.SERVER, "多模态模型未返回内容")
        val content = when (val rawContent = message["content"]) {
            is JsonPrimitive -> rawContent.contentOrNull.orEmpty()
            is JsonArray -> rawContent.mapNotNull { part ->
                (part as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
            }.joinToString("")
            else -> ""
        }.trim()
        if (content.isEmpty()) {
            throw ModelException(ModelException.Kind.SERVER, "多模态模型未返回有效内容")
        }
        content
    }

    /**
     * **一次解析出整轮 HTTP 使用的不可变配置**：身份与凭证取自存储层的同一把锁
     * （不会混钥），并在进入网络前完成校验 —— 配置缺失/档案被删时直接
     * CONFIG_INVALID，不会发出一个发往意外端点的请求。
     *
     * 重试路径必须用 [policy]（快照钉下的档案/身份/设置），
     * 新提交路径传 null 走当前活动档案。
     */
    private suspend fun resolveConfigured(policy: RequestPolicy?): ConfiguredModel {
        val identity = if (policy == null || policy.primaryProfileId.isBlank()) {
            credentialStore.resolveActiveIdentity()
        } else {
            credentialStore.resolveIdentityFor(policy.primaryProfileId)
        }
        if (identity == null) {
            throw ModelException(
                ModelException.Kind.NOT_CONFIGURED,
                if (policy?.primaryProfileId?.isNotBlank() == true) {
                    "提交时使用的模型配置已被删除或缺少密钥，请重新选择后再试"
                } else {
                    "还没有可用的模型：请在设置页添加接口地址、模型名与 API 密钥"
                },
            )
        }
        if (policy != null) {
            // 端点与模型都要校验：同一个档案 id 换了模型/地址都不允许静默通过。
            val currentEndpoint = endpointIdentityOf(identity.baseUrl)
            if (policy.endpointIdentity.isNotBlank() && currentEndpoint != policy.endpointIdentity) {
                throw ModelException(
                    ModelException.Kind.NOT_CONFIGURED,
                    "模型端点已改变（要求 ${policy.endpointIdentity}，当前 $currentEndpoint），请重新发送而不是重试",
                )
            }
            if (policy.model.isNotBlank() && identity.model != policy.model) {
                throw ModelException(
                    ModelException.Kind.NOT_CONFIGURED,
                    "模型已改变（要求 ${policy.model}，当前 ${identity.model}），请重新发送而不是重试",
                )
            }
        }
        // 推理档位与联网协议以**策略**（快照）为权威。
        val effort = policy?.reasoningEffort?.takeIf { it.isNotBlank() }?.let { named ->
            runCatching { AiReasoningEffort.valueOf(named) }.getOrNull()
        } ?: identity.reasoningEffort
        val protocol = policy?.searchProtocol?.takeIf { it.isNotBlank() }?.let { named ->
            runCatching { AiSearchProtocol.valueOf(named.uppercase()) }.getOrNull()
        } ?: identity.searchProtocol
        return ConfiguredModel(
            baseUrl = identity.baseUrl,
            model = identity.model,
            apiKey = identity.apiKey,
            searchProtocol = protocol,
            reasoningEffort = effort,
            effectiveWebSearchEnabled = policy?.effectiveWebSearchEnabled ?: (settings.current().webSearchEnabled && identity.searchEnabled),
            apiProtocol = policy?.apiProtocol?.takeIf { it.isNotBlank() }?.let { AiApiProtocol.valueOf(it) } ?: identity.apiProtocol.takeIf { policy == null },
            visionEnabled = policy?.visionEnabled ?: identity.visionEnabled,
            capability = capabilityCatalog.resolve(client, identity.baseUrl, identity.apiKey, identity.model),
        )
    }

    internal data class Citation(val title: String, val url: String)

    internal companion object {
        const val TAG = "ModelClient"
        const val RECOVERY_REASONING_CHARS = 12_000
        const val MAX_REASONING_CAPTURE_CHARS = 64_000

        /** 识题模型的转写提示词：只转写题面，不解题。 */
        const val TRANSCRIBE_PROMPT = """你是题目转写员。把图片里的题目逐字转写成 Markdown，不要解题、不要评论。
- 数学式一律写成 LaTeX：行内用两个美元符号包住，独立公式的起止双美元符号各占一行。
- 保留题号、小问编号、选项字母和单位；表格用 Markdown 表格。
- 图形、电路、坐标图等无法转写的部分，用一句话描述关键信息（已知量、标注、连接关系），写在「【图】」后面。
- 手写的作答过程也要转写，放在最后的「【作答】」小节，原样保留错误，不要改正。
- 看不清的字写成「□」，不要猜。
只输出转写结果本身。"""

        /** 解题协议与输出格式。解题模式、称呼、时间由 [PromptAssembler] 另行注入。 */
        internal const val SYSTEM_PROMPT = SOLVE_SYSTEM_PROMPT
    }
}

internal fun reasoningInstruction(effort: AiReasoningEffort): String = when (effort) {
    AiReasoningEffort.LOW ->
        "本轮使用低思考强度。优先快速、直接作答；普通问题不要展开冗长内部分析或反复验证。复杂题仍须在最终答案中保留必要公式和关键推导。"
    AiReasoningEffort.MEDIUM ->
        "本轮使用中等思考强度。对关键条件做充分检查，但控制内部分析长度，并及时输出完整最终答案。"
    AiReasoningEffort.HIGH ->
        "本轮使用高思考强度。适合复杂证明与多步规划；可以深入检查，但仍必须为完整最终答案保留输出空间。"
}

/** Whether this turn needs a provider-backed web search. */
internal fun shouldUseWebSearch(userPrompt: String, forced: Boolean): Boolean {
    if (forced) return true
    val normalized = userPrompt.trim().lowercase()
    return WEB_SEARCH_INTENT_MARKERS.any(normalized::contains)
}

private val WEB_SEARCH_INTENT_MARKERS = listOf(
    "搜索",
    "搜一下",
    "联网",
    "查一下",
    "查询一下",
    "最新",
    "新闻",
    "官网",
    "今年",
    "近期",
    "实时",
    "当前版本",
    "截至",
)
