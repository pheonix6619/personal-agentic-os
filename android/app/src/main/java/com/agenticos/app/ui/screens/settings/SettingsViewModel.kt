package com.agenticos.app.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.agenticos.app.BuildConfig
import com.agenticos.app.domain.model.AppPreferences
import com.agenticos.app.domain.model.AssistantPersonality
import com.agenticos.app.domain.model.McpServerConfig
import com.agenticos.app.domain.model.PluginConfig
import com.agenticos.app.domain.model.UserExtensions
import com.agenticos.app.domain.usecase.CheckServerHealthUseCase
import com.agenticos.app.domain.usecase.ManageProfileSecurityUseCase
import com.agenticos.app.domain.usecase.PersonalityManagerUseCase
import com.agenticos.app.domain.usecase.PreferencesAndExtensionsUseCase
import com.agenticos.app.ui.components.DestructiveConfirmationRequest
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val checkHealth: CheckServerHealthUseCase,
    private val profileSecurity: ManageProfileSecurityUseCase,
    private val prefsAndExtensions: PreferencesAndExtensionsUseCase,
    private val personalityManager: PersonalityManagerUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    private val _effects = Channel<SettingsUiEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    init {
        observePreferences()
        observePersonalityConfig()
        loadInitialData()
    }

    fun onEvent(event: SettingsUiEvent) {
        when (event) {
            is SettingsUiEvent.ServerUrlChanged -> _state.update {
                it.copy(serverUrlDraft = event.value, errorMessage = null, statusMessage = null)
            }
            SettingsUiEvent.TestServerHealth -> testHealth()
            is SettingsUiEvent.SelectThemeMode -> updatePrefs { it.copy(themeMode = event.mode) }
            is SettingsUiEvent.ToggleDynamicColor -> updatePrefs { it.copy(useDynamicColor = event.enabled) }
            is SettingsUiEvent.SelectAccent -> updatePrefs { it.copy(accentPreset = event.preset) }
            is SettingsUiEvent.ToggleHaptics -> updatePrefs { it.copy(hapticsEnabled = event.enabled) }
            is SettingsUiEvent.ToggleReducedMotion -> updatePrefs { it.copy(reducedMotionOverride = event.enabled) }

            is SettingsUiEvent.SelectPersonality -> selectPersonality(event.id)
            is SettingsUiEvent.SetDefaultPersonality -> setDefaultPersonality(event.id)
            is SettingsUiEvent.OpenPersonalityEditor -> openPersonalityEditor(event.existing)
            is SettingsUiEvent.UpdatePersonalityEditor -> _state.update { it.copy(personalityEditor = event.editor) }
            SettingsUiEvent.SavePersonalityEditor -> savePersonalityEditor()
            SettingsUiEvent.ClosePersonalityEditor -> requestClosePersonalityEditor()
            is SettingsUiEvent.DuplicatePersonality -> duplicatePersonality(event.id)
            is SettingsUiEvent.RequestDeletePersonality -> confirmDeletePersonality(event.personality)
            is SettingsUiEvent.UpdateStylePrefs -> updateStylePrefs(event.prefs)
            SettingsUiEvent.RequestResetStylePrefs -> confirmResetStylePrefs()
            is SettingsUiEvent.TogglePromptPreview -> _state.update { it.copy(showPromptPreviewDialog = event.show) }
            is SettingsUiEvent.OpenImportExportDialog -> openImportExportDialog(event.show)
            is SettingsUiEvent.ImportExportDraftChanged -> _state.update { it.copy(importExportDraft = event.value) }
            SettingsUiEvent.ImportPersonalityJson -> importPersonalityJson()
            SettingsUiEvent.SyncPersonas -> syncPersonas(userInitiated = true)
            is SettingsUiEvent.ResolveEvolution -> resolveEvolution(event.personaId, event.logId, event.approve)
            is SettingsUiEvent.RollbackEvolution -> rollbackEvolution(event.personaId, event.logId)

            is SettingsUiEvent.SystemPromptChanged -> _state.update { it.copy(systemPrompt = event.value, statusMessage = null) }
            is SettingsUiEvent.DefaultModeChanged -> _state.update { it.copy(defaultMode = event.mode, statusMessage = null) }
            is SettingsUiEvent.ToggleQuizSchema -> _state.update { it.copy(quizEnabled = event.enabled, statusMessage = null) }
            is SettingsUiEvent.ToggleMcpServer -> _state.update { st ->
                st.copy(mcpServers = st.mcpServers.map { if (it.id == event.id) it.copy(enabled = event.enabled) else it })
            }
            is SettingsUiEvent.RequestRemoveMcpServer -> confirmRemoveMcpServer(event.mcp)
            is SettingsUiEvent.ShowAttachMcpDialog -> _state.update { it.copy(showAttachMcpDialog = event.show) }
            is SettingsUiEvent.AttachMcpServer -> attachMcp(event)
            is SettingsUiEvent.TogglePlugin -> _state.update { st ->
                st.copy(plugins = st.plugins.map { if (it.id == event.id) it.copy(enabled = event.enabled) else it })
            }
            is SettingsUiEvent.ShowAddPluginDialog -> _state.update { it.copy(showAddPluginDialog = event.show) }
            is SettingsUiEvent.AddPlugin -> addPlugin(event.name)
            SettingsUiEvent.SaveExtensions -> saveExtensions()
            SettingsUiEvent.ExportDiagnostics -> exportDiagnostics()
            SettingsUiEvent.DismissDiagnosticsPreview -> _state.update { it.copy(diagnosticReportPreview = null) }
            SettingsUiEvent.CheckAppUpdate -> checkAppUpdate()
            SettingsUiEvent.InstallAppUpdate -> installAppUpdate()
            is SettingsUiEvent.ApiKeyDraftChanged -> _state.update {
                it.copy(apiKeyDraft = event.value, errorMessage = null, statusMessage = null)
            }
            is SettingsUiEvent.SaveApiKey -> saveApiKey(event.rawKey ?: _state.value.apiKeyDraft)
            SettingsUiEvent.RequestRemoveApiKey -> confirmRemoveApiKey()
            is SettingsUiEvent.ShowTutorial -> _state.update { it.copy(showTutorialDialog = event.show) }
            SettingsUiEvent.DismissConfirmation -> _state.update { it.copy(pendingConfirmation = null) }
            SettingsUiEvent.NavigateBack -> _effects.trySend(SettingsUiEffect.NavigateBack)
        }
    }

    private fun observePreferences() {
        viewModelScope.launch {
            prefsAndExtensions.observePreferences().collect { prefs ->
                _state.update {
                    it.copy(
                        preferences = prefs,
                        serverUrlDraft = if (it.serverUrlDraft == BuildConfig.DEFAULT_SERVER_URL) prefs.serverUrl else it.serverUrlDraft,
                    )
                }
            }
        }
    }

    private fun observePersonalityConfig() {
        viewModelScope.launch {
            personalityManager.observeConfig().collect { cfg ->
                _state.update { it.copy(personalityConfig = cfg) }
            }
        }
    }

    private fun selectPersonality(id: String) {
        viewModelScope.launch {
            personalityManager.selectActive(id)
            _state.update { it.copy(statusMessage = "Active personality updated on device", errorMessage = null) }
        }
    }

    private fun setDefaultPersonality(id: String) {
        viewModelScope.launch {
            personalityManager.setDefault(id)
            _state.update { it.copy(statusMessage = "Default personality for new chats saved locally", errorMessage = null) }
        }
    }

    private fun openPersonalityEditor(existing: AssistantPersonality?) {
        _state.update {
            it.copy(
                personalityEditor = if (existing != null) {
                    PersonalityEditorState(
                        editingId = if (existing.isBuiltIn) null else existing.id,
                        name = if (existing.isBuiltIn) "${existing.name} Custom" else existing.name,
                        description = existing.description,
                        instructions = existing.instructions,
                    )
                } else {
                    PersonalityEditorState(name = "", description = "", instructions = "")
                }
            )
        }
    }

    private fun requestClosePersonalityEditor() {
        val ed = _state.value.personalityEditor ?: return
        if (ed.name.isBlank() && ed.instructions.isBlank()) {
            _state.update { it.copy(personalityEditor = null) }
            return
        }
        _state.update {
            it.copy(
                pendingConfirmation = DestructiveConfirmationRequest(
                    title = "Discard unsaved personality?",
                    explanation = "Any edits made to \"${ed.name.ifBlank { "this persona" }}\" will not be saved.",
                    reversibleNote = "You can tap Cancel to continue editing.",
                    confirmLabel = "Discard",
                    onConfirm = { _state.update { st -> st.copy(personalityEditor = null) } },
                )
            )
        }
    }

    private fun savePersonalityEditor() {
        val ed = _state.value.personalityEditor ?: return
        if (ed.name.isBlank() || ed.instructions.isBlank()) return
        viewModelScope.launch {
            personalityManager.saveCustom(
                id = ed.editingId,
                name = ed.name,
                description = ed.description,
                instructions = ed.instructions,
                activateImmediately = true,
            )
            _state.update {
                it.copy(
                    personalityEditor = null,
                    statusMessage = "Saved \"${ed.name.trim()}\" locally on device",
                )
            }
        }
    }

    private fun duplicatePersonality(id: String) {
        viewModelScope.launch {
            val copy = personalityManager.duplicate(id)
            if (copy != null) {
                _state.update { it.copy(statusMessage = "Duplicated as \"${copy.name}\"") }
            }
        }
    }

    private fun confirmDeletePersonality(personality: AssistantPersonality) {
        if (personality.isBuiltIn) return
        _state.update {
            it.copy(
                pendingConfirmation = DestructiveConfirmationRequest(
                    title = "Delete custom personality?",
                    explanation = "Delete \"${personality.name}\" permanently from on-device storage.",
                    reversibleNote = "Cannot be undone unless you have exported a JSON backup.",
                    confirmLabel = "Delete",
                    onConfirm = {
                        viewModelScope.launch {
                            personalityManager.deleteCustom(personality.id)
                            _state.update { st -> st.copy(statusMessage = "Deleted \"${personality.name}\"") }
                        }
                    },
                )
            )
        }
    }

    private fun updateStylePrefs(prefs: com.agenticos.app.domain.model.ResponseStylePreferences) {
        viewModelScope.launch {
            personalityManager.updateStyle(prefs)
        }
    }

    private fun confirmResetStylePrefs() {
        _state.update {
            it.copy(
                pendingConfirmation = DestructiveConfirmationRequest(
                    title = "Reset behavior instructions?",
                    explanation = "Restore tone, length, formatting, depth, and custom instructions to defaults.",
                    reversibleNote = "Your saved custom personalities will remain intact.",
                    confirmLabel = "Reset",
                    onConfirm = {
                        viewModelScope.launch {
                            personalityManager.resetStyle()
                            _state.update { st -> st.copy(statusMessage = "Behavior instructions reset to defaults") }
                        }
                    },
                )
            )
        }
    }

    private fun openImportExportDialog(show: Boolean) {
        if (!show) {
            _state.update { it.copy(showImportExportDialog = false) }
            return
        }
        viewModelScope.launch {
            val exported = personalityManager.exportJson()
            _state.update { it.copy(showImportExportDialog = true, importExportDraft = exported) }
        }
    }

    private fun importPersonalityJson() {
        val raw = _state.value.importExportDraft
        viewModelScope.launch {
            runCatching { personalityManager.importJson(raw) }
                .onSuccess {
                    _state.update {
                        it.copy(
                            showImportExportDialog = false,
                            statusMessage = "Imported personality configuration locally",
                            errorMessage = null,
                        )
                    }
                }
                .onFailure { err ->
                    _state.update { it.copy(errorMessage = "Invalid personality JSON: ${err.message}") }
                }
        }
    }

    private fun confirmRemoveMcpServer(mcp: McpServerConfig) {
        _state.update {
            it.copy(
                pendingConfirmation = DestructiveConfirmationRequest(
                    title = "Remove MCP server?",
                    explanation = "Remove \"${mcp.name}\" (${mcp.url}) from your configured MCP servers.",
                    reversibleNote = "You can re-attach this endpoint later using its URL.",
                    confirmLabel = "Remove",
                    onConfirm = {
                        _state.update { st -> st.copy(mcpServers = st.mcpServers.filterNot { it.id == mcp.id }) }
                        saveExtensions()
                    },
                )
            )
        }
    }

    private fun loadInitialData() {
        viewModelScope.launch {
            runCatching { profileSecurity.fetchMe() }.onSuccess { user ->
                _state.update { it.copy(currentUser = user) }
            }
            runCatching { personalityManager.syncFromRemote() }
            try {
                val ext = prefsAndExtensions.fetchExtensions()
                _state.update {
                    it.copy(
                        systemPrompt = ext.systemPrompt,
                        defaultMode = ext.defaultMode,
                        quizEnabled = ext.quizEnabled,
                        mcpServers = ext.mcpServers,
                        plugins = ext.plugins,
                        isLoadingExtensions = false,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update {
                    it.copy(
                        isLoadingExtensions = false,
                        errorMessage = err.message ?: "Unable to load extensions",
                    )
                }
            }
            testHealth()
        }
    }

    private fun syncPersonas(userInitiated: Boolean) {
        viewModelScope.launch {
            runCatching { personalityManager.syncFromRemote() }
                .onSuccess {
                    if (userInitiated) {
                        _state.update { it.copy(statusMessage = "Personas & evolution logs synced", errorMessage = null) }
                    }
                }
                .onFailure { err ->
                    if (userInitiated) {
                        _state.update { it.copy(errorMessage = err.message ?: "Failed to sync personas") }
                    }
                }
        }
    }

    private fun resolveEvolution(personaId: String, logId: String, approve: Boolean) {
        viewModelScope.launch {
            runCatching { personalityManager.resolveEvolution(personaId, logId, approve) }
                .onSuccess {
                    val label = if (approve) "Approved trait adjustment" else "Rejected trait adjustment"
                    _state.update { it.copy(statusMessage = label, errorMessage = null) }
                }
                .onFailure { err ->
                    _state.update { it.copy(errorMessage = err.message ?: "Failed to resolve evolution") }
                }
        }
    }

    private fun rollbackEvolution(personaId: String, logId: String?) {
        viewModelScope.launch {
            runCatching { personalityManager.rollbackEvolution(personaId, logId) }
                .onSuccess {
                    _state.update { it.copy(statusMessage = "Reverted trait adjustment", errorMessage = null) }
                }
                .onFailure { err ->
                    _state.update { it.copy(errorMessage = err.message ?: "Unable to rollback evolution") }
                }
        }
    }

    private fun testHealth() {
        viewModelScope.launch {
            _state.update { it.copy(isTestingHealth = true, errorMessage = null) }
            try {
                val health = checkHealth(_state.value.serverUrlDraft)
                val rssText = health.rssMb?.let { "${it.toInt()} MB RSS" } ?: health.sqlite
                _state.update {
                    it.copy(
                        isTestingHealth = false,
                        healthHealthy = health.status == "ok",
                        healthSummary = "Healthy ($rssText, ${health.modelsClosed} models)",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update {
                    it.copy(
                        isTestingHealth = false,
                        healthHealthy = false,
                        healthSummary = err.message ?: "Unreachable",
                    )
                }
            }
        }
    }

    private fun updatePrefs(transform: (AppPreferences) -> AppPreferences) {
        viewModelScope.launch {
            prefsAndExtensions.updatePreferences(transform)
        }
    }

    private fun attachMcp(event: SettingsUiEvent.AttachMcpServer) {
        val cleanName = event.name.trim()
        val cleanUrl = event.url.trim()
        if (cleanName.isEmpty() || cleanUrl.isEmpty()) return
        val newEntry = McpServerConfig(
            id = cleanName.lowercase().replace(Regex("[^a-z0-9]+"), "_").take(32) +
                "_" + UUID.randomUUID().toString().take(4),
            name = cleanName,
            url = cleanUrl,
            transport = event.transport,
            enabled = true,
        )
        _state.update { it.copy(mcpServers = it.mcpServers + newEntry, showAttachMcpDialog = false) }
        saveExtensions()
    }

    private fun addPlugin(rawName: String) {
        val cleanName = rawName.trim()
        if (cleanName.isEmpty()) return
        val id = cleanName.lowercase().replace(Regex("[^a-z0-9]+"), "_").take(32)
        val entry = PluginConfig(id = id, name = cleanName, enabled = true)
        _state.update { it.copy(plugins = it.plugins + entry, showAddPluginDialog = false) }
        saveExtensions()
    }

    private fun saveExtensions() {
        val current = _state.value
        viewModelScope.launch {
            _state.update { it.copy(isSavingExtensions = true, errorMessage = null, statusMessage = null) }
            try {
                val saved = prefsAndExtensions.saveExtensions(
                    UserExtensions(
                        systemPrompt = current.systemPrompt,
                        defaultMode = current.defaultMode,
                        quizEnabled = current.quizEnabled,
                        mcpServers = current.mcpServers,
                        plugins = current.plugins,
                        updatedAt = null,
                    )
                )
                _state.update {
                    it.copy(
                        systemPrompt = saved.systemPrompt,
                        defaultMode = saved.defaultMode,
                        quizEnabled = saved.quizEnabled,
                        mcpServers = saved.mcpServers,
                        plugins = saved.plugins,
                        isSavingExtensions = false,
                        statusMessage = "Extensions & customizations saved",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update {
                    it.copy(
                        isSavingExtensions = false,
                        errorMessage = err.message ?: "Failed to save extensions",
                    )
                }
            }
        }
    }

    private fun exportDiagnostics() {
        viewModelScope.launch {
            _state.update { it.copy(isExportingDiagnostics = true, errorMessage = null, statusMessage = null) }
            try {
                val report = prefsAndExtensions.exportDiagnosticsSnapshot()
                _state.update {
                    it.copy(
                        isExportingDiagnostics = false,
                        diagnosticReportPreview = report,
                        statusMessage = "Diagnostics saved to Downloads/AgenticOS/AgenticOS_Diagnostics.json",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update {
                    it.copy(
                        isExportingDiagnostics = false,
                        errorMessage = err.message ?: "Failed to export diagnostics",
                    )
                }
            }
        }
    }

    private fun checkAppUpdate() {
        viewModelScope.launch {
            _state.update { it.copy(isCheckingUpdate = true, errorMessage = null, statusMessage = null) }
            try {
                val release = prefsAndExtensions.checkForAppUpdate()
                val msg = when {
                    !release.available -> "No OTA release published on server yet."
                    release.versionCode > BuildConfig.VERSION_CODE ->
                        "Update v${release.versionName} available!"
                    else -> "You are on the latest version (${BuildConfig.VERSION_NAME})."
                }
                _state.update {
                    it.copy(
                        isCheckingUpdate = false,
                        otaRelease = release,
                        statusMessage = msg,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update {
                    it.copy(
                        isCheckingUpdate = false,
                        errorMessage = err.message ?: "Failed to check for updates",
                    )
                }
            }
        }
    }

    private fun installAppUpdate() {
        val release = _state.value.otaRelease ?: return
        viewModelScope.launch {
            _state.update { it.copy(isDownloadingUpdate = true, errorMessage = null) }
            try {
                val apkFile = prefsAndExtensions.downloadVerifiedUpdateApk(release)
                _state.update { it.copy(isDownloadingUpdate = false) }
                _effects.send(SettingsUiEffect.InstallApkFile(apkFile))
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update {
                    it.copy(
                        isDownloadingUpdate = false,
                        errorMessage = err.message ?: "Failed to download verified APK",
                    )
                }
            }
        }
    }

    private fun saveApiKey(rawKey: String) {
        viewModelScope.launch {
            _state.update { it.copy(isSavingApiKey = true, errorMessage = null, statusMessage = null) }
            try {
                val updated = profileSecurity.saveNvidiaApiKey(rawKey, validateKey = true)
                _state.update {
                    it.copy(
                        currentUser = updated,
                        apiKeyDraft = "",
                        isSavingApiKey = false,
                        showTutorialDialog = false,
                        statusMessage = "NVIDIA NIM API key hashed, encrypted, and saved under your profile",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update {
                    it.copy(
                        isSavingApiKey = false,
                        errorMessage = err.message ?: "Failed to verify and save API key",
                    )
                }
            }
        }
    }

    private fun confirmRemoveApiKey() {
        _state.update {
            it.copy(
                pendingConfirmation = DestructiveConfirmationRequest(
                    title = "Remove NVIDIA NIM API Key?",
                    explanation = "Your encrypted API key will be permanently deleted from your isolated server profile.",
                    reversibleNote = "You will need to enter a valid nvapi-... key before running future AI requests.",
                    confirmLabel = "Remove Key",
                    onConfirm = {
                        viewModelScope.launch {
                            _state.update { st -> st.copy(isSavingApiKey = true) }
                            try {
                                val updated = profileSecurity.deleteNvidiaApiKey()
                                _state.update { st ->
                                    st.copy(
                                        currentUser = updated,
                                        isSavingApiKey = false,
                                        statusMessage = "Personal NVIDIA NIM API key removed",
                                    )
                                }
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (err: Exception) {
                                _state.update { st ->
                                    st.copy(
                                        isSavingApiKey = false,
                                        errorMessage = err.message ?: "Failed to remove API key",
                                    )
                                }
                            }
                        }
                    },
                )
            )
        }
    }
}
