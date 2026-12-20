package com.example.data.llm

import android.util.Base64
import com.example.model.AgentAction
import com.example.model.AgentConfig
import com.example.model.VlmConnectionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * OpenAI-compatible Vision-Language Model client for locally deployed LLMs
 * (Ollama, LM Studio, vLLM, SGLang, llama.cpp server).
 */
class LocalVlmClient {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun normalizeBaseUrl(raw: String): String {
        return raw.trim().trimEnd('/')
    }

    suspend fun testConnectionAndFetchModels(
        baseUrl: String,
        apiKey: String,
    ): VlmConnectionResult = withContext(Dispatchers.IO) {
        val url = "${normalizeBaseUrl(baseUrl)}/models"
        val start = System.currentTimeMillis()
        try {
            val reqBuilder = Request.Builder().url(url).get()
            if (apiKey.isNotBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer ${apiKey.trim()}")
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val latency = (System.currentTimeMillis() - start).coerceAtLeast(0L)
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext VlmConnectionResult(
                        success = false,
                        latencyMs = latency,
                        models = emptyList(),
                        message = "HTTP ${resp.code}: ${body.take(120)}",
                    )
                }
                val models = mutableListOf<String>()
                runCatching {
                    val root = JSONObject(body)
                    val data = root.optJSONArray("data")
                    if (data != null) {
                        for (i in 0 until data.length()) {
                            val id = data.optJSONObject(i)?.optString("id").orEmpty()
                            if (id.isNotBlank()) models.add(id)
                        }
                    }
                }
                VlmConnectionResult(
                    success = true,
                    latencyMs = latency,
                    models = models,
                    message = if (models.isEmpty()) {
                        "连通成功 (${latency}ms)，但模型列表为空"
                    } else {
                        "连通成功 (${latency}ms) · 发现 ${models.size} 个本地模型"
                    },
                )
            }
        } catch (t: Throwable) {
            val latency = (System.currentTimeMillis() - start).coerceAtLeast(0L)
            VlmConnectionResult(
                success = false,
                latencyMs = latency,
                models = emptyList(),
                message = "连接失败: ${t.message ?: t::class.java.simpleName}",
            )
        }
    }

    suspend fun requestNextAction(
        config: AgentConfig,
        goal: String,
        jpegBytes: ByteArray,
        historySummaries: List<String>,
        lastDiffPercent: Float?,
    ): Result<Pair<AgentAction, Long>> = withContext(Dispatchers.IO) {
        val url = "${normalizeBaseUrl(config.baseUrl)}/chat/completions"
        val start = System.currentTimeMillis()
        try {
            val base64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
            val dataUrl = "data:image/jpeg;base64,$base64"

            val historyText = if (historySummaries.isEmpty()) {
                "尚无历史步骤。"
            } else {
                historySummaries.takeLast(6).mapIndexed { i, s -> "${i + 1}. $s" }.joinToString("\n")
            }
            val diffHint = lastDiffPercent?.let {
                "\n上一步执行后画面变化率: %.1f%%".format(it)
            }.orEmpty()

            val userText = "用户目标：$goal\n最近步骤：\n$historyText$diffHint\n请根据最新截图输出下一步唯一 JSON 动作。"

            val userContent = JSONArray()
                .put(JSONObject().put("type", "text").put("text", userText))
                .put(
                    JSONObject()
                        .put("type", "image_url")
                        .put("image_url", JSONObject().put("url", dataUrl))
                )

            val messages = JSONArray()
                .put(JSONObject().put("role", "system").put("content", config.systemPrompt))
                .put(JSONObject().put("role", "user").put("content", userContent))

            val payload = JSONObject()
                .put("model", config.modelName)
                .put("messages", messages)
                .put("temperature", 0.1)
                .put("max_tokens", 320)

            val reqBuilder = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody(jsonMediaType))
            if (config.apiKey.isNotBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer ${config.apiKey.trim()}")
            }

            client.newCall(reqBuilder.build()).execute().use { resp ->
                val latency = (System.currentTimeMillis() - start).coerceAtLeast(0L)
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("VLM HTTP ${resp.code}: ${body.take(180)}")
                    )
                }
                val root = JSONObject(body)
                val choices = root.optJSONArray("choices")
                val content = choices
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    .orEmpty()
                if (content.isBlank()) {
                    return@withContext Result.failure(IllegalStateException("模型返回空内容"))
                }
                val action = parseActionJson(content)
                Result.success(action to latency)
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    internal fun parseActionJson(raw: String): AgentAction {
        val cleaned = raw
            .replace("```json", "")
            .replace("```", "")
            .trim()
        val firstBrace = cleaned.indexOf('{')
        val lastBrace = cleaned.lastIndexOf('}')
        val jsonSlice = if (firstBrace >= 0 && lastBrace > firstBrace) {
            cleaned.substring(firstBrace, lastBrace + 1)
        } else {
            return AgentAction(
                thought = "无法解析模型 JSON，已回退为等待",
                action = "wait",
                message = raw.take(120),
                rawJson = raw,
            )
        }
        return try {
            val obj = JSONObject(jsonSlice)
            AgentAction(
                thought = obj.optString("thought", ""),
                action = obj.optString("action", "wait").lowercase(),
                x = obj.optInt("x", 500).coerceIn(0, 1000),
                y = obj.optInt("y", 500).coerceIn(0, 1000),
                x2 = obj.optInt("x2", 500).coerceIn(0, 1000),
                y2 = obj.optInt("y2", 250).coerceIn(0, 1000),
                durationMs = obj.optInt("durationMs", 360).coerceIn(80, 3000),
                text = obj.optString("text", ""),
                key = obj.optString("key", ""),
                message = obj.optString("message", ""),
                rawJson = jsonSlice,
            )
        } catch (t: Throwable) {
            AgentAction(
                thought = "JSON 解析异常: ${t.message}",
                action = "wait",
                rawJson = jsonSlice,
            )
        }
    }
}
