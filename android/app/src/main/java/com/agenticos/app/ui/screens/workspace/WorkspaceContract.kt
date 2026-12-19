package com.agenticos.app.ui.screens.workspace

import android.net.Uri
import com.agenticos.app.data.voice.VoiceRuntimeStatus
import com.agenticos.app.domain.model.AppPreferences
import com.agenticos.app.domain.model.AttachmentItem
import com.agenticos.app.domain.model.ChatMessage
import com.agenticos.app.domain.model.Conversation
import com.agenticos.app.domain.model.DeliverableFile
import com.agenticos.app.domain.model.DevicePluginActionRequest
import com.agenticos.app.domain.model.LocalPersonalityConfig
import com.agenticos.app.domain.model.MemoryEntry
import com.agenticos.app.domain.model.ModelAlternative
import com.agenticos.app.domain.model.ModelEntry
import com.agenticos.app.domain.model.PendingApproval
import com.agenticos.app.domain.model.PromptTree
import com.agenticos.app.domain.model.RequestLifecycleState
import com.agenticos.app.domain.model.SlidesVisualizerBlock
import com.agenticos.app.domain.model.SourceReference
import com.agenticos.app.domain.model.UserProfile
import com.agenticos.app.domain.model.VoicePreferences
import com.agenticos.app.ui.components.DestructiveConfirmationRequest
import java.io.File

enum class FilesFilterTab {
    ALL,
    DELIVERABLES,
    WORKSPACE,
}

data class FullscreenVisualizerState(
    val title: String,
    val htmlSource: String,
)

data class FullscreenTableState(
    val headers: List<String>,
    val rows: List<List<String>>,
)

data class UnavailableModelDialogState(
    val requestedModelId: String,
    val reasonMessage: String,
    val alternatives: List<ModelAlternative>,
    val retryMessageId: String?,
)

data class WorkspaceUiState(
    val currentUser: UserProfile? = null,
    val preferences: AppPreferences? = null,
    val personalityConfig: LocalPersonalityConfig = LocalPersonalityConfig(),
    val conversations: List<Conversation> = emptyList(),
    val conversationSearch: String = "",
    val activeConversation: Conversation? = null,
    val messages: List<ChatMessage> = emptyList(),
    val isLoadingMessages: Boolean = false,
    val models: List<ModelEntry> = emptyList(),
    val isLoadingModels: Boolean = false,
    val modelsError: String? = null,
    val selectedModelId: String = "auto",
    val isProbingModel: Boolean = false,
    val probeStatus: String = "",
    val thinkingEnabled: Boolean = true,
    val toolsEnabled: Boolean = true,
    val promptText: String = "",
    val editingMessageId: String? = null,
    val editingDraftText: String = "",
    val showAttachmentSheet: Boolean = false,
    val activeSourcesSheet: List<SourceReference>? = null,
    val activePromptTreeSheet: PromptTree? = null,
    val pendingImages: List<AttachmentItem> = emptyList(),
    val isUploadingImage: Boolean = false,
    val requestLifecycle: RequestLifecycleState = RequestLifecycleState.IDLE,
    val activeRequestId: String? = null,
    val activeRequestMode: String? = null,
    val isStreaming: Boolean = false,
    val activeToolName: String? = null,
    val errorPopupMessage: String? = null,
    val lastRetryMessageId: String? = null,
    val unavailableModelPrompt: UnavailableModelDialogState? = null,
    val pendingApproval: PendingApproval? = null,
    val pendingConfirmation: DestructiveConfirmationRequest? = null,
    val memories: List<MemoryEntry> = emptyList(),
    val memorySearch: String = "",
    val memoryCategoryFilter: String = "all",
    val deliverables: List<DeliverableFile> = emptyList(),
    val workspaceFiles: List<DeliverableFile> = emptyList(),
    val filesFilter: FilesFilterTab = FilesFilterTab.ALL,
    val isDownloadingFile: Boolean = false,
    val showModelSheet: Boolean = false,
    val showMemorySheet: Boolean = false,
    val showFilesSheet: Boolean = false,
    val showPersonalitySheet: Boolean = false,
    val showTutorialDialog: Boolean = false,
    val tutorialInitialStep: Int = 0,
    val isSavingOnboardingApiKey: Boolean = false,
    val onboardingApiKeyError: String? = null,
    val fullscreenVisualizer: FullscreenVisualizerState? = null,
    val fullscreenTable: FullscreenTableState? = null,
    val fullscreenSlides: SlidesVisualizerBlock? = null,
    val voicePrefs: VoicePreferences = VoicePreferences(),
    val voiceStatus: VoiceRuntimeStatus = VoiceRuntimeStatus(),
)

sealed interface WorkspaceUiEvent {
    data class SharedTextReceived(val text: String) : WorkspaceUiEvent
    data class SharedImagesReceived(val uris: List<Uri>) : WorkspaceUiEvent
    data class ConversationSearchChanged(val query: String) : WorkspaceUiEvent
    data class SelectConversation(val conversationId: String) : WorkspaceUiEvent
    data object CreateNewChat : WorkspaceUiEvent
    data class RequestDeleteConversation(val conversation: Conversation) : WorkspaceUiEvent
    data class DeleteConversation(val conversationId: String) : WorkspaceUiEvent
    data class PromptChanged(val value: String) : WorkspaceUiEvent
    data object ToggleThinking : WorkspaceUiEvent
    data object ToggleTools : WorkspaceUiEvent
    data class OpenAttachmentSheet(val open: Boolean) : WorkspaceUiEvent
    data class StartEditMessage(val messageId: String, val initialText: String) : WorkspaceUiEvent
    data class EditDraftChanged(val value: String) : WorkspaceUiEvent
    data object CancelEditMessage : WorkspaceUiEvent
    data class SubmitEditedMessage(val messageId: String) : WorkspaceUiEvent
    data class SelectBranch(val branchMessageId: String) : WorkspaceUiEvent
    data class OpenSourcesSheet(val references: List<SourceReference>) : WorkspaceUiEvent
    data object CloseSourcesSheet : WorkspaceUiEvent
    data class OpenPromptTreeSheet(val tree: PromptTree) : WorkspaceUiEvent
    data object ClosePromptTreeSheet : WorkspaceUiEvent
    data class AttachImages(val uris: List<Uri>) : WorkspaceUiEvent
    data class RemovePendingImage(val attachmentId: String) : WorkspaceUiEvent
    data object SendPrompt : WorkspaceUiEvent
    data class SubmitStructuredPrompt(val prompt: String, val onError: () -> Unit = {}) : WorkspaceUiEvent
    data object StopStreaming : WorkspaceUiEvent
    data class ResendMessage(val assistantMessageId: String? = null) : WorkspaceUiEvent
    data object DismissErrorPopup : WorkspaceUiEvent
    data class SwitchUnavailableModel(val targetModelId: String) : WorkspaceUiEvent
    data object DismissUnavailableModelDialog : WorkspaceUiEvent

    data class OpenModelSheet(val open: Boolean) : WorkspaceUiEvent
    data object RefreshModels : WorkspaceUiEvent
    data class SelectModel(val modelId: String) : WorkspaceUiEvent
    data object PingNextModel : WorkspaceUiEvent
    data object ProbeAllModels : WorkspaceUiEvent

    data class OpenPersonalitySheet(val open: Boolean) : WorkspaceUiEvent
    data class SelectPersonality(val personalityId: String) : WorkspaceUiEvent

    data class OpenMemorySheet(val open: Boolean) : WorkspaceUiEvent
    data class MemorySearchChanged(val query: String) : WorkspaceUiEvent
    data class MemoryCategoryChanged(val category: String) : WorkspaceUiEvent
    data class SaveMemory(val category: String, val key: String, val valueText: String, val pinned: Boolean) : WorkspaceUiEvent
    data class ToggleMemoryPin(val memoryId: String, val pinned: Boolean) : WorkspaceUiEvent
    data class RequestDeleteMemory(val memory: MemoryEntry) : WorkspaceUiEvent
    data class DeleteMemory(val memoryId: String) : WorkspaceUiEvent

    data class OpenFilesSheet(val open: Boolean) : WorkspaceUiEvent
    data class SelectFilesFilter(val filter: FilesFilterTab) : WorkspaceUiEvent
    data class SaveFileToDownloads(val file: DeliverableFile) : WorkspaceUiEvent
    data class OpenDownloadedFile(val file: DeliverableFile) : WorkspaceUiEvent
    data class ShareDownloadedFile(val file: DeliverableFile) : WorkspaceUiEvent

    data class ResolveApproval(val approve: Boolean) : WorkspaceUiEvent
    data object DismissConfirmation : WorkspaceUiEvent
    data class OpenFullscreenVisualizer(val title: String, val html: String) : WorkspaceUiEvent
    data object CloseFullscreenVisualizer : WorkspaceUiEvent
    data class OpenFullscreenTable(val headers: List<String>, val rows: List<List<String>>) : WorkspaceUiEvent
    data object CloseFullscreenTable : WorkspaceUiEvent
    data class OpenFullscreenSlides(val block: SlidesVisualizerBlock) : WorkspaceUiEvent
    data object CloseFullscreenSlides : WorkspaceUiEvent
    data class OpenTutorial(val initialStep: Int = 0) : WorkspaceUiEvent
    data class SaveOnboardingApiKey(val apiKey: String) : WorkspaceUiEvent
    data object CompleteTutorial : WorkspaceUiEvent
    data object CycleTheme : WorkspaceUiEvent
    data object StartVoiceInput : WorkspaceUiEvent
    data object StopVoiceInput : WorkspaceUiEvent
    data object CancelVoiceInput : WorkspaceUiEvent
    data object RecordAudioPermissionDenied : WorkspaceUiEvent
    data class SpeakMessage(val messageId: String, val text: String) : WorkspaceUiEvent
    data object StopSpeaking : WorkspaceUiEvent
    data class RunDevicePlugin(val request: DevicePluginActionRequest) : WorkspaceUiEvent
    data object NavigateToProfile : WorkspaceUiEvent
    data object NavigateToSettings : WorkspaceUiEvent
}

sealed interface WorkspaceUiEffect {
    data object NavigateToAuth : WorkspaceUiEffect
    data object NavigateToProfile : WorkspaceUiEffect
    data object NavigateToSettings : WorkspaceUiEffect
    data class ShowSnackbar(val message: String) : WorkspaceUiEffect
    data class OpenLocalFile(val file: File, val mimeType: String) : WorkspaceUiEffect
    data class ShareLocalFile(val file: File, val mimeType: String) : WorkspaceUiEffect
}
