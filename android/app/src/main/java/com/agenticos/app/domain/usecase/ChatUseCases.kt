package com.agenticos.app.domain.usecase

import android.net.Uri
import com.agenticos.app.domain.model.AttachmentItem
import com.agenticos.app.domain.model.ChatMessage
import com.agenticos.app.domain.model.ComposedPromptLayers
import com.agenticos.app.domain.model.Conversation
import com.agenticos.app.domain.model.SseStreamEvent
import com.agenticos.app.domain.repository.ChatRepository
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class ConversationCatalogUseCase @Inject constructor(
    private val chatRepository: ChatRepository,
) {
    fun observeCached(): Flow<List<Conversation>> = chatRepository.observeCachedConversations()

    fun observeMessages(conversationId: String): Flow<List<ChatMessage>> =
        chatRepository.observeCachedMessages(conversationId)

    suspend fun syncList(query: String? = null): List<Conversation> =
        chatRepository.listConversations(query?.trim()?.takeIf { it.isNotEmpty() })

    suspend fun create(title: String = "New Conversation", selectedModel: String = "auto"): Conversation =
        chatRepository.createConversation(title, selectedModel)

    suspend fun loadMessages(conversationId: String): Pair<Conversation, List<ChatMessage>> =
        chatRepository.loadConversationMessages(conversationId)

    suspend fun updateModel(conversationId: String, modelId: String, resetPin: Boolean): Conversation =
        chatRepository.updateConversation(conversationId, selectedModel = modelId, resetPin = resetPin)

    suspend fun delete(conversationId: String) =
        chatRepository.deleteConversation(conversationId)

    suspend fun selectBranch(conversationId: String, messageId: String): Pair<Conversation, List<ChatMessage>> =
        chatRepository.selectBranch(conversationId, messageId)
}

class UploadAttachmentUseCase @Inject constructor(
    private val chatRepository: ChatRepository,
) {
    suspend operator fun invoke(uri: Uri): AttachmentItem = chatRepository.uploadImage(uri)
}

class StreamConversationTurnUseCase @Inject constructor(
    private val chatRepository: ChatRepository,
) {
    fun streamChat(
        conversationId: String,
        content: String,
        attachmentIds: List<String>,
        selectedModel: String?,
        replaceAssistantId: String?,
        promptLayers: ComposedPromptLayers? = null,
        editMessageId: String? = null,
        enableTools: Boolean = true,
        enableThinking: Boolean = true,
    ): Flow<SseStreamEvent> = chatRepository.streamChatMessage(
        conversationId = conversationId,
        content = content,
        attachmentIds = attachmentIds,
        selectedModel = selectedModel,
        replaceAssistantId = replaceAssistantId,
        promptLayers = promptLayers,
        editMessageId = editMessageId,
        enableTools = enableTools,
        enableThinking = enableThinking,
    )

    fun streamAgent(
        conversationId: String,
        goal: String,
        selectedModel: String?,
        promptLayers: ComposedPromptLayers? = null,
        enableTools: Boolean = true,
        enableThinking: Boolean = true,
    ): Flow<SseStreamEvent> = chatRepository.streamAgentTask(
        conversationId = conversationId,
        goal = goal,
        selectedModel = selectedModel,
        promptLayers = promptLayers,
        enableTools = enableTools,
        enableThinking = enableThinking,
    )

    fun resolveApproval(
        taskId: String,
        approvalId: String,
        approvalToken: String,
        approve: Boolean,
    ): Flow<SseStreamEvent> = chatRepository.approveAndResumeTask(
        taskId = taskId,
        approvalId = approvalId,
        approvalToken = approvalToken,
        approve = approve,
    )

    suspend fun cancelTurn(conversationId: String) {
        runCatching { chatRepository.cancelActiveTurn(conversationId) }
    }
}
