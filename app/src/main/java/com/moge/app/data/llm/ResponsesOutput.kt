package com.moge.app.data.llm

import com.moge.app.data.llm.ModelClient.Citation
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** DeepSeek Responses API 解析结果。 */
internal data class DeepSeekResponsesOutput(
    val text: String,
    val thinking: String,
    val citations: List<ModelClient.Citation>,
    /**
     * 响应里是否真的出现过搜索动作或来源引用。
     *
     * 服务端可能"接受但忽略" web_search：请求返回 200、回答正常，却一次都没搜过。
     * 只有这个标记能区分「搜了但没找到引用」和「压根没搜」。
     */
    val searched: Boolean = false,
    val truncated: Boolean = false,
)

/** 解析 DeepSeek Responses API 的非流式响应：收集 output_text / 思考与 citations，并标记是否真的发起过搜索。 */
internal fun parseDeepSeekResponses(raw: String): DeepSeekResponsesOutput {
    val root = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        ?: return DeepSeekResponsesOutput("", "", emptyList(), false)
    val output = root["output"] as? JsonArray
        ?: return DeepSeekResponsesOutput("", "", emptyList(), false)

    val text = StringBuilder()
    val thinking = StringBuilder()
    val citations = mutableListOf<ModelClient.Citation>()
    var searched = false
    for (item in output) {
        val obj = item as? JsonObject ?: continue
        val type = (obj["type"] as? JsonPrimitive)?.contentOrNull
        when (type) {
            "message" -> {
                val content = obj["content"] as? JsonArray ?: continue
                for (part in content) {
                    val partObj = part as? JsonObject ?: continue
                    val partType = (partObj["type"] as? JsonPrimitive)?.contentOrNull
                    val partText = (partObj["text"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    when (partType) {
                        "output_text" -> text.append(partText)
                        "output_thought" -> thinking.append(partText)
                    }
                    extractDeepSeekCitations(partObj["citations"], citations)
                    // OpenAI 兼容实现常把引用放在 annotations（url_citation）里
                    extractDeepSeekCitations(partObj["annotations"], citations)
                }
            }
            // 服务端确实发起过搜索才会出现这个 item
            "web_search_call" -> searched = true
            "reasoning" -> {
                val summary = (obj["summary"] as? JsonArray).orEmpty() + (obj["content"] as? JsonArray).orEmpty()
                for (part in summary) {
                    val partObj = part as? JsonObject ?: continue
                    if ((partObj["type"] as? JsonPrimitive)?.contentOrNull in setOf("summary_text", "reasoning_text")) {
                        thinking.append((partObj["text"] as? JsonPrimitive)?.contentOrNull.orEmpty())
                    }
                }
            }
            // 其余 item（function_call / custom_tool_call 等）本客户端暂不使用，忽略。
        }
    }
    return DeepSeekResponsesOutput(
        text.toString(),
        thinking.toString(),
        citations,
        searched || citations.isNotEmpty(),
        (root["incomplete_details"] as? JsonObject)?.get("reason")?.jsonPrimitive?.contentOrNull == "max_output_tokens",
    )
}

internal fun extractDeepSeekCitations(element: JsonElement?, out: MutableList<ModelClient.Citation>) {
    val arr = element as? JsonArray ?: return
    for (c in arr) {
        val obj = c as? JsonObject ?: continue
        val url = (obj["url"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (!url.startsWith("http://") && !url.startsWith("https://")) continue
        val title = (obj["document_title"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            .ifBlank { (obj["title"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty() }
        out.add(ModelClient.Citation(title, url))
    }
}
