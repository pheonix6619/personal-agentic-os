package com.agenticos.app.data.remote

import com.agenticos.app.domain.model.DeliverableFile
import com.agenticos.app.domain.model.ModelAlternative
import com.agenticos.app.domain.model.PendingApproval
import com.agenticos.app.domain.model.PromptTree
import com.agenticos.app.domain.model.PromptTreeBranch
import com.agenticos.app.domain.model.RecalledMemoryChip
import com.agenticos.app.domain.model.ResponseTiming
import com.agenticos.app.domain.model.SourceReference
import com.agenticos.app.domain.model.SseStreamEvent
import com.agenticos.app.domain.model.ToolRun
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

@Singleton
class SseStreamClient @Inject constructor(
    @Named("streaming") private val okHttpClient: OkHttpClient,
    private val json: Json,
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    fun streamPost(fullUrl: String, payloadJson: String): Flow<SseStreamEvent> = callbackFlow {
        val request = Request.Builder()
            .url(fullUrl)
            .header("Accept", "text/event-stream")
            .header("Cache-Control", "no-cache")
            .post(payloadJson.toRequestBody(jsonMedia))
            .build()

        val call = okHttpClient.newCall(request)
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!call.isCanceled()) {
                    trySend(
                        SseStreamEvent.StreamError(
                            code = "NETWORK_ERROR",
                            message = e.message ?: "Network connection failed",
                            retryable = true,
                        )
                    )
                }
                close()
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    if (!resp.isSuccessful) {
                        val rawErr = resp.body?.string().orEmpty()
                        val detail = parseErrorDetail(rawErr, "HTTP ${resp.code}")
                        trySend(
                            SseStreamEvent.StreamError(
                                code = "HTTP_${resp.code}",
                                message = detail,
                                retryable = resp.code in listOf(429, 500, 502, 503, 504),
                            )
                        )
                        close()
                        return
                    }

                    val source = resp.body?.source()
                    if (source == null) {
                        trySend(SseStreamEvent.StreamError("EMPTY_BODY", "Empty SSE response", true))
                        close()
                        return
                    }

                    var eventName = "message"
                    val dataLines = mutableListOf<String>()
                    var terminalEmitted = false

                    fun flushFrame() {
                        if (dataLines.isEmpty()) {
                            eventName = "message"
                            return
                        }
                        val rawPayload = dataLines.joinToString("\n")
                        dataLines.clear()
                        val currentEvent = eventName
                        eventName = "message"
                        parseEvent(currentEvent, rawPayload)?.let { ev ->
                            if (ev is SseStreamEvent.Completed ||
                                ev is SseStreamEvent.StreamError ||
                                ev is SseStreamEvent.ApprovalRequired
                            ) {
                                terminalEmitted = true
                            }
                            trySend(ev)
                        }
                    }

                    try {
                        while (!call.isCanceled()) {
                            val line = source.readUtf8Line() ?: break
                            when {
                                line.isEmpty() -> flushFrame()
                                line.startsWith(":") -> Unit
                                line.startsWith("event:") -> eventName = line.removePrefix("event:").trim()
                                line.startsWith("data:") -> dataLines.add(line.removePrefix("data:").trimStart())
                            }
                        }
                        flushFrame()
                        if (!terminalEmitted && !call.isCanceled()) {
                            trySend(
                                SseStreamEvent.StreamError(
                                    code = "STREAM_EOF",
                                    message = "Stream ended unexpectedly before completion.",
                                    retryable = true,
                                )
                            )
                        }
                    } catch (io: IOException) {
                        if (!terminalEmitted && !call.isCanceled()) {
                            trySend(
                                SseStreamEvent.StreamError(
                                    code = "STREAM_DROPPED",
                                    message = io.message ?: "Stream interrupted",
                                    retryable = true,
                                )
                            )
                        }
                    } finally {
                        close()
                    }
                }
            }
        })

        awaitClose { call.cancel() }
    }

    private fun parseErrorDetail(raw: String, fallback: String): String {
        if (raw.isBlank()) return fallback
        return runCatching {
            val obj = json.parseToJsonElement(raw).jsonObject
            obj["detail"]?.jsonPrimitive?.content
                ?: obj["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
                ?: fallback
        }.getOrDefault(fallback)
    }

    private fun parseEvent(eventName: String, rawPayload: String): SseStreamEvent? {
        val obj = runCatching { json.parseToJsonElement(rawPayload).jsonObject }.getOrNull()
            ?: return null

        return when (eventName) {
            "user_saved" -> SseStreamEvent.UserSaved(
                userMessageId = obj.str("message_id"),
                conversationTitle = obj.str("conversation_title"),
                recalled = obj["recalled_items"]?.jsonArray?.mapNotNull { el ->
                    val item = el.jsonObject
                    RecalledMemoryChip(
                        category = item.str("category"),
                        memKey = item.str("mem_key"),
                        valueText = item.str("value_text"),
                    )
                }.orEmpty(),
                promptTree = obj["prompt_tree"]?.let { el ->
                    runCatching {
                        val pt = el.jsonObject
                        PromptTree(
                            root = pt.str("root"),
                            intent = pt.str("intent"),
                            executionMode = pt.str("execution_mode"),
                            branches = pt["branches"]?.jsonArray?.mapNotNull { b ->
                                val bo = b.jsonObject
                                PromptTreeBranch(
                                    id = bo.str("id"),
                                    label = bo.str("label"),
                                    intent = bo.str("intent").ifBlank { "general" },
                                    kind = bo.str("kind").ifBlank { "reason" },
                                    status = bo.str("status").ifBlank { "completed" },
                                )
                            }.orEmpty(),
                        )
                    }.getOrNull()
                },
            )
            "meta" -> SseStreamEvent.Meta(
                modelId = obj.optStr("model_id"),
                providerId = obj.optStr("provider_id"),
                ewmaTtftMs = obj["ewma_ttft_ms"]?.jsonPrimitive?.doubleOrNull,
                taskId = obj.optStr("task_id"),
                assistantMessageId = obj.optStr("assistant_message_id"),
            )
            "thinking" -> SseStreamEvent.ThinkingDelta(obj.str("text"))
            "token" -> SseStreamEvent.TokenDelta(obj.str("text"))
            "tool_start" -> SseStreamEvent.ToolStarted(
                stepNo = obj["step_no"]?.jsonPrimitive?.intOrNull ?: 0,
                toolName = obj.str("tool_name"),
                tier = obj["tier"]?.jsonPrimitive?.intOrNull ?: 1,
            )
            "tool_result" -> SseStreamEvent.ToolFinished(
                ToolRun(
                    stepNo = obj["step_no"]?.jsonPrimitive?.intOrNull ?: 0,
                    toolName = obj.str("tool_name"),
                    status = obj.str("status").ifBlank { "completed" },
                    durationMs = obj["duration_ms"]?.jsonPrimitive?.intOrNull,
                    outputPreview = obj.str("output_preview"),
                )
            )
            "task_progress" -> SseStreamEvent.TaskProgress(
                step = obj["step"]?.jsonPrimitive?.intOrNull ?: 0,
                maxSteps = obj["max_steps"]?.jsonPrimitive?.intOrNull ?: 0,
                completed = obj["completed"]?.jsonPrimitive?.intOrNull ?: 0,
                failed = obj["failed"]?.jsonPrimitive?.intOrNull ?: 0,
                pending = obj["pending"]?.jsonPrimitive?.intOrNull ?: 0,
            )
            "artifact_created" -> {
                val filename = obj.str("filename")
                val mime = obj.str("mime_type").ifBlank { "application/octet-stream" }
                SseStreamEvent.ArtifactCreated(
                    DeliverableFile(
                        id = obj.str("artifact_id").ifBlank { obj.str("rel_path") },
                        filename = filename,
                        relPath = obj.str("rel_path"),
                        mimeType = mime,
                        byteSize = obj["byte_size"]?.jsonPrimitive?.longOrNull ?: 0L,
                        downloadUrl = obj.str("download_url"),
                        source = obj.str("source").ifBlank { "artifact" },
                        isImage = mime.startsWith("image/"),
                    )
                )
            }
            "references" -> SseStreamEvent.ReferencesUpdated(
                items = obj["items"]?.jsonArray?.mapNotNull { el ->
                    val item = el.jsonObject
                    SourceReference(
                        type = item.str("type").ifBlank { "web" },
                        title = item.str("title"),
                        url = item.str("url"),
                        detail = item.str("detail"),
                    )
                }.orEmpty()
            )
            "approval_required" -> SseStreamEvent.ApprovalRequired(
                PendingApproval(
                    taskId = obj.str("task_id"),
                    approvalId = obj.str("approval_id"),
                    approvalToken = obj.str("approval_token"),
                    toolName = obj.str("tool_name"),
                    summary = obj.str("summary"),
                    argsJson = obj["args"]?.toString() ?: "{}",
                    stepNo = obj["step_no"]?.jsonPrimitive?.intOrNull ?: 0,
                )
            )
            "error" -> SseStreamEvent.StreamError(
                code = obj.str("code").ifBlank { "ERROR" },
                message = obj.str("message").ifBlank { "Stream failed" },
                retryable = obj["retryable"]?.jsonPrimitive?.booleanOrNull ?: true,
                requestedModel = obj.optStr("requested_model"),
                alternatives = obj["alternatives"]?.jsonArray?.mapNotNull { el ->
                    runCatching {
                        val alt = el.jsonObject
                        ModelAlternative(
                            modelId = alt.str("model_id"),
                            displayName = alt.str("display_name").ifBlank { alt.str("model_id") },
                            providerId = alt.str("provider_id").ifBlank { "nvidia_nim" },
                            ewmaTtftMs = alt["ewma_ttft_ms"]?.jsonPrimitive?.doubleOrNull,
                        )
                    }.getOrNull()
                }.orEmpty(),
            )
            "done" -> {
                val timingObj = runCatching { obj["timing"]?.jsonObject }.getOrNull()
                val totalFallback = obj["duration_ms"]?.jsonPrimitive?.intOrNull
                val timing = if (timingObj != null || totalFallback != null) {
                    ResponseTiming(
                        inputMs = timingObj?.get("input_ms")?.jsonPrimitive?.intOrNull,
                        inferenceMs = timingObj?.get("inference_ms")?.jsonPrimitive?.intOrNull,
                        outputMs = timingObj?.get("output_ms")?.jsonPrimitive?.intOrNull,
                        totalMs = timingObj?.get("total_ms")?.jsonPrimitive?.intOrNull ?: totalFallback,
                        ttftMs = timingObj?.get("ttft_ms")?.jsonPrimitive?.intOrNull,
                    )
                } else {
                    null
                }
                SseStreamEvent.Completed(
                    messageId = obj.optStr("message_id"),
                    modelId = obj.optStr("model_id"),
                    timing = timing,
                )
            }
            else -> null
        }
    }

    private fun JsonObject.str(key: String): String =
        this[key]?.jsonPrimitive?.content ?: ""

    private fun JsonObject.optStr(key: String): String? =
        this[key]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() && it != "null" }
}
