package com.kai.harness.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Failure of an online call, typed so the UI can explain it in the user's
 * language instead of printing a raw provider error body.
 */
class AiFailure(
    val kind: Kind,
    val providerLabel: String,
    val detail: String
) : IOException(detail) {
    enum class Kind { AUTH, MODEL, RATE_LIMIT, QUOTA, NETWORK, EMPTY, OTHER }
}

/** Thin client for every supported provider family. Keys never leave the device. */
class AiClient {

    private val json = "application/json; charset=utf-8".toMediaType()

    private val http = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun complete(
        provider: AiProvider,
        model: String,
        apiKey: String,
        baseUrlOverride: String,
        history: List<ChatTurn>,
        system: String = SystemPrompt.text
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            when (provider.kind) {
                AiProvider.Kind.LOCAL -> LocalBrain.respond(history.lastOrNull()?.content.orEmpty()).text
                AiProvider.Kind.GEMINI -> gemini(model, apiKey, history, system)
                AiProvider.Kind.CLAUDE -> claude(model, apiKey, history, system)
                AiProvider.Kind.OPENAI_COMPATIBLE ->
                    openAiCompatible(provider, model, apiKey, baseUrlOverride, history, system)
            }
        }
    }

    private fun gemini(
        model: String,
        apiKey: String,
        history: List<ChatTurn>,
        system: String
    ): String {
        val contents = JSONArray()
        history.forEach { turn ->
            contents.put(
                JSONObject()
                    .put("role", if (turn.role == "assistant") "model" else "user")
                    .put("parts", geminiParts(turn))
            )
        }
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents)
            .put("generationConfig", JSONObject().put("temperature", 0.7).put("maxOutputTokens", 1200))

        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val request = Request.Builder().url(url).post(body.toString().toRequestBody(json)).build()
        val response = http.newCall(request).execute()
        val payload = response.body.string()
        if (!response.isSuccessful) throw httpFailure(AiProvider.GEMINI, response.code, payload)

        val candidates = JSONObject(payload).optJSONArray("candidates")
            ?: throw emptyFailure(AiProvider.GEMINI)
        val parts = candidates.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            ?: throw emptyFailure(AiProvider.GEMINI)
        val builder = StringBuilder()
        for (index in 0 until parts.length()) {
            builder.append(parts.optJSONObject(index)?.optString("text").orEmpty())
        }
        return builder.toString().ifBlank { throw emptyFailure(AiProvider.GEMINI) }
    }

    /**
     * Text plus, for images the user attached, the picture itself so the model
     * can actually see it. Everything else is described by name.
     */
    private fun geminiParts(turn: ChatTurn): JSONArray {
        val parts = JSONArray()
        val notes = turn.attachments.joinToString(" ") {
            "[attached ${it.mime.ifBlank { "file" }}: ${it.name}]"
        }
        val text = listOf(turn.content.trim(), notes).filter { it.isNotBlank() }.joinToString("\n")
        if (text.isNotBlank()) parts.put(JSONObject().put("text", text))
        turn.attachments.filter { it.isImage }.forEach { attachment ->
            runCatching {
                val file = java.io.File(attachment.path)
                if (file.length() in 1..MAX_INLINE_BYTES) {
                    parts.put(
                        JSONObject().put(
                            "inline_data",
                            JSONObject()
                                .put("mime_type", attachment.mime)
                                .put("data", android.util.Base64.encodeToString(file.readBytes(), android.util.Base64.NO_WRAP))
                        )
                    )
                }
            }
        }
        if (parts.length() == 0) parts.put(JSONObject().put("text", " "))
        return parts
    }

    private fun claude(
        model: String,
        apiKey: String,
        history: List<ChatTurn>,
        system: String
    ): String {
        val messages = JSONArray()
        history.forEach { turn ->
            messages.put(
                JSONObject()
                    .put("role", if (turn.role == "assistant") "assistant" else "user")
                    .put("content", turn.content)
            )
        }
        val body = JSONObject()
            .put("model", model)
            .put("max_tokens", 1200)
            .put("system", system)
            .put("messages", messages)

        val request = Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .addHeader("x-api-key", apiKey)
            .addHeader("anthropic-version", "2023-06-01")
            .post(body.toString().toRequestBody(json))
            .build()
        val response = http.newCall(request).execute()
        val payload = response.body.string()
        if (!response.isSuccessful) throw httpFailure(AiProvider.CLAUDE, response.code, payload)

        val content = JSONObject(payload).optJSONArray("content")
            ?: throw emptyFailure(AiProvider.CLAUDE)
        val builder = StringBuilder()
        for (index in 0 until content.length()) {
            val block = content.optJSONObject(index) ?: continue
            if (block.optString("type") == "text") builder.append(block.optString("text"))
        }
        return builder.toString().ifBlank { throw emptyFailure(AiProvider.CLAUDE) }
    }

    private fun openAiCompatible(
        provider: AiProvider,
        model: String,
        apiKey: String,
        baseUrlOverride: String,
        history: List<ChatTurn>,
        system: String
    ): String {
        val base = when {
            provider == AiProvider.MUSE && baseUrlOverride.isNotBlank() -> baseUrlOverride.trimEnd('/')
            provider.baseUrl.isNotBlank() -> provider.baseUrl
            else -> baseUrlOverride.trimEnd('/')
        }
        require(base.isNotBlank()) { "বেস URL সেট করা নেই" }

        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        history.forEach { turn ->
            messages.put(
                JSONObject()
                    .put("role", if (turn.role == "assistant") "assistant" else "user")
                    .put("content", turn.content)
            )
        }
        val body = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("temperature", 0.7)
            .put("max_tokens", 1200)

        val request = Request.Builder()
            .url("$base/chat/completions")
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("HTTP-Referer", "https://kai-harness.local")
            .addHeader("X-Title", "K.AI Harness")
            .post(body.toString().toRequestBody(json))
            .build()
        val response = http.newCall(request).execute()
        val payload = response.body.string()
        if (!response.isSuccessful) throw httpFailure(provider, response.code, payload)

        val choices = JSONObject(payload).optJSONArray("choices") ?: throw emptyFailure(provider)
        val content = choices.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
        return content.ifBlank { throw emptyFailure(provider) }
    }

    private fun httpFailure(provider: AiProvider, code: Int, payload: String): AiFailure {
        val kind = when (code) {
            401, 403 -> AiFailure.Kind.AUTH
            402 -> AiFailure.Kind.QUOTA
            404 -> AiFailure.Kind.MODEL
            429 -> AiFailure.Kind.RATE_LIMIT
            else -> AiFailure.Kind.OTHER
        }
        val message = extractErrorMessage(payload) ?: payload
        return AiFailure(kind, provider.label, tidy(message))
    }

    private fun emptyFailure(provider: AiProvider): AiFailure =
        AiFailure(AiFailure.Kind.EMPTY, provider.label, "empty response")

    /** Pulls `error.message` out of the provider body so no raw JSON reaches the chat. */
    private fun extractErrorMessage(payload: String): String? = runCatching {
        val root = JSONObject(payload)
        root.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
            ?: root.optJSONArray("errors")?.optJSONObject(0)?.optString("message")?.takeIf { it.isNotBlank() }
            ?: root.optString("message").takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun tidy(text: String): String {
        val flat = text.replace(Regex("\\s+"), " ").trim()
        return if (flat.length > 160) flat.take(157) + "…" else flat
    }

    private companion object {
        /** Gemini accepts inline image data well below this; bigger files are described only. */
        const val MAX_INLINE_BYTES = 4L * 1024 * 1024
    }
}
