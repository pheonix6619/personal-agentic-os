package com.agenticos.app.domain.repository

import android.net.Uri
import com.agenticos.app.domain.model.AppPreferences
import com.agenticos.app.domain.model.AssistantPersonality
import com.agenticos.app.domain.model.AttachmentItem
import com.agenticos.app.domain.model.AuthSessionOutcome
import com.agenticos.app.domain.model.AuthStatus
import com.agenticos.app.domain.model.ChatMessage
import com.agenticos.app.domain.model.ComposedPromptLayers
import com.agenticos.app.domain.model.Conversation
import com.agenticos.app.domain.model.DeclarativePluginInstall
import com.agenticos.app.domain.model.DeliverableFile
import com.agenticos.app.domain.model.LocalPersonalityConfig
import com.agenticos.app.domain.model.McpDiscoveryResult
import com.agenticos.app.domain.model.MemoryEntry
import com.agenticos.app.domain.model.ModelEntry
import com.agenticos.app.domain.model.ModelProbeOutcome
import com.agenticos.app.domain.model.OtaReleaseInfo
import com.agenticos.app.domain.model.ResponseStylePreferences
import com.agenticos.app.domain.model.ServerHealth
import com.agenticos.app.domain.model.SseStreamEvent
import com.agenticos.app.domain.model.UserExtensions
import com.agenticos.app.domain.model.UserProfile
import com.agenticos.app.domain.model.VoicePreferences
import kotlinx.coroutines.flow.Flow

interface AuthRepository {
    suspend fun fetchHealth(overrideBaseUrl: String? = null): ServerHealth
    suspend fun fetchAuthStatus(): AuthStatus
    suspend fun fetchCurrentUser(): UserProfile?
    fun hasSavedSessionSync(): Boolean
    suspend fun readCachedUserProfile(): UserProfile?
    suspend fun saveRememberedCredentials(username: String, password: String, remember: Boolean)
    suspend fun readRememberedCredentials(): Pair<String, String>?
    suspend fun isRememberCredentialsEnabled(): Boolean
    suspend fun trySilentReLogin(): UserProfile?
    suspend fun login(username: String, password: String): AuthSessionOutcome
    suspend fun register(username: String, password: String, isBootstrap: Boolean): AuthSessionOutcome
    suspend fun resetPassword(username: String, recoveryCode: String, newPassword: String): String
    suspend fun changeCredentials(currentPassword: String, newUsername: String?, newPassword: String?): UserProfile
    suspend fun saveNvidiaApiKey(apiKey: String, validateKey: Boolean = true): UserProfile
    suspend fun deleteNvidiaApiKey(): UserProfile
    suspend fun regenerateRecoveryCode(): String
    suspend fun logout()
}

interface ChatRepository {
    fun observeCachedConversations(): Flow<List<Conversation>>
    fun observeCachedMessages(conversationId: String): Flow<List<ChatMessage>>
    suspend fun listConversations(query: String? = null): List<Conversation>
    suspend fun createConversation(title: String = "New Conversation", selectedModel: String = "auto"): Conversation
    suspend fun loadConversationMessages(conversationId: String): Pair<Conversation, List<ChatMessage>>
    suspend fun updateConversation(
        conversationId: String,
        title: String? = null,
        selectedModel: String? = null,
        resetPin: Boolean = false,
    ): Conversation
    suspend fun deleteConversation(conversationId: String)
    suspend fun selectBranch(conversationId: String, messageId: String): Pair<Conversation, List<ChatMessage>>
    suspend fun uploadImage(uri: Uri): AttachmentItem
    fun streamChatMessage(
        conversationId: String,
        content: String,
        attachmentIds: List<String>,
        selectedModel: String?,
        replaceAssistantId: String?,
        promptLayers: ComposedPromptLayers? = null,
        editMessageId: String? = null,
        enableTools: Boolean = true,
        enableThinking: Boolean = true,
    ): Flow<SseStreamEvent>
    fun streamAgentTask(
        conversationId: String,
        goal: String,
        selectedModel: String?,
        maxSteps: Int = 10,
        promptLayers: ComposedPromptLayers? = null,
        enableTools: Boolean = true,
        enableThinking: Boolean = true,
    ): Flow<SseStreamEvent>
    fun approveAndResumeTask(
        taskId: String,
        approvalId: String,
        approvalToken: String,
        approve: Boolean,
    ): Flow<SseStreamEvent>
    suspend fun cancelActiveTurn(conversationId: String)
}

interface ModelRepository {
    suspend fun listModels(): List<ModelEntry>
    suspend fun probeNextStaleModel(): ModelProbeOutcome
    suspend fun probeAllModels(): Int
}

interface MemoryRepository {
    suspend fun listMemories(query: String? = null, category: String? = null): List<MemoryEntry>
    suspend fun upsertMemory(category: String, key: String, valueText: String, pinned: Boolean): MemoryEntry
    suspend fun togglePin(memoryId: String, pinned: Boolean)
    suspend fun deleteMemory(memoryId: String)
}

interface WorkspaceRepository {
    suspend fun listDeliverables(): List<DeliverableFile>
    suspend fun listWorkspaceFiles(): List<DeliverableFile>
    suspend fun downloadToDevice(file: DeliverableFile): Uri
    suspend fun fetchRawBytes(downloadUrl: String, filename: String): java.io.File
}

interface SettingsRepository {
    fun observePreferences(): Flow<AppPreferences>
    suspend fun updatePreferences(transform: (AppPreferences) -> AppPreferences)
    fun observeVoicePreferences(): Flow<VoicePreferences>
    suspend fun updateVoicePreferences(transform: (VoicePreferences) -> VoicePreferences)
    suspend fun fetchExtensions(): UserExtensions
    suspend fun saveExtensions(extensions: UserExtensions): UserExtensions
    suspend fun installPlugin(spec: DeclarativePluginInstall): UserExtensions
    suspend fun uninstallPlugin(pluginId: String): UserExtensions
    suspend fun discoverMcpTools(serverId: String): McpDiscoveryResult
    suspend fun exportDiagnosticsSnapshot(): String
    suspend fun checkForAppUpdate(): OtaReleaseInfo
    suspend fun downloadVerifiedUpdateApk(
        release: OtaReleaseInfo,
        onProgress: suspend (progress: Float, downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _, _ -> },
    ): java.io.File
    suspend fun hasAskedNotificationPermission(): Boolean
    suspend fun markNotificationPermissionAsked()
}

interface PersonalityRepository {
    fun observeConfig(): Flow<LocalPersonalityConfig>
    suspend fun currentConfig(): LocalPersonalityConfig
    suspend fun selectActive(id: String)
    suspend fun setDefault(id: String)
    suspend fun applyDefaultForNewChat()
    suspend fun saveCustom(
        id: String?,
        name: String,
        description: String,
        instructions: String,
        activateImmediately: Boolean = true,
    ): AssistantPersonality
    suspend fun duplicate(sourceId: String): AssistantPersonality?
    suspend fun renameCustom(id: String, newName: String)
    suspend fun deleteCustom(id: String)
    suspend fun updateStyle(prefs: ResponseStylePreferences)
    suspend fun resetStyle()
    suspend fun exportJson(): String
    suspend fun importJson(rawJson: String): LocalPersonalityConfig
    suspend fun syncFromRemote()
    suspend fun resolveEvolution(personaId: String, logId: String, approve: Boolean)
    suspend fun rollbackEvolution(personaId: String, logId: String? = null)
}
