package com.agenticos.app.data.repository

import android.net.Uri
import com.agenticos.app.data.local.AosCacheDao
import com.agenticos.app.data.local.CachedConversationEntity
import com.agenticos.app.data.local.CachedMessageEntity
import com.agenticos.app.data.local.PreferencesStore
import com.agenticos.app.data.media.ImageCompressor
import com.agenticos.app.data.remote.AttachmentDto
import com.agenticos.app.data.remote.BackendApiClient
import com.agenticos.app.data.remote.ConversationDetailDto
import com.agenticos.app.data.remote.ConversationDto
import com.agenticos.app.data.remote.ConversationListDto
import com.agenticos.app.data.remote.ConversationSingleDto
import com.agenticos.app.data.remote.ReferenceDto
import com.agenticos.app.data.remote.SseStreamClient
import com.agenticos.app.data.remote.ToolRunDto
import com.agenticos.app.domain.model.AttachmentItem
import com.agenticos.app.domain.model.ChatMessage
import com.agenticos.app.domain.model.ComposedPromptLayers
import com.agenticos.app.domain.model.Conversation
import com.agenticos.app.domain.model.SourceReference
import com.agenticos.app.domain.model.SseStreamEvent
import com.agenticos.app.domain.model.ToolRun
import com.agenticos.app.domain.repository.ChatRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ChatRepositoryImpl @Inject constructor(
    private val api: BackendApiClient,
    private val sseClient: SseStreamClient,
    private val preferencesStore: PreferencesStore,
    private val cacheDao: AosCacheDao,
    private val imageCompressor: ImageCompressor,
    private val json: Json,
) : ChatRepository {

    override fun observeCachedConversations(): Flow<List<Conversation>> =
        cacheDao.observeConversations().map { list ->
            list.map { Conversation(it.id, it.title, it.selectedModel, it.pinnedModelId, it.updatedAt) }
        }

    override fun observeCachedMessages(conversationId: String): Flow<List<ChatMessage>> =
        cacheDao.observeMessages(conversationId).map { list ->
            list.map { entity ->
                val atts = runCatching {
                    json.decodeFromString(ListSerializer(AttachmentDto.serializer()), entity.attachmentsJson)
                }.getOrDefault(emptyList()).map { AttachmentItem(it.id, it.filename, it.mimeType, it.byteSize, it.url) }
                val refs = runCatching {
                    json.decodeFromString(ListSerializer(ReferenceDto.serializer()), entity.referencesJson)
                }.getOrDefault(emptyList()).map { SourceReference(it.type, it.title, it.url, it.detail) }
                val runs = runCatching {
                    json.decodeFromString(ListSerializer(ToolRunDto.serializer()), entity.toolRunsJson)
                }.getOrDefault(emptyList()).map { ToolRun(it.stepNo, it.toolName, it.status, it.durationMs, it.outputPreview) }

                ChatMessage(
                    id = entity.id,
                    role = entity.role,
                    contentText = entity.contentText,
                    modelId = entity.modelId,
                    status = entity.status,
                    thinkingText = entity.thinkingText,
                    errorDetail = entity.errorDetail,
                    attachments = atts,
                    references = refs,
                    toolRuns = runs,
                    createdAt = entity.createdAt,
                )
            }
        }

    override suspend fun listConversations(query: String?): List<Conversation> {
        val path = if (!query.isNullOrBlank()) {
            "/api/conversations?q=${URLEncoder.encode(query, "UTF-8")}"
        } else {
            "/api/conversations"
        }
        val dto = api.get(path, ConversationListDto.serializer())
        val items = dto.conversations.map { it.toDomain() }
        if (query.isNullOrBlank()) {
            cacheDao.clearConversations()
            cacheDao.upsertConversations(
                items.map { CachedConversationEntity(it.id, it.title, it.selectedModel, it.pinnedModelId, it.updatedAt) }
            )
        }
        return items
    }

    override suspend fun createConversation(title: String, selectedModel: String): Conversation {
        val payload = buildJsonObject {
            put("title", title)
            put("selected_model", selectedModel)
        }
        val dto = api.postJson("/api/conversations", json.encodeToString(payload), ConversationSingleDto.serializer())
        val conv = dto.conversation.toDomain()
        cacheDao.upsertConversations(
            listOf(CachedConversationEntity(conv.id, conv.title, conv.selectedModel, conv.pinnedModelId, conv.updatedAt))
        )
        return conv
    }

    override suspend fun loadConversationMessages(conversationId: String): Pair<Conversation, List<ChatMessage>> {
        val detail = api.get("/api/conversations/$conversationId", ConversationDetailDto.serializer())
        val conv = detail.conversation.toDomain()
        val baseUrl = preferencesStore.currentServerUrl()
        val messages = detail.messages.map { m ->
            ChatMessage(
                id = m.id,
                role = m.role,
                contentText = m.contentText,
                modelId = m.modelId,
                status = m.status,
                thinkingText = m.thinkingText,
                errorDetail = m.errorDetail,
                attachments = m.attachments.map { a ->
                    val fullUrl = if (a.url.startsWith("http")) a.url else "$baseUrl${a.url}"
                    AttachmentItem(a.id, a.filename, a.mimeType, a.byteSize, fullUrl)
                },
                references = m.references.map { SourceReference(it.type, it.title, it.url, it.detail) },
                toolRuns = m.toolRuns.map { ToolRun(it.stepNo, it.toolName, it.status, it.durationMs, it.outputPreview) },
                createdAt = m.createdAt,
            )
        }

        cacheDao.clearMessagesForConversation(conversationId)
        cacheDao.upsertMessages(
            detail.messages.mapIndexed { idx, m ->
                CachedMessageEntity(
                    id = m.id,
                    conversationId = conversationId,
                    role = m.role,
                    contentText = m.contentText,
                    modelId = m.modelId,
                    status = m.status,
                    thinkingText = m.thinkingText,
                    errorDetail = m.errorDetail,
                    attachmentsJson = json.encodeToString(ListSerializer(AttachmentDto.serializer()), m.attachments),
                    referencesJson = json.encodeToString(ListSerializer(ReferenceDto.serializer()), m.references),
                    toolRunsJson = json.encodeToString(ListSerializer(ToolRunDto.serializer()), m.toolRuns),
                    createdAt = m.createdAt,
                    sortOrder = idx,
                )
            }
        )
        return conv to messages
    }

    override suspend fun updateConversation(
        conversationId: String,
        title: String?,
        selectedModel: String?,
        resetPin: Boolean,
    ): Conversation {
        val payload = buildJsonObject {
            if (title != null) put("title", title)
            if (selectedModel != null) put("selected_model", selectedModel)
            if (resetPin) put("reset_pin", true)
        }
        val dto = api.patchJson(
            "/api/conversations/$conversationId",
            json.encodeToString(payload),
            ConversationSingleDto.serializer(),
        )
        return dto.conversation.toDomain()
    }

    override suspend fun deleteConversation(conversationId: String) {
        api.delete("/api/conversations/$conversationId")
        cacheDao.clearMessagesForConversation(conversationId)
        cacheDao.deleteConversation(conversationId)
    }

    override suspend fun uploadImage(uri: Uri): AttachmentItem {
        val compressed = imageCompressor.compressForNim(uri)
        val dto = api.uploadMultipart("/api/files/upload", compressed.filename, compressed.bytes)
        val baseUrl = preferencesStore.currentServerUrl()
        val fullUrl = if (dto.url.startsWith("http")) dto.url else "$baseUrl${dto.url}"
        return AttachmentItem(
            id = dto.id,
            filename = dto.filename,
            mimeType = dto.mimeType,
            byteSize = dto.byteSize,
            url = fullUrl,
            localUri = uri.toString(),
        )
    }

    override fun streamChatMessage(
        conversationId: String,
        content: String,
        attachmentIds: List<String>,
        selectedModel: String?,
        replaceAssistantId: String?,
        promptLayers: ComposedPromptLayers?,
    ): Flow<SseStreamEvent> = flow {
        val url = "${preferencesStore.currentServerUrl()}/api/conversations/$conversationId/messages/stream"
        val payload = buildJsonObject {
            put("content", content)
            putJsonArray("attachment_ids") { attachmentIds.forEach { add(it) } }
            if (!selectedModel.isNullOrBlank()) put("selected_model", selectedModel)
            if (!replaceAssistantId.isNullOrBlank()) put("replace_assistant_id", replaceAssistantId)
            promptLayers?.let {
                if (it.personalityName.isNotBlank()) put("personality_name", it.personalityName)
                if (it.personalityInstructions.isNotBlank()) put("personality_instructions", it.personalityInstructions)
                if (it.customInstructions.isNotBlank()) put("custom_instructions", it.customInstructions)
            }
        }
        emitAll(sseClient.streamPost(url, json.encodeToString(payload)))
    }

    override fun streamAgentTask(
        conversationId: String,
        goal: String,
        selectedModel: String?,
        maxSteps: Int,
        promptLayers: ComposedPromptLayers?,
    ): Flow<SseStreamEvent> = flow {
        val url = "${preferencesStore.currentServerUrl()}/api/tasks/stream"
        val payload = buildJsonObject {
            put("conversation_id", conversationId)
            put("goal", goal)
            put("max_steps", maxSteps)
            if (!selectedModel.isNullOrBlank()) put("selected_model", selectedModel)
            promptLayers?.let {
                if (it.personalityName.isNotBlank()) put("personality_name", it.personalityName)
                if (it.personalityInstructions.isNotBlank()) put("personality_instructions", it.personalityInstructions)
                if (it.customInstructions.isNotBlank()) put("custom_instructions", it.customInstructions)
            }
        }
        emitAll(sseClient.streamPost(url, json.encodeToString(payload)))
    }

    override fun approveAndResumeTask(
        taskId: String,
        approvalId: String,
        approvalToken: String,
        approve: Boolean,
    ): Flow<SseStreamEvent> = flow {
        val url = "${preferencesStore.currentServerUrl()}/api/tasks/$taskId/approve"
        val payload = buildJsonObject {
            put("approval_id", approvalId)
            put("approval_token", approvalToken)
            put("approve", approve)
        }
        emitAll(sseClient.streamPost(url, json.encodeToString(payload)))
    }

    private fun ConversationDto.toDomain() = Conversation(
        id = id,
        title = title,
        selectedModel = selectedModel,
        pinnedModelId = pinnedModelId,
        updatedAt = updatedAt,
    )
}
