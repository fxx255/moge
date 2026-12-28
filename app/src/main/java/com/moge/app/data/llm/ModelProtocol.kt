package com.moge.app.data.llm

import com.moge.app.data.credential.AiApiProtocol
import com.moge.app.data.credential.AiReasoningEffort
import com.moge.app.data.credential.AiSearchProtocol
import com.moge.app.data.llm.ModelClient.Citation
import com.moge.app.data.parse.ParsedReply
import com.moge.app.domain.ConversationMode
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.MediaType.Companion.toMediaType

internal val modelJsonMediaType = "application/json; charset=utf-8".toMediaType()

internal data class ConfiguredModel(
    val baseUrl: String,
    val model: String,
    val apiKey: String,
    val searchProtocol: AiSearchProtocol,
    val reasoningEffort: AiReasoningEffort,
    /** 全局联网开关的**本轮生效值**（重试时来自快照，不读当前开关）。 */
    val effectiveWebSearchEnabled: Boolean,
    val apiProtocol: AiApiProtocol? = null,
    val visionEnabled: Boolean = false,
    val requestWebSearch: Boolean = true,
    val finalAnswer: Boolean = false,
    val capability: ModelCapability? = null,
    /** Null for configuration probes, whose prompts do not request solving JSON. */
    val conversationMode: ConversationMode? = null,
) {
    /** 安全端点身份（主机+路径），用于诊断归集与重试校验。 */
    val endpointIdentity: String get() = endpointIdentityOf(baseUrl)
}

/** 把去重后的联网来源以 Markdown 链接列表追加到正文末尾。 */
internal fun withCitations(parsed: ParsedReply, citations: List<Citation>, language: com.moge.app.data.prefs.AppLanguage): ParsedReply {
    val distinct = citations.distinctBy(Citation::url)
    if (distinct.isEmpty()) return parsed
    return parsed.copy(
        reply = buildString {
            append(parsed.reply)
            append("\n\n### ").append(language.sourcesHeading).append('\n')
            distinct.forEach { citation ->
                append("- [")
                append(citation.title.replace("[", "").replace("]", "").ifBlank { citation.url })
                append("](").append(citation.url).append(")\n")
            }
        }.trim(),
    )
}

/** 该端点是不是小米 MiMo：目前只有它的 Chat Completions 支持在 tools 里声明 web_search。 */
internal fun isMiMoEndpoint(baseUrl: String): Boolean = "mimo" in baseUrl.lowercase()

/**
 * 服务商实际可用的联网协议。
 *
 * MiMo 的 Responses 网关明确拒绝 web_search 工具
 * （400 `responses_feature_not_supported`：「tool type 'web_search' is not supported by this
 * gateway phase」），选了 Responses 只会白跑一次请求，这里直接改走实测可用的 Chat Completions。
 */
internal fun effectiveSearchProtocol(baseUrl: String, chosen: AiSearchProtocol): AiSearchProtocol =
    if (chosen == AiSearchProtocol.RESPONSES && isMiMoEndpoint(baseUrl)) {
        AiSearchProtocol.CHAT_COMPLETIONS
    } else {
        chosen
    }

/** Supports both the common string content and providers returning typed content arrays. */
internal fun extractText(element: JsonElement?): String = when (element) {
    is JsonPrimitive -> element.contentOrNull.orEmpty()
    is JsonArray -> element.joinToString("") { item ->
        val obj = item as? JsonObject
        extractText(obj?.get("text") ?: obj?.get("content") ?: obj?.get("output_text") ?: obj?.get("data"))
    }
    else -> ""
}
