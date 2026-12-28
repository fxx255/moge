package com.moge.app.data.llm

import com.moge.app.data.credential.AiApiProtocol
import com.moge.app.data.credential.AiCredentialStore
import com.moge.app.data.credential.AiReasoningEffort
import com.moge.app.data.credential.AiSearchProtocol
import com.moge.app.data.llm.ModelClient.Citation
import com.moge.app.data.llm.ModelClient.Companion.SYSTEM_PROMPT
import com.moge.app.domain.SolveMode
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Settings diagnostics do not share automatic fallback policy with a user answer. */
internal class ModelConnectionProbe(
    private val client: OkHttpClient,
    private val credentialStore: AiCredentialStore,
    private val capabilityCatalog: ModelCapabilityCatalog,
    private val modelList: ModelListFetcher,
    private val io: CoroutineDispatcher,
) {
    suspend fun testConnection(profileId: String? = null): String = withContext(io) {
        val identity = (profileId?.let(credentialStore::resolveIdentityFor) ?: credentialStore.resolveActiveIdentity())
            ?: throw ModelException(
                ModelException.Kind.NOT_CONFIGURED,
                "请先保存接口地址、模型名和 API 密钥",
            )
        val model = identity.model
        val baseUrl = identity.baseUrl
        val apiKey = identity.apiKey
        val responses = identity.apiProtocol == AiApiProtocol.RESPONSES
        val payload = if (responses) buildJsonObject {
            put("model", model); put("input", "ping"); put("max_output_tokens", 16); put("store", false)
        } else buildJsonObject {
            put("model", model)
            put("max_tokens", 1)
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "user"); put("content", "ping") })
            })
        }
        val request = Request.Builder()
            .url(if (responses) deepSeekResponsesUrl(baseUrl) else completionsUrl(baseUrl))
            .header("Authorization", "Bearer $apiKey")
            .post(payload.toString().toRequestBody(modelJsonMediaType))
            .build()
        OkHttpCancellation.execute(client, request).use { response ->
            when {
                response.isSuccessful -> "连接成功，模型「$model」工作正常"
                response.code == 401 || response.code == 403 ->
                    throw ModelException(
                        ModelException.Kind.UNAUTHORIZED,
                        "API 密钥被拒绝（HTTP ${response.code}），请核对后重新保存",
                    )
                else -> {
                    val hint = response.body?.string().orEmpty().take(160)
                    throw ModelException(
                        ModelException.Kind.SERVER,
                        "接口返回 HTTP ${response.code}：$hint",
                    )
                }
            }
        }
    }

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
    ): String = withContext(io) {
        val configured = resolveSearchTarget(baseUrl, apiKey, model, protocol, profileId)
        val chosen = effectiveSearchProtocol(configured.baseUrl, configured.searchProtocol)
        if (chosen == AiSearchProtocol.OFF) {
            return@withContext "这套配置的联网协议是「关闭」，不会发起搜索。请选择服务支持的联网协议再测。"
        }
        val primary = probeWebSearch(configured, chosen)
        val other = if (chosen == AiSearchProtocol.RESPONSES) {
            AiSearchProtocol.CHAT_COMPLETIONS
        } else {
            AiSearchProtocol.RESPONSES
        }
        val text = StringBuilder("模型：").append(configured.model).append('\n')
        if (chosen != configured.searchProtocol) {
            text.append("（该端点的 Responses 网关不支持 web_search 工具，已自动改用 Chat Completions 检测）\n")
        }
        text.append('\n').append(primary.render("当前"))
        if (!primary.searched && chosen == AiSearchProtocol.RESPONSES) {
            // 再打一次「官方最小示例」形态的请求：只有 model / input / tools，
            // 用来排除「是不是我们自己附加的字段把搜索挤掉了」这一可能。
            val minimal = probeWebSearch(configured, chosen, minimal = true)
            text.append("\n\n").append(minimal.render("最小请求"))
            text.append(
                if (minimal.searched) {
                    "\n\n→ 精简到官方示例的字段就能搜到，说明是本地请求里的额外字段影响了搜索。"
                } else {
                    "\n\n→ 连官方最小示例都搜不到，说明该模型的服务端搜索当前未生效，请求格式没有问题。"
                },
            )
        } else if (!primary.searched) {
            text.append("\n\n").append(probeWebSearch(configured, other).render("备选"))
        }
        text.toString()
    }

    /**
     * 解析自检目标：优先用「编辑器里正在编辑的这套配置」，字段缺省时回退到当前生效配置。
     * 这样模型还没保存也能先测联网，密钥框留空则沿用该配置已存的密钥。
     */
    private suspend fun resolveSearchTarget(
        baseUrl: String?,
        apiKey: String?,
        model: String?,
        protocol: AiSearchProtocol?,
        profileId: String?,
    ): ConfiguredModel {
        val active = credentialStore.activeProfile()
        val targetBaseUrl = baseUrl?.trim().orEmpty().ifEmpty { active?.baseUrl.orEmpty().trim() }
        val targetModel = model?.trim().orEmpty().ifEmpty { active?.model.orEmpty().trim() }
        val targetKey = modelList.resolveKey(apiKey.orEmpty(), profileId)
        require(targetBaseUrl.isNotEmpty()) { "请填写接口地址" }
        require(targetModel.isNotEmpty()) { "请填写模型名" }
        require(targetKey.isNotEmpty()) { "请先填写并保存 API 密钥" }
        return ConfiguredModel(
            baseUrl = targetBaseUrl,
            model = targetModel,
            apiKey = targetKey,
            searchProtocol = protocol ?: active?.searchProtocol ?: AiSearchProtocol.RESPONSES,
            reasoningEffort = active?.reasoningEffort ?: AiReasoningEffort.LOW,
            // 自检本身就是在测联网，不看全局开关。
            effectiveWebSearchEnabled = true,
            capability = capabilityCatalog.resolve(client, targetBaseUrl, targetKey, targetModel),
        )
    }

    /**
     * 对齐官方最小示例的请求：只有 model / input / tools。
     *
     * 官方文档给的就是这么一条，用来判断「搜不到」是发生在我们的请求构造上，
     * 还是发生在服务端本身。
     */
    private fun buildMinimalWebSearchPayload(
        configured: ConfiguredModel,
        prompt: String,
    ): JsonObject = buildJsonObject {
        put("model", configured.model)
        put("input", prompt)
        if (configured.requestWebSearch) put("tools", buildJsonArray { add(buildJsonObject { put("type", "web_search") }) })
        put("stream", false)
    }

    /** 用一种协议探测一次联网搜索，结果与是否真的搜过一起返回。 */
    private suspend fun probeWebSearch(
        configured: ConfiguredModel,
        protocol: AiSearchProtocol,
        minimal: Boolean = false,
    ): WebSearchProbe {
        val responses = protocol == AiSearchProtocol.RESPONSES
        val url = when {
            responses -> deepSeekResponsesUrl(configured.baseUrl)
            else -> completionsUrl(configured.baseUrl)
        }
        val prompt = "请联网检索后回答：今天有什么重要的科技新闻？只说一条标题即可。"
        val messages = listOf(ChatMessage("user", prompt))
        val payload = when {
            minimal && responses -> buildMinimalWebSearchPayload(configured, prompt)
            responses -> buildDeepSeekResponsesPayload(
                configured, messages, emptyList(), probePrompt(configured), forceWebSearch = true,
            )
            else -> buildChatPayload(
                configured, messages, emptyList(), probePrompt(configured), stream = false, webSearchEnabled = true,
            )
        }
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${configured.apiKey}")
            .post(payload.toString().toRequestBody(modelJsonMediaType))
            .build()
        val started = System.currentTimeMillis()
        val code: Int
        val body: String
        try {
            OkHttpCancellation.execute(client, request).use { resp ->
                code = resp.code
                body = resp.body?.string().orEmpty()
            }
        } catch (e: IOException) {
            return WebSearchProbe(protocol, url, error = "网络错误：${e.message ?: "无法连接"}")
        }
        val elapsed = System.currentTimeMillis() - started
        if (code !in 200..299) {
            return WebSearchProbe(protocol, url, code, elapsed, error = "HTTP $code：${body.take(160)}")
        }
        if (responses) {
            val output = parseDeepSeekResponses(body)
            return WebSearchProbe(
                protocol, url, code, elapsed, output.searched,
                output.citations.distinctBy { it.url }.size, output.text.trim().take(100),
            )
        }
        val message = runCatching {
            val root = Json.parseToJsonElement(body) as? JsonObject
            ((root?.get("choices") as? JsonArray)?.firstOrNull() as? JsonObject)?.get("message") as? JsonObject
        }.getOrNull()
        val found = mutableListOf<Citation>()
        extractDeepSeekCitations(message?.get("citations"), found)
        extractDeepSeekCitations(message?.get("annotations"), found)
        val distinct = found.distinctBy { it.url }
        return WebSearchProbe(
            protocol, url, code, elapsed,
            searched = distinct.isNotEmpty() || "web_search" in body || "search_result" in body,
            citations = distinct.size,
            preview = extractText(message?.get("content")).trim().take(100),
        )
    }

    private fun probePrompt(configured: ConfiguredModel): PromptSegments =
        PromptAssembler.assemble(SYSTEM_PROMPT, "", configured.reasoningEffort, SolveMode.DETAILED)

    private data class WebSearchProbe(
        val protocol: AiSearchProtocol,
        val url: String,
        val code: Int = 0,
        val elapsedMs: Long = 0,
        val searched: Boolean = false,
        val citations: Int = 0,
        val preview: String = "",
        val error: String? = null,
    ) {
        fun render(tag: String): String = buildString {
            val name = when (protocol) {
                AiSearchProtocol.RESPONSES -> "Responses"
                AiSearchProtocol.CHAT_COMPLETIONS -> "Chat Completions"
                AiSearchProtocol.OFF -> "关闭"
            }
            append("【$tag · $name】")
            if (error != null) {
                append(error)
                return@buildString
            }
            append("HTTP $code · ${elapsedMs}ms · ")
            append(if (searched) "已发起搜索" else "未发起搜索")
            append(" · 来源 $citations 条")
            if (preview.isNotBlank()) append("\n回答摘要：$preview")
            append("\n端点：$url")
        }
    }
}
