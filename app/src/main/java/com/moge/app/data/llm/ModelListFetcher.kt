package com.moge.app.data.llm

import com.moge.app.data.credential.AiCredentialStore
import okhttp3.OkHttpClient

/** Model discovery and endpoint probes use the same explicit → profile → active key order. */
internal class ModelListFetcher(
    private val credentialStore: AiCredentialStore,
    private val capabilityCatalog: ModelCapabilityCatalog,
) {
    suspend fun fetch(client: OkHttpClient, baseUrl: String, apiKey: String, profileId: String?): ModelCatalog {
        require(baseUrl.isNotBlank()) { "请填写接口地址" }
        val key = resolveKey(apiKey, profileId)
        require(key.isNotEmpty()) { "请填写 API 密钥" }
        return capabilityCatalog.fetch(client, baseUrl, key)
    }

    suspend fun resolveKey(apiKey: String, profileId: String?): String = resolveFetchKey(
        inputKey = apiKey,
        profileKey = profileId?.let { credentialStore.credentialsFor(it)?.apiKey },
        activeKey = credentialStore.activeProfileId()?.let { credentialStore.credentialsFor(it)?.apiKey },
    )
}

/** Normalizes a provider URL to its OpenAI-compatible model listing endpoint. */
internal fun modelsUrl(baseUrl: String): String {
    val trimmed = baseUrl.trim().trimEnd('/')
        .removeSuffix("/chat/completions")
        .removeSuffix("/responses")
    return if (trimmed.endsWith("/models")) trimmed else "$trimmed/models"
}

internal fun parseModelIds(raw: String): List<String> = parseModelCatalog(raw).ids

/**
 * 解析「获取模型列表」实际使用的密钥。
 *
 * 优先级：输入框现填值 → 该配置已保存的密钥 → 当前生效配置的密钥。
 * 编辑已有配置时输入框为空（密钥不回显），前两级回退保证按钮始终可用。
 */
internal fun resolveFetchKey(inputKey: String, profileKey: String?, activeKey: String?): String =
    inputKey.trim()
        .ifEmpty { profileKey.orEmpty().trim() }
        .ifEmpty { activeKey.orEmpty().trim() }
