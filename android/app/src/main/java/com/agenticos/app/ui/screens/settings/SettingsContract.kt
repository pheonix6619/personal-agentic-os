package com.agenticos.app.ui.screens.settings

import com.agenticos.app.BuildConfig
import com.agenticos.app.domain.model.AccentPreset
import com.agenticos.app.domain.model.AppPreferences
import com.agenticos.app.domain.model.AssistantPersonality
import com.agenticos.app.domain.model.DeclarativePluginInstall
import com.agenticos.app.domain.model.DevicePluginActionRequest
import com.agenticos.app.domain.model.LocalPersonalityConfig
import com.agenticos.app.domain.model.McpDiscoveryResult
import com.agenticos.app.domain.model.McpServerConfig
import com.agenticos.app.domain.model.OtaReleaseInfo
import com.agenticos.app.domain.model.PersonaVoiceProfile
import com.agenticos.app.domain.model.PluginConfig
import com.agenticos.app.domain.model.ResponseStylePreferences
import com.agenticos.app.domain.model.ThemeMode
import com.agenticos.app.domain.model.UserProfile
import com.agenticos.app.domain.model.VoiceEngineType
import com.agenticos.app.domain.model.VoiceLanguage
import com.agenticos.app.domain.model.VoiceModelItem
import com.agenticos.app.domain.model.VoiceModelKind
import com.agenticos.app.domain.model.VoicePreferences
import com.agenticos.app.ui.components.DestructiveConfirmationRequest

data class PersonalityEditorState(
    val editingId: String? = null,
    val name: String = "",
    val description: String = "",
    val instructions: String = "",
)

data class SettingsUiState(
    val preferences: AppPreferences = AppPreferences(
        serverUrl = BuildConfig.DEFAULT_SERVER_URL,
        themeMode = ThemeMode.DARK,
        accentPreset = AccentPreset.SAGE_EMERALD,
        useDynamicColor = false,
        hapticsEnabled = true,
        reducedMotionOverride = false,
    ),
    val personalityConfig: LocalPersonalityConfig = LocalPersonalityConfig(),
    val personalityEditor: PersonalityEditorState? = null,
    val showPromptPreviewDialog: Boolean = false,
    val showImportExportDialog: Boolean = false,
    val importExportDraft: String = "",
    val pendingConfirmation: DestructiveConfirmationRequest? = null,
    val serverUrlDraft: String = BuildConfig.DEFAULT_SERVER_URL,
    val healthSummary: String = "",
    val healthHealthy: Boolean? = null,
    val isTestingHealth: Boolean = false,
    val systemPrompt: String = "",
    val defaultMode: String = "agent",
    val quizEnabled: Boolean = true,
    val mcpServers: List<McpServerConfig> = emptyList(),
    val plugins: List<PluginConfig> = emptyList(),
    val isLoadingExtensions: Boolean = true,
    val isSavingExtensions: Boolean = false,
    val isExportingDiagnostics: Boolean = false,
    val diagnosticReportPreview: String? = null,
    val otaRelease: OtaReleaseInfo? = null,
    val isCheckingUpdate: Boolean = false,
    val isDownloadingUpdate: Boolean = false,
    val otaDownloadProgress: Float = 0f,
    val otaDownloadedBytes: Long = 0L,
    val otaTotalBytes: Long = 0L,
    val currentUser: UserProfile? = null,
    val apiKeyDraft: String = "",
    val isSavingApiKey: Boolean = false,
    val showTutorialDialog: Boolean = false,
    val showAttachMcpDialog: Boolean = false,
    val showAddPluginDialog: Boolean = false,
    val canUseStdioMcp: Boolean = false,
    val pluginCategoryFilter: String = "all",
    val discoveringMcpId: String? = null,
    val mcpDiscoveryResults: Map<String, McpDiscoveryResult> = emptyMap(),
    val voicePrefs: VoicePreferences = VoicePreferences(),
    val voiceModels: List<VoiceModelItem> = emptyList(),
    val availableSystemVoices: List<String> = emptyList(),
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

sealed interface SettingsUiEvent {
    data class ServerUrlChanged(val value: String) : SettingsUiEvent
    data object TestServerHealth : SettingsUiEvent
    data class SelectThemeMode(val mode: ThemeMode) : SettingsUiEvent
    data class ToggleDynamicColor(val enabled: Boolean) : SettingsUiEvent
    data class SelectAccent(val preset: AccentPreset) : SettingsUiEvent
    data class ToggleHaptics(val enabled: Boolean) : SettingsUiEvent
    data class ToggleReducedMotion(val enabled: Boolean) : SettingsUiEvent

    // On-device Personality & System Behavior
    data class SelectPersonality(val id: String) : SettingsUiEvent
    data class SetDefaultPersonality(val id: String) : SettingsUiEvent
    data class OpenPersonalityEditor(val existing: AssistantPersonality? = null) : SettingsUiEvent
    data class UpdatePersonalityEditor(val editor: PersonalityEditorState) : SettingsUiEvent
    data object SavePersonalityEditor : SettingsUiEvent
    data object ClosePersonalityEditor : SettingsUiEvent
    data class DuplicatePersonality(val id: String) : SettingsUiEvent
    data class RequestDeletePersonality(val personality: AssistantPersonality) : SettingsUiEvent
    data class UpdateStylePrefs(val prefs: ResponseStylePreferences) : SettingsUiEvent
    data object RequestResetStylePrefs : SettingsUiEvent
    data class TogglePromptPreview(val show: Boolean) : SettingsUiEvent
    data class OpenImportExportDialog(val show: Boolean) : SettingsUiEvent
    data class ImportExportDraftChanged(val value: String) : SettingsUiEvent
    data object ImportPersonalityJson : SettingsUiEvent
    data object SyncPersonas : SettingsUiEvent
    data class ResolveEvolution(val personaId: String, val logId: String, val approve: Boolean) : SettingsUiEvent
    data class RollbackEvolution(val personaId: String, val logId: String? = null) : SettingsUiEvent

    // Server extensions & confirmations
    data class SystemPromptChanged(val value: String) : SettingsUiEvent
    data class DefaultModeChanged(val mode: String) : SettingsUiEvent
    data class ToggleQuizSchema(val enabled: Boolean) : SettingsUiEvent
    data class ToggleMcpServer(val id: String, val enabled: Boolean) : SettingsUiEvent
    data class RequestRemoveMcpServer(val mcp: McpServerConfig) : SettingsUiEvent
    data class ShowAttachMcpDialog(val show: Boolean) : SettingsUiEvent
    data class AttachMcpServer(
        val name: String,
        val url: String,
        val transport: String,
        val readOnly: Boolean = false,
        val authHeaderName: String = "Authorization",
        val authToken: String = "",
    ) : SettingsUiEvent
    data class TogglePlugin(val id: String, val enabled: Boolean) : SettingsUiEvent
    data class SelectPluginCategory(val category: String) : SettingsUiEvent
    data class ShowAddPluginDialog(val show: Boolean) : SettingsUiEvent
    data class InstallDeclarativePlugin(val spec: DeclarativePluginInstall) : SettingsUiEvent
    data class RequestUninstallPlugin(val plugin: PluginConfig) : SettingsUiEvent
    data class DiscoverMcpTools(val serverId: String) : SettingsUiEvent
    data object SaveExtensions : SettingsUiEvent
    data class SelectSttEngine(val engine: VoiceEngineType) : SettingsUiEvent
    data class SelectTtsEngine(val engine: VoiceEngineType) : SettingsUiEvent
    data class SelectVoiceLanguage(val language: VoiceLanguage) : SettingsUiEvent
    data class SetSpeechSpeed(val speed: Float) : SettingsUiEvent
    data class ToggleAutoSpeak(val enabled: Boolean) : SettingsUiEvent
    data class TogglePreferOfflineSystemStt(val enabled: Boolean) : SettingsUiEvent
    data class UpdatePersonaVoiceProfile(val personalityId: String, val profile: PersonaVoiceProfile) : SettingsUiEvent
    data class ResetPersonaVoiceProfile(val personalityId: String) : SettingsUiEvent
    data class RunDeviceToolAction(val request: DevicePluginActionRequest) : SettingsUiEvent
    data class SelectSystemVoice(val voiceName: String) : SettingsUiEvent
    data class SelectActiveVoiceModel(val modelId: String, val kind: VoiceModelKind) : SettingsUiEvent
    data class DownloadVoiceModel(val modelId: String) : SettingsUiEvent
    data class CancelVoiceModelDownload(val modelId: String) : SettingsUiEvent
    data class RequestDeleteVoiceModel(val item: VoiceModelItem) : SettingsUiEvent
    data object ExportDiagnostics : SettingsUiEvent
    data object DismissDiagnosticsPreview : SettingsUiEvent
    data object CheckAppUpdate : SettingsUiEvent
    data object InstallAppUpdate : SettingsUiEvent
    data class ApiKeyDraftChanged(val value: String) : SettingsUiEvent
    data class SaveApiKey(val rawKey: String? = null) : SettingsUiEvent
    data object RequestRemoveApiKey : SettingsUiEvent
    data class ShowTutorial(val show: Boolean) : SettingsUiEvent
    data object DismissConfirmation : SettingsUiEvent
    data object NavigateBack : SettingsUiEvent
}

sealed interface SettingsUiEffect {
    data object NavigateBack : SettingsUiEffect
    data class InstallApkFile(val apkFile: java.io.File) : SettingsUiEffect
}
