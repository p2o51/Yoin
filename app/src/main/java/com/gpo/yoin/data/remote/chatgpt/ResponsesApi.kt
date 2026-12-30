package com.gpo.yoin.data.remote.chatgpt

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSource
import java.io.IOException
import java.time.Duration

/**
 * One question. The body holds only what the plan's route takes: no system role, temperature, output limit or
 * earlier response (https://developers.openai.com/siwc/preview-limitations).
 */
class ChatGptRequest(
    private val model: String,
    private val prompt: String,
    private val webSearch: Boolean = false,
    /** `reasoning.effort`; null leaves it to the model. */
    private val effort: String? = null,
    val timeoutSeconds: Long = 120
) {
    internal fun body(): JsonObject = buildJsonObject {
        put("model", model)
        putJsonArray("input") {
            addJsonObject {
                put("role", "user")
                put("content", prompt)
            }
        }
        if (webSearch) putJsonArray("tools") { addJsonObject { put("type", "web_search") } }
        if (effort != null) putJsonObject("reasoning") { put("effort", effort) }
        put("store", false)
        put("stream", true)
    }
}

/** One of the account's models: [slug] goes into requests, [name] is what the person reads. */
data class ChatGptModel(val slug: String, val name: String)

/** `GET /models` and `POST /responses` with the person's ChatGPT plan. Nothing is retried except one 401. */
class ResponsesApi(private val config: SiwcConfig, http: OkHttpClient, private val session: SiwcSession) {
    private val http = http.newBuilder().readTimeout(Duration.ofSeconds(90)).build()

    /** The account's models meant for display, in the server's order. */
    suspend fun models(): List<ChatGptModel> = authorized { token ->
        val request = Request.Builder().url("${config.apiBase}/models").header("Authorization", "Bearer $token").build()
        val reply = http.run(request) { it.toReply() }
        if (!reply.ok) throw reply.failure("no_error_code")
        val list = parseObject(reply.body)?.get("models") as? JsonArray
            ?: throw SiwcException("models_reply_malformed", reply.status, reply.requestId)
        list.filter { it.string("visibility") == "list" }.mapNotNull { model ->
            model.string("slug")?.let { ChatGptModel(it, model.string("display_name") ?: it) }
        }
    }

    /** One whole answer; only after `response.completed`, never half of one. */
    suspend fun ask(request: ChatGptRequest): String = authorized { token ->
        val call = Request.Builder()
            .url("${config.apiBase}/responses")
            .header("Authorization", "Bearer $token")
            .header("Accept", "text/event-stream")
            .post(request.body().toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newBuilder().callTimeout(Duration.ofSeconds(request.timeoutSeconds)).build().run(call) { response ->
            if (response.code !in 200..299) throw response.toReply().failure("no_error_code")
            val text = StringBuilder()
            readStream(response.body.source(), response.requestId(), text::append)
            text.toString().takeIf { it.isNotBlank() } ?: throw SiwcException("empty_answer")
        }
    }

    private fun readStream(source: BufferedSource, requestId: String?, onText: (String) -> Unit) {
        val data = StringBuilder()
        while (true) {
            val line = try {
                source.readUtf8Line()
            } catch (_: IOException) {
                null
            } ?: throw SiwcException("stream_interrupted", requestId = requestId)
            if (line.startsWith("data:")) {
                if (data.isNotEmpty()) data.append('\n')
                data.append(line.removePrefix("data:").removePrefix(" "))
            } else if (line.isEmpty() && data.isNotEmpty()) {
                val event = parseObject(data.toString())
                data.clear()
                when (event.string("type")) {
                    "response.output_text.delta" -> event.string("delta")?.let(onText)

                    "response.completed" -> return

                    "response.failed" -> throw SiwcException(
                        safeCode(event?.get("response").child("error").string("code"), "response_failed"),
                        requestId = requestId
                    )

                    "response.incomplete" -> throw SiwcException(
                        "incomplete_" + safeCode(
                            event?.get("response").child("incomplete_details").string("reason"),
                            "unknown"
                        ),
                        requestId = requestId
                    )

                    "error" -> throw SiwcException(
                        safeCode(event.string("code") ?: event?.get("error").string("code"), "stream_error"),
                        requestId = requestId
                    )
                }
            }
        }
    }

    /** One refresh and one more try after a 401; a second 401 is the answer. */
    private suspend fun <T> authorized(call: suspend (token: String) -> T): T {
        val token = session.accessToken()
        // "Check the token response's granted scopes for `chatgpt.tokens.use.direct` before proceeding to inference."
        if (session.account.value?.tokens?.planEnabled != true) throw SiwcException("plan_not_enabled")
        try {
            return call(token)
        } catch (e: SiwcException) {
            if (e.http != 401) throw e
        }
        return call(session.accessToken(rejected = token))
    }
}

private fun JsonElement?.child(name: String) = (this as? JsonObject)?.get(name)
