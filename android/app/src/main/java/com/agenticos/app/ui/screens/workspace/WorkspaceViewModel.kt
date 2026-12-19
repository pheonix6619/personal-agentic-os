package com.agenticos.app.ui.screens.workspace

import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.agenticos.app.domain.model.ChatMessage
import com.agenticos.app.domain.model.Conversation
import com.agenticos.app.domain.model.DeliverableFile
import com.agenticos.app.domain.model.DevicePluginActionRequest
import com.agenticos.app.domain.model.DevicePluginId
import com.agenticos.app.domain.model.MemoryEntry
import com.agenticos.app.domain.model.PromptComposer
import com.agenticos.app.domain.model.PromptTreeParser
import com.agenticos.app.domain.model.RequestLifecycleState
import com.agenticos.app.domain.model.ResponseTiming
import com.agenticos.app.domain.model.SseStreamEvent
import com.agenticos.app.domain.model.ThemeMode
import com.agenticos.app.domain.model.TtsPlaybackState
import com.agenticos.app.domain.usecase.BackgroundTurnUseCase
import com.agenticos.app.data.notify.AppNotificationCoordinator
import com.agenticos.app.domain.usecase.ConversationCatalogUseCase
import com.agenticos.app.domain.usecase.DevicePluginUseCase
import com.agenticos.app.domain.usecase.FilesVaultUseCase
import com.agenticos.app.domain.usecase.ManageProfileSecurityUseCase
import com.agenticos.app.domain.usecase.MemoryVaultUseCase
import com.agenticos.app.domain.usecase.ModelRouterUseCase
import com.agenticos.app.domain.usecase.PersonalityManagerUseCase
import com.agenticos.app.domain.usecase.PreferencesAndExtensionsUseCase
import com.agenticos.app.domain.usecase.StreamConversationTurnUseCase
import com.agenticos.app.domain.usecase.UploadAttachmentUseCase
import com.agenticos.app.domain.usecase.VoiceAssistantUseCase
import com.agenticos.app.ui.components.DestructiveConfirmationRequest
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class WorkspaceViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val profileSecurity: ManageProfileSecurityUseCase,
    private val conversationCatalog: ConversationCatalogUseCase,
    private val uploadAttachment: UploadAttachmentUseCase,
    private val streamTurn: StreamConversationTurnUseCase,
    private val modelRouter: ModelRouterUseCase,
    private val memoryVault: MemoryVaultUseCase,
    private val filesVault: FilesVaultUseCase,
    private val prefsAndExtensions: PreferencesAndExtensionsUseCase,
    private val personalityManager: PersonalityManagerUseCase,
    private val voiceAssistant: VoiceAssistantUseCase,
    private val devicePlugin: DevicePluginUseCase,
    private val backgroundTurn: BackgroundTurnUseCase,
    private val notificationCoordinator: AppNotificationCoordinator,
) : ViewModel() {

    private val _state = MutableStateFlow(WorkspaceUiState())
    val state: StateFlow<WorkspaceUiState> = _state.asStateFlow()

    private val _effects = Channel<WorkspaceUiEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    private var streamJob: Job? = null
    private var activeCancelJob: Job? = null
    private var messageObserverJob: Job? = null
    private var periodicPingJob: Job? = null
    private var initialPrefsLoaded = false
    private val timingsByMessageId = object : LinkedHashMap<String, ResponseTiming>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ResponseTiming>?): Boolean = size > 48
    }

    init {
        observePreferences()
        observeVoicePreferences()
        observeVoiceRuntimeStatus()
        observePersonalityConfig()
        observeCachedConversations()
        persistActiveConversationHandle()
        initializeSessionData()
    }

    private fun persistActiveConversationHandle() {
        viewModelScope.launch {
            state
                .map { it.activeConversation?.id }
                .distinctUntilChanged()
                .collect { activeId ->
                    if (activeId != null) {
                        savedStateHandle[KEY_ACTIVE_CONV_ID] = activeId
                    } else {
                        savedStateHandle.remove<String>(KEY_ACTIVE_CONV_ID)
                    }
                }
        }
    }

    private companion object {
        const val KEY_ACTIVE_CONV_ID = "active_conv_id"
    }

    fun onEvent(event: WorkspaceUiEvent) {
        when (event) {
            is WorkspaceUiEvent.SharedTextReceived -> {
                _state.update { current ->
                    val merged = if (current.promptText.isBlank()) event.text else "${current.promptText}\n${event.text}"
                    current.copy(promptText = merged)
                }
            }
            is WorkspaceUiEvent.SharedImagesReceived -> uploadImages(event.uris)
            is WorkspaceUiEvent.ConversationSearchChanged -> {
                _state.update { it.copy(conversationSearch = event.query) }
                refreshConversations(event.query)
            }
            is WorkspaceUiEvent.SelectConversation -> selectConversation(event.conversationId)
            WorkspaceUiEvent.CreateNewChat -> createNewConversation()
            is WorkspaceUiEvent.RequestDeleteConversation -> confirmDeleteConversation(event.conversation)
            is WorkspaceUiEvent.DeleteConversation -> deleteConversation(event.conversationId)
            is WorkspaceUiEvent.PromptChanged -> _state.update { it.copy(promptText = event.value) }
            WorkspaceUiEvent.ToggleThinking -> toggleThinking()
            WorkspaceUiEvent.ToggleTools -> toggleToolsSafely()
            is WorkspaceUiEvent.OpenAttachmentSheet -> _state.update { it.copy(showAttachmentSheet = event.open) }
            is WorkspaceUiEvent.StartEditMessage -> _state.update {
                it.copy(editingMessageId = event.messageId, editingDraftText = event.initialText)
            }
            is WorkspaceUiEvent.EditDraftChanged -> _state.update { it.copy(editingDraftText = event.value) }
            WorkspaceUiEvent.CancelEditMessage -> _state.update {
                it.copy(editingMessageId = null, editingDraftText = "")
            }
            is WorkspaceUiEvent.SubmitEditedMessage -> submitEditedMessage(event.messageId)
            is WorkspaceUiEvent.SelectBranch -> selectConversationBranch(event.branchMessageId)
            is WorkspaceUiEvent.OpenSourcesSheet -> _state.update { it.copy(activeSourcesSheet = event.references) }
            WorkspaceUiEvent.CloseSourcesSheet -> _state.update { it.copy(activeSourcesSheet = null) }
            is WorkspaceUiEvent.AttachImages -> uploadImages(event.uris)
            is WorkspaceUiEvent.RemovePendingImage -> _state.update { st ->
                st.copy(pendingImages = st.pendingImages.filterNot { it.id == event.attachmentId })
            }
            WorkspaceUiEvent.SendPrompt -> sendMessage()
            is WorkspaceUiEvent.SubmitStructuredPrompt -> sendStructuredPrompt(event.prompt, event.onError)
            WorkspaceUiEvent.StopStreaming -> stopStreaming()
            is WorkspaceUiEvent.ResendMessage -> resendLastOrTarget(event.assistantMessageId)
            WorkspaceUiEvent.DismissErrorPopup -> _state.update { it.copy(errorPopupMessage = null) }
            is WorkspaceUiEvent.SwitchUnavailableModel -> switchUnavailableModelAndRetry(event.targetModelId)
            WorkspaceUiEvent.DismissUnavailableModelDialog -> _state.update { it.copy(unavailableModelPrompt = null) }
            is WorkspaceUiEvent.OpenModelSheet -> {
                _state.update { it.copy(showModelSheet = event.open) }
                if (event.open) refreshModels()
            }
            WorkspaceUiEvent.RefreshModels -> refreshModels()
            is WorkspaceUiEvent.SelectModel -> selectModel(event.modelId)
            WorkspaceUiEvent.PingNextModel -> pingNextModel()
            WorkspaceUiEvent.ProbeAllModels -> probeAllModels()
            is WorkspaceUiEvent.OpenPersonalitySheet -> _state.update { it.copy(showPersonalitySheet = event.open) }
            is WorkspaceUiEvent.SelectPersonality -> selectPersonalityMidConversation(event.personalityId)
            is WorkspaceUiEvent.OpenMemorySheet -> {
                _state.update { it.copy(showMemorySheet = event.open) }
                if (event.open) refreshMemories()
            }
            is WorkspaceUiEvent.MemorySearchChanged -> {
                _state.update { it.copy(memorySearch = event.query) }
                refreshMemories()
            }
            is WorkspaceUiEvent.MemoryCategoryChanged -> {
                _state.update { it.copy(memoryCategoryFilter = event.category) }
                refreshMemories()
            }
            is WorkspaceUiEvent.SaveMemory -> saveMemory(event)
            is WorkspaceUiEvent.ToggleMemoryPin -> toggleMemoryPin(event.memoryId, event.pinned)
            is WorkspaceUiEvent.RequestDeleteMemory -> confirmDeleteMemory(event.memory)
            is WorkspaceUiEvent.DeleteMemory -> deleteMemory(event.memoryId)
            is WorkspaceUiEvent.OpenFilesSheet -> {
                _state.update { it.copy(showFilesSheet = event.open) }
                if (event.open) refreshFiles()
            }
            is WorkspaceUiEvent.SelectFilesFilter -> _state.update { it.copy(filesFilter = event.filter) }
            is WorkspaceUiEvent.SaveFileToDownloads -> downloadFile(event.file, action = "save")
            is WorkspaceUiEvent.OpenDownloadedFile -> downloadFile(event.file, action = "open")
            is WorkspaceUiEvent.ShareDownloadedFile -> downloadFile(event.file, action = "share")
            is WorkspaceUiEvent.ResolveApproval -> resolveTier3Approval(event.approve)
            WorkspaceUiEvent.DismissConfirmation -> _state.update { it.copy(pendingConfirmation = null) }
            is WorkspaceUiEvent.OpenFullscreenVisualizer -> _state.update {
                it.copy(fullscreenVisualizer = FullscreenVisualizerState(event.title, event.html))
            }
            WorkspaceUiEvent.CloseFullscreenVisualizer -> _state.update { it.copy(fullscreenVisualizer = null) }
            is WorkspaceUiEvent.OpenFullscreenTable -> _state.update {
                it.copy(fullscreenTable = FullscreenTableState(event.headers, event.rows))
            }
            WorkspaceUiEvent.CloseFullscreenTable -> _state.update { it.copy(fullscreenTable = null) }
            is WorkspaceUiEvent.OpenFullscreenSlides -> _state.update {
                it.copy(fullscreenSlides = event.block)
            }
            WorkspaceUiEvent.CloseFullscreenSlides -> _state.update { it.copy(fullscreenSlides = null) }
            is WorkspaceUiEvent.OpenTutorial -> _state.update {
                it.copy(
                    showTutorialDialog = true,
                    tutorialInitialStep = event.initialStep,
                    onboardingApiKeyError = null,
                )
            }
            is WorkspaceUiEvent.SaveOnboardingApiKey -> saveOnboardingApiKey(event.apiKey)
            WorkspaceUiEvent.CompleteTutorial -> completeTutorial()
            WorkspaceUiEvent.CycleTheme -> cycleTheme()
            WorkspaceUiEvent.AppResumed -> syncActiveConversationOnResume()
            WorkspaceUiEvent.StartVoiceInput -> startVoiceListening()
            WorkspaceUiEvent.StopVoiceInput -> stopVoiceListening()
            WorkspaceUiEvent.CancelVoiceInput -> voiceAssistant.cancelListening()
            WorkspaceUiEvent.RecordAudioPermissionDenied -> _effects.trySend(
                WorkspaceUiEffect.ShowSnackbar("Microphone permission is needed for on-device voice input.")
            )
            is WorkspaceUiEvent.SpeakMessage -> speakOrToggleMessage(event.messageId, event.text)
            WorkspaceUiEvent.StopSpeaking -> voiceAssistant.stopSpeaking()
            is WorkspaceUiEvent.RunDevicePlugin -> handleDevicePlugin(event.request)
            WorkspaceUiEvent.NavigateToProfile -> _effects.trySend(WorkspaceUiEffect.NavigateToProfile)
            WorkspaceUiEvent.NavigateToSettings -> _effects.trySend(WorkspaceUiEffect.NavigateToSettings)
        }
    }

    private fun observeVoicePreferences() {
        viewModelScope.launch {
            prefsAndExtensions.observeVoicePreferences().collect { voicePrefs ->
                _state.update { it.copy(voicePrefs = voicePrefs) }
            }
        }
    }

    private fun observeVoiceRuntimeStatus() {
        viewModelScope.launch {
            var lastError: String? = null
            voiceAssistant.runtimeStatus.collect { status ->
                _state.update { it.copy(voiceStatus = status) }
                val err = status.errorMessage
                if (!err.isNullOrBlank() && err != lastError) {
                    lastError = err
                    _effects.send(WorkspaceUiEffect.ShowSnackbar(err))
                } else if (err.isNullOrBlank()) {
                    lastError = null
                }
            }
        }
    }

    private fun observePreferences() {
        viewModelScope.launch {
            prefsAndExtensions.observePreferences().collect { prefs ->
                _state.update { st ->
                    if (!initialPrefsLoaded) {
                        initialPrefsLoaded = true
                        st.copy(
                            preferences = prefs,
                            selectedModelId = prefs.selectedModelId.ifBlank { "auto" },
                            thinkingEnabled = prefs.thinkingEnabled,
                            toolsEnabled = prefs.toolsEnabled,
                        )
                    } else {
                        st.copy(preferences = prefs)
                    }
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

    private fun observeCachedConversations() {
        viewModelScope.launch {
            conversationCatalog.observeCached().collect { cached ->
                if (_state.value.conversationSearch.isBlank()) {
                    _state.update { it.copy(conversations = cached) }
                }
            }
        }
    }

    private fun initializeSessionData() {
        viewModelScope.launch {
            try {
                val prefs = prefsAndExtensions.observePreferences().first()
                val cachedUser = profileSecurity.readCachedUserProfile()
                _state.update {
                    it.copy(
                        preferences = prefs,
                        selectedModelId = prefs.selectedModelId.ifBlank { "auto" },
                        thinkingEnabled = prefs.thinkingEnabled,
                        toolsEnabled = prefs.toolsEnabled,
                        currentUser = cachedUser ?: it.currentUser,
                        showTutorialDialog = cachedUser != null && !prefs.tutorialCompleted,
                        tutorialInitialStep = 0,
                    )
                }

                val restoredConvId = savedStateHandle.get<String>(KEY_ACTIVE_CONV_ID)?.takeIf { it.isNotBlank() }
                if (restoredConvId != null && _state.value.activeConversation == null) {
                    selectConversation(restoredConvId)
                }

                var isOffline = false
                val liveUser = try {
                    profileSecurity.fetchMe()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Exception) {
                    isOffline = true
                    null
                }

                val resolvedUser = when {
                    liveUser != null -> liveUser
                    !isOffline -> {
                        // Server explicitly returned 401 -> try silent credential re-login if remembered.
                        val reAuthed = profileSecurity.trySilentReLogin()
                        if (reAuthed == null) {
                            _effects.send(WorkspaceUiEffect.NavigateToAuth)
                            return@launch
                        }
                        reAuthed
                    }
                    else -> {
                        if (cachedUser == null && !profileSecurity.hasSavedSession()) {
                            _effects.send(WorkspaceUiEffect.NavigateToAuth)
                            return@launch
                        }
                        _effects.trySend(WorkspaceUiEffect.ShowSnackbar("Offline mode — showing saved chats"))
                        cachedUser
                    }
                }

                if (resolvedUser != null) {
                    _state.update {
                        it.copy(
                            currentUser = resolvedUser,
                            showTutorialDialog = !prefs.tutorialCompleted,
                            tutorialInitialStep = 0,
                        )
                    }
                }

                if (!isOffline) {
                    runCatching { refreshModels() }
                    val synced = runCatching { conversationCatalog.syncList() }.getOrNull()
                    if (synced != null) {
                        _state.update { it.copy(conversations = synced) }
                        if (restoredConvId != null && _state.value.activeConversation == null && synced.any { it.id == restoredConvId }) {
                            selectConversation(restoredConvId)
                        }
                    }
                    runCatching { refreshMemories() }
                    runCatching { refreshFiles() }
                    startPeriodicModelPing()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                if (_state.value.conversations.isEmpty()) {
                    _state.update { it.copy(errorPopupMessage = err.message ?: "Failed to load workspace") }
                } else {
                    _effects.trySend(WorkspaceUiEffect.ShowSnackbar(err.message ?: "Offline mode — showing saved chats"))
                }
            }
        }
    }

    private fun toggleThinking() {
        val next = !_state.value.thinkingEnabled
        _state.update { it.copy(thinkingEnabled = next) }
        viewModelScope.launch {
            runCatching {
                prefsAndExtensions.updatePreferences { it.copy(thinkingEnabled = next) }
            }
        }
    }

    private fun toggleToolsSafely() {
        val selected = _state.value.selectedModelId
        val activeObj = if (selected == "auto") null else _state.value.models.firstOrNull { it.modelId == selected }
        if (activeObj != null && !activeObj.supportsToolCalling) {
            _state.update { it.copy(toolsEnabled = false) }
            _effects.trySend(WorkspaceUiEffect.ShowSnackbar("${activeObj.displayName} does not support tool calling."))
            return
        }
        val nextTools = !_state.value.toolsEnabled
        _state.update { it.copy(toolsEnabled = nextTools) }
        viewModelScope.launch {
            runCatching {
                prefsAndExtensions.updatePreferences { it.copy(toolsEnabled = nextTools, agentModeEnabled = nextTools) }
            }
        }
    }

    private fun selectConversationBranch(branchMessageId: String) {
        val convId = _state.value.activeConversation?.id ?: return
        if (_state.value.isStreaming) return
        viewModelScope.launch {
            runCatching {
                conversationCatalog.selectBranch(convId, branchMessageId)
            }.onSuccess { (conv, msgs) ->
                _state.update { it.copy(activeConversation = conv, messages = msgs) }
            }.onFailure { err ->
                _effects.trySend(WorkspaceUiEffect.ShowSnackbar(err.message ?: "Failed to switch prompt branch"))
            }
        }
    }

    private fun submitEditedMessage(origMessageId: String) {
        val current = _state.value
        val newText = current.editingDraftText.trim()
        if (newText.isBlank() || current.activeRequestId != null || current.isStreaming) return
        _state.update { it.copy(editingMessageId = null, editingDraftText = "") }
        executeOutboundTurn(
            contentText = newText,
            attachments = emptyList(),
            clearComposerOnLaunch = false,
            editMessageId = origMessageId,
            onFailure = null,
        )
    }

    private fun selectPersonalityMidConversation(personalityId: String) {
        viewModelScope.launch {
            personalityManager.selectActive(personalityId)
            val chosen = _state.value.personalityConfig.personalities.firstOrNull { it.id == personalityId }?.name
            _state.update { it.copy(showPersonalitySheet = false) }
            if (chosen != null) {
                _effects.send(WorkspaceUiEffect.ShowSnackbar("Personality switched to $chosen"))
            }
        }
    }

    private fun refreshConversations(query: String? = _state.value.conversationSearch) {
        viewModelScope.launch {
            try {
                val items = conversationCatalog.syncList(query)
                _state.update { it.copy(conversations = items) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
            }
        }
    }

    private fun selectConversation(conversationId: String) {
        if (_state.value.activeRequestId != null) {
            // Stop active request cleanly before switching thread context
            stopStreaming()
        }
        messageObserverJob?.cancel()
        messageObserverJob = viewModelScope.launch {
            conversationCatalog.observeMessages(conversationId).collect { cachedMsgs ->
                if (_state.value.activeRequestId == null && !_state.value.isStreaming && cachedMsgs.isNotEmpty()) {
                    val enriched = cachedMsgs.map { m ->
                        val savedTiming = timingsByMessageId[m.id]
                        if (savedTiming != null && m.timing == null) m.copy(timing = savedTiming) else m
                    }
                    _state.update { it.copy(messages = enriched) }
                }
            }
        }

        viewModelScope.launch {
            _state.update { it.copy(isLoadingMessages = true, errorPopupMessage = null) }
            try {
                val (conv, msgs) = conversationCatalog.loadMessages(conversationId)
                _state.update {
                    it.copy(
                        activeConversation = conv,
                        messages = msgs,
                        isLoadingMessages = false,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update {
                    it.copy(
                        isLoadingMessages = false,
                        errorPopupMessage = err.message ?: "Unable to load conversation",
                    )
                }
            }
        }
    }

    private fun createNewConversation() {
        if (_state.value.activeRequestId != null) {
            stopStreaming()
        }
        viewModelScope.launch {
            try {
                val persistedModel = _state.value.selectedModelId.ifBlank { "auto" }
                val created = conversationCatalog.create(selectedModel = persistedModel)
                _state.update {
                    it.copy(
                        activeConversation = created,
                        messages = emptyList(),
                        errorPopupMessage = null,
                        pendingApproval = null,
                        requestLifecycle = RequestLifecycleState.IDLE,
                    )
                }
                refreshConversations()
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update { it.copy(errorPopupMessage = err.message ?: "Failed to create chat") }
            }
        }
    }

    private fun confirmDeleteConversation(conversation: Conversation) {
        _state.update {
            it.copy(
                pendingConfirmation = DestructiveConfirmationRequest(
                    title = "Delete conversation?",
                    explanation = "Delete \"${conversation.title}\" and all messages in this thread from the server and local cache.",
                    reversibleNote = "This action is permanent and cannot be undone.",
                    confirmLabel = "Delete Chat",
                    onConfirm = { deleteConversation(conversation.id) },
                )
            )
        }
    }

    private fun deleteConversation(conversationId: String) {
        viewModelScope.launch {
            try {
                val wasActive = _state.value.activeConversation?.id == conversationId
                if (wasActive && _state.value.activeRequestId != null) {
                    stopStreaming()
                }
                conversationCatalog.delete(conversationId)
                val updated = _state.value.conversations.filterNot { it.id == conversationId }
                val nextActive = if (wasActive) updated.firstOrNull() else _state.value.activeConversation
                _state.update { it.copy(conversations = updated, activeConversation = nextActive) }
                if (wasActive && nextActive != null) {
                    selectConversation(nextActive.id)
                } else if (wasActive) {
                    _state.update { it.copy(messages = emptyList()) }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update { it.copy(errorPopupMessage = err.message ?: "Failed to delete conversation") }
            }
        }
    }

    private fun uploadImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(isUploadingImage = true, errorPopupMessage = null) }
            try {
                val uploaded = uris.take(4 - _state.value.pendingImages.size).map { uri ->
                    uploadAttachment(uri)
                }
                _state.update { st ->
                    st.copy(
                        pendingImages = (st.pendingImages + uploaded).take(4),
                        isUploadingImage = false,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update {
                    it.copy(
                        isUploadingImage = false,
                        errorPopupMessage = err.message ?: "Image upload failed",
                    )
                }
            }
        }
    }

    private fun sendMessage() {
        val current = _state.value
        if (current.activeRequestId != null || current.isStreaming) {
            _effects.trySend(WorkspaceUiEffect.ShowSnackbar("Finish or stop the current request first."))
            return
        }
        val combinedText = current.promptText.trim()
        if (combinedText.isBlank() && current.pendingImages.isEmpty()) return

        executeOutboundTurn(
            contentText = combinedText,
            attachments = current.pendingImages,
            clearComposerOnLaunch = true,
            onFailure = null,
        )
    }

    private fun sendStructuredPrompt(prompt: String, onError: () -> Unit) {
        val current = _state.value
        if (current.activeRequestId != null || current.isStreaming || prompt.isBlank()) {
            onError()
            return
        }
        executeOutboundTurn(
            contentText = prompt,
            attachments = emptyList(),
            clearComposerOnLaunch = false,
            onFailure = onError,
        )
    }

    private fun executeOutboundTurn(
        contentText: String,
        attachments: List<com.agenticos.app.domain.model.AttachmentItem>,
        clearComposerOnLaunch: Boolean,
        editMessageId: String? = null,
        onFailure: (() -> Unit)?,
    ) {
        val requestId = UUID.randomUUID().toString()
        val stateSnap = _state.value
        val manualModel = if (stateSnap.selectedModelId == "auto") null else stateSnap.models.firstOrNull { it.modelId == stateSnap.selectedModelId }
        val modelSupportsTools = manualModel?.supportsToolCalling ?: true
        val useTools = stateSnap.toolsEnabled && modelSupportsTools
        val useThinking = stateSnap.thinkingEnabled
        val capturedMode = if (useTools && attachments.isEmpty() && editMessageId == null && PromptTreeParser.isAutonomousTaskPrompt(contentText)) {
            "agent"
        } else {
            "chat"
        }
        val capturedModel = stateSnap.selectedModelId.ifBlank { "auto" }

        // Claim request slot synchronously before any suspend call to prevent duplicate requests.
        _state.update {
            it.copy(
                activeRequestId = requestId,
                activeRequestMode = capturedMode,
                requestLifecycle = RequestLifecycleState.PREPARING,
                isStreaming = true,
                activeToolName = null,
                errorPopupMessage = null,
                lastRetryMessageId = null,
            )
        }

        viewModelScope.launch {
            activeCancelJob?.join()
            try {
                val conv = _state.value.activeConversation ?: run {
                    val created = conversationCatalog.create(selectedModel = capturedModel)
                    _state.update { it.copy(activeConversation = created) }
                    created
                }
                val promptLayers = PromptComposer.buildRequestLayers(personalityManager.currentConfig())
                val userMsgId = "local-u-${UUID.randomUUID()}"
                val asstMsgId = "local-a-${UUID.randomUUID()}"

                val parsedTree = PromptTreeParser.parse(contentText)
                val optimisticUser = ChatMessage(
                    id = userMsgId,
                    role = "user",
                    contentText = contentText,
                    modelId = null,
                    status = "completed",
                    thinkingText = "",
                    errorDetail = null,
                    attachments = attachments,
                    promptTree = parsedTree,
                )
                val optimisticAssistant = ChatMessage(
                    id = asstMsgId,
                    role = "assistant",
                    contentText = "",
                    modelId = if (capturedModel == "auto") null else capturedModel,
                    status = "streaming",
                    thinkingText = "",
                    errorDetail = null,
                    requestMode = capturedMode,
                    promptTree = parsedTree,
                )

                _state.update { st ->
                    val prefixMsgs = if (editMessageId != null) {
                        val editIdx = st.messages.indexOfFirst { it.id == editMessageId }
                        if (editIdx >= 0) st.messages.take(editIdx) else st.messages
                    } else {
                        st.messages
                    }
                    st.copy(
                        requestLifecycle = RequestLifecycleState.PREPARING,
                        messages = prefixMsgs + optimisticUser + optimisticAssistant,
                        promptText = if (clearComposerOnLaunch) "" else st.promptText,
                        pendingImages = if (clearComposerOnLaunch) emptyList() else st.pendingImages,
                    )
                }

                val flow = if (capturedMode == "agent") {
                    streamTurn.streamAgent(
                        conversationId = conv.id,
                        goal = contentText,
                        selectedModel = capturedModel,
                        promptLayers = promptLayers,
                        enableTools = useTools,
                        enableThinking = useThinking,
                    )
                } else {
                    streamTurn.streamChat(
                        conversationId = conv.id,
                        content = contentText,
                        attachmentIds = attachments.map { it.id },
                        selectedModel = capturedModel,
                        replaceAssistantId = null,
                        promptLayers = promptLayers,
                        editMessageId = editMessageId,
                        enableTools = useTools,
                        enableThinking = useThinking,
                    )
                }
                collectSseTurn(requestId, capturedMode, conv.id, asstMsgId, flow, onFailure)
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                if (_state.value.activeRequestId == requestId) {
                    _state.update {
                        it.copy(
                            activeRequestId = null,
                            activeRequestMode = null,
                            requestLifecycle = RequestLifecycleState.FAILED,
                            isStreaming = false,
                            errorPopupMessage = err.message ?: "Failed to start request",
                        )
                    }
                }
                onFailure?.invoke()
            }
        }
    }

    private fun resendLastOrTarget(assistantMessageId: String?) {
        val current = _state.value
        if (current.activeRequestId != null || current.isStreaming) return
        val convId = current.activeConversation?.id ?: return
        val targetMsg = if (assistantMessageId != null) {
            current.messages.firstOrNull { it.id == assistantMessageId }
        } else {
            current.messages.lastOrNull { it.role == "assistant" }
        } ?: return

        val targetIdx = current.messages.indexOfFirst { it.id == targetMsg.id }
        val precedingUserText = current.messages.take(targetIdx.coerceAtLeast(0))
            .lastOrNull { it.role == "user" }?.contentText.orEmpty()

        val requestId = UUID.randomUUID().toString()
        val capturedMode = if (current.toolsEnabled && targetMsg.id.startsWith("local-")) "agent" else "chat"
        val capturedModel = current.selectedModelId.ifBlank { "auto" }

        _state.update { st ->
            st.copy(
                activeRequestId = requestId,
                activeRequestMode = capturedMode,
                requestLifecycle = RequestLifecycleState.PREPARING,
                messages = st.messages.map { m ->
                    if (m.id == targetMsg.id) {
                        m.copy(contentText = "", thinkingText = "", errorDetail = null, status = "streaming", timing = null)
                    } else {
                        m
                    }
                },
                isStreaming = true,
                errorPopupMessage = null,
                unavailableModelPrompt = null,
            )
        }

        viewModelScope.launch {
            activeCancelJob?.join()
            val promptLayers = PromptComposer.buildRequestLayers(personalityManager.currentConfig())
            val isServerId = !targetMsg.id.startsWith("local-")
            val flow = if (capturedMode == "agent" && !isServerId) {
                streamTurn.streamAgent(
                    conversationId = convId,
                    goal = precedingUserText,
                    selectedModel = capturedModel,
                    promptLayers = promptLayers,
                    enableTools = current.toolsEnabled,
                    enableThinking = current.thinkingEnabled,
                )
            } else {
                streamTurn.streamChat(
                    conversationId = convId,
                    content = precedingUserText,
                    attachmentIds = emptyList(),
                    selectedModel = capturedModel,
                    replaceAssistantId = if (isServerId) targetMsg.id else null,
                    promptLayers = promptLayers,
                    enableTools = current.toolsEnabled,
                    enableThinking = current.thinkingEnabled,
                )
            }
            collectSseTurn(requestId, capturedMode, convId, targetMsg.id, flow, null)
        }
    }

    private fun resolveTier3Approval(approve: Boolean) {
        val approval = _state.value.pendingApproval ?: return
        val convId = _state.value.activeConversation?.id ?: return
        val targetAsstId = _state.value.messages.lastOrNull { it.role == "assistant" }?.id ?: return
        val requestId = UUID.randomUUID().toString()

        _state.update {
            it.copy(
                activeRequestId = requestId,
                activeRequestMode = "agent",
                requestLifecycle = RequestLifecycleState.PREPARING,
                pendingApproval = null,
                isStreaming = true,
                errorPopupMessage = null,
            )
        }
        val flow = streamTurn.resolveApproval(
            taskId = approval.taskId,
            approvalId = approval.approvalId,
            approvalToken = approval.approvalToken,
            approve = approve,
        )
        viewModelScope.launch {
            activeCancelJob?.join()
            collectSseTurn(requestId, "agent", convId, targetAsstId, flow, null)
        }
    }

    private fun collectSseTurn(
        requestId: String,
        capturedMode: String,
        conversationId: String,
        targetAssistantId: String,
        flow: kotlinx.coroutines.flow.Flow<SseStreamEvent>,
        onFailure: (() -> Unit)?,
    ) {
        streamJob?.cancel()
        val clientStartMs = SystemClock.elapsedRealtime()
        streamJob = viewModelScope.launch {
            backgroundTurn.acquire("Finishing response in background…")
            try {
                flow.collect { ev ->
                    if (_state.value.activeRequestId != requestId) return@collect
                    when (ev) {
                        is SseStreamEvent.UserSaved -> _state.update { st ->
                            st.copy(
                                messages = st.messages.map { m ->
                                    if (m.id == targetAssistantId) {
                                        m.copy(
                                            recalledMemories = ev.recalled,
                                            promptTree = ev.promptTree ?: m.promptTree,
                                        )
                                    } else {
                                        m
                                    }
                                },
                            )
                        }
                        is SseStreamEvent.Meta -> _state.update { st ->
                            st.copy(
                                requestLifecycle = if (st.requestLifecycle == RequestLifecycleState.RESPONDING) {
                                    RequestLifecycleState.RESPONDING
                                } else {
                                    RequestLifecycleState.PREPARING
                                },
                                messages = st.messages.map { m ->
                                    if (m.id == targetAssistantId) m.copy(modelId = ev.modelId ?: m.modelId) else m
                                },
                            )
                        }
                        is SseStreamEvent.ThinkingDelta -> _state.update { st ->
                            val hasContent = st.messages.firstOrNull { it.id == targetAssistantId }?.contentText?.isNotBlank() == true
                            st.copy(
                                requestLifecycle = if (hasContent) RequestLifecycleState.RESPONDING else RequestLifecycleState.THINKING,
                                messages = st.messages.map { m ->
                                    if (m.id == targetAssistantId) m.copy(thinkingText = m.thinkingText + ev.text) else m
                                },
                            )
                        }
                        is SseStreamEvent.TokenDelta -> _state.update { st ->
                            st.copy(
                                requestLifecycle = RequestLifecycleState.RESPONDING,
                                activeToolName = null,
                                messages = st.messages.map { m ->
                                    if (m.id == targetAssistantId) m.copy(contentText = m.contentText + ev.text) else m
                                },
                            )
                        }
                        is SseStreamEvent.ToolStarted -> _state.update {
                            it.copy(requestLifecycle = RequestLifecycleState.TOOL_EXECUTION, activeToolName = ev.toolName)
                        }
                        is SseStreamEvent.ToolFinished -> _state.update { st ->
                            val hasContent = st.messages.firstOrNull { it.id == targetAssistantId }?.contentText?.isNotBlank() == true
                            st.copy(
                                requestLifecycle = if (hasContent) RequestLifecycleState.RESPONDING else RequestLifecycleState.PREPARING,
                                activeToolName = null,
                                messages = st.messages.map { m ->
                                    if (m.id == targetAssistantId) m.copy(toolRuns = m.toolRuns + ev.run) else m
                                },
                            )
                        }
                        is SseStreamEvent.TaskProgress -> _state.update { st ->
                            if (st.activeRequestId == requestId) {
                                st.copy(
                                    requestLifecycle = if (st.activeToolName != null) {
                                        RequestLifecycleState.TOOL_EXECUTION
                                    } else {
                                        RequestLifecycleState.PREPARING
                                    },
                                )
                            } else {
                                st
                            }
                        }
                        is SseStreamEvent.ArtifactCreated -> _state.update { st ->
                            st.copy(
                                messages = st.messages.map { m ->
                                    if (m.id == targetAssistantId) {
                                        val nextArts = (m.artifacts + ev.file).distinctBy { it.downloadUrl }
                                        m.copy(artifacts = nextArts)
                                    } else {
                                        m
                                    }
                                },
                            )
                        }
                        is SseStreamEvent.ReferencesUpdated -> _state.update { st ->
                            st.copy(
                                messages = st.messages.map { m ->
                                    if (m.id == targetAssistantId) m.copy(references = ev.items) else m
                                },
                            )
                        }
                        is SseStreamEvent.ApprovalRequired -> _state.update {
                            it.copy(
                                activeRequestId = null,
                                activeRequestMode = null,
                                requestLifecycle = RequestLifecycleState.IDLE,
                                isStreaming = false,
                                activeToolName = null,
                                pendingApproval = ev.approval,
                                messages = it.messages.map { m ->
                                    if (m.id == targetAssistantId) m.copy(status = "waiting_approval") else m
                                },
                            )
                        }
                        is SseStreamEvent.StreamError -> {
                            val measuredTotal = (SystemClock.elapsedRealtime() - clientStartMs).toInt().coerceAtLeast(1)
                            val isKeyIssue = ev.code in setOf("MISSING_NVIDIA_API_KEY", "INVALID_USER_API_KEY")
                            val isModelIssue = ev.code in setOf(
                                "MODEL_NOT_FOUND",
                                "MODEL_DISABLED",
                                "MODEL_CIRCUIT_OPEN",
                                "MODEL_MISSING_VISION",
                                "MODEL_MISSING_TOOLS",
                            )
                            val unavailableDialog = if (isModelIssue && !ev.requestedModel.isNullOrBlank()) {
                                UnavailableModelDialogState(
                                    requestedModelId = ev.requestedModel,
                                    reasonMessage = ev.message,
                                    alternatives = ev.alternatives,
                                    retryMessageId = targetAssistantId,
                                )
                            } else {
                                null
                            }
                            _state.update {
                                it.copy(
                                    activeRequestId = null,
                                    activeRequestMode = null,
                                    requestLifecycle = RequestLifecycleState.FAILED,
                                    isStreaming = false,
                                    activeToolName = null,
                                    errorPopupMessage = if (unavailableDialog == null && !isKeyIssue) ev.message else null,
                                    unavailableModelPrompt = unavailableDialog,
                                    showTutorialDialog = if (isKeyIssue) true else it.showTutorialDialog,
                                    tutorialInitialStep = if (isKeyIssue) 6 else it.tutorialInitialStep,
                                    onboardingApiKeyError = if (isKeyIssue) ev.message else it.onboardingApiKeyError,
                                    lastRetryMessageId = targetAssistantId,
                                    messages = it.messages.map { m ->
                                        if (m.id == targetAssistantId) {
                                            m.copy(
                                                status = "failed",
                                                errorDetail = ev.message,
                                                timing = ResponseTiming(clientTotalMs = measuredTotal),
                                            )
                                        } else {
                                            m
                                        }
                                    },
                                )
                            }
                            onFailure?.invoke()
                        }
                        is SseStreamEvent.Completed -> {
                            val clientElapsed = (SystemClock.elapsedRealtime() - clientStartMs).toInt().coerceAtLeast(1)
                            val resolvedTiming = (ev.timing ?: ResponseTiming()).copy(
                                clientTotalMs = clientElapsed,
                                totalMs = ev.timing?.totalMs ?: clientElapsed,
                            )
                            ev.messageId?.let { timingsByMessageId[it] = resolvedTiming }
                            timingsByMessageId[targetAssistantId] = resolvedTiming
                            _state.update {
                                it.copy(
                                    activeRequestId = null,
                                    activeRequestMode = null,
                                    requestLifecycle = RequestLifecycleState.COMPLETED,
                                    isStreaming = false,
                                    activeToolName = null,
                                    messages = it.messages.map { m ->
                                        if (m.id == targetAssistantId) {
                                            m.copy(
                                                status = "completed",
                                                modelId = ev.modelId ?: m.modelId,
                                                timing = resolvedTiming,
                                                requestMode = capturedMode,
                                            )
                                        } else {
                                            m
                                        }
                                    },
                                )
                            }
                            refreshConversations()
                            refreshFiles()
                            val completedText = _state.value.messages.firstOrNull { it.id == targetAssistantId }?.contentText.orEmpty()
                            val voicePrefs = _state.value.voicePrefs
                            val activePersonaId = _state.value.personalityConfig.activePersonalityId
                            val personaDisplayName = _state.value.personalityConfig.personalities
                                .firstOrNull { it.id == activePersonaId }
                                ?.name
                                ?.substringBefore(" (")
                                ?: "Buddy"
                            if (!notificationCoordinator.isAppInForeground.value ||
                                _state.value.activeConversation?.id != conversationId
                            ) {
                                val titleLabel = if (capturedMode == "agent") {
                                    "$personaDisplayName · Research ready"
                                } else {
                                    "$personaDisplayName · Response ready"
                                }
                                notificationCoordinator.notifyResponseReady(
                                    conversationId = conversationId,
                                    title = titleLabel,
                                    preview = completedText,
                                )
                            }
                            if (voicePrefs.autoSpeakReplies && completedText.isNotBlank()) {
                                voiceAssistant.speak(targetAssistantId, completedText, voicePrefs, activePersonaId)
                            }
                            runCatching { conversationCatalog.loadMessages(conversationId) }.onSuccess { (conv, synced) ->
                                // Guard against racing with a newly launched request on the same conversation.
                                if (_state.value.activeRequestId == null) {
                                    _state.update { st ->
                                        val artMap = st.messages.lastOrNull { it.role == "assistant" }?.artifacts.orEmpty()
                                        val merged = synced.mapIndexed { idx, msg ->
                                            val persistedTiming = timingsByMessageId[msg.id]
                                                ?: if (idx == synced.lastIndex && msg.role == "assistant") resolvedTiming else null
                                            if (idx == synced.lastIndex && msg.role == "assistant") {
                                                timingsByMessageId[msg.id] = resolvedTiming
                                                msg.copy(
                                                    artifacts = artMap.ifEmpty { msg.artifacts },
                                                    timing = persistedTiming,
                                                    requestMode = capturedMode,
                                                )
                                            } else if (persistedTiming != null) {
                                                msg.copy(timing = persistedTiming)
                                            } else {
                                                msg
                                            }
                                        }
                                        st.copy(activeConversation = conv, messages = merged)
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                if (_state.value.activeRequestId == requestId) {
                    _state.update {
                        it.copy(
                            activeRequestId = null,
                            activeRequestMode = null,
                            requestLifecycle = RequestLifecycleState.FAILED,
                            isStreaming = false,
                            activeToolName = null,
                            errorPopupMessage = err.message ?: "Stream error",
                            lastRetryMessageId = targetAssistantId,
                            messages = it.messages.map { m ->
                                if (m.id == targetAssistantId && m.status == "streaming") {
                                    m.copy(status = "failed", errorDetail = err.message)
                                } else {
                                    m
                                }
                            },
                        )
                    }
                    onFailure?.invoke()
                }
            } finally {
                backgroundTurn.release()
                // Guarantee loading state NEVER remains stuck on the finished/closed request
                if (_state.value.activeRequestId == requestId) {
                    _state.update { st ->
                        st.copy(
                            activeRequestId = null,
                            activeRequestMode = null,
                            requestLifecycle = if (st.requestLifecycle.isActive()) {
                                RequestLifecycleState.COMPLETED
                            } else {
                                st.requestLifecycle
                            },
                            isStreaming = false,
                            activeToolName = null,
                            messages = st.messages.map { m ->
                                if (m.id == targetAssistantId && m.status == "streaming") {
                                    m.copy(status = if (m.contentText.isNotBlank()) "partial_interrupted" else "failed")
                                } else {
                                    m
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    private fun stopStreaming() {
        val convId = _state.value.activeConversation?.id
        streamJob?.cancel()
        streamJob = null
        if (!convId.isNullOrBlank()) {
            val previousCancel = activeCancelJob
            activeCancelJob = viewModelScope.launch {
                previousCancel?.cancel()
                runCatching { streamTurn.cancelTurn(convId) }
            }
        }
        _state.update { st ->
            val lastAsst = st.messages.lastOrNull { it.role == "assistant" }?.id
            st.copy(
                activeRequestId = null,
                activeRequestMode = null,
                requestLifecycle = RequestLifecycleState.CANCELLED,
                isStreaming = false,
                activeToolName = null,
                lastRetryMessageId = lastAsst,
                messages = st.messages.map { m ->
                    if (m.status == "streaming") {
                        m.copy(status = if (m.contentText.isNotBlank()) "partial_interrupted" else "cancelled")
                    } else {
                        m
                    }
                },
            )
        }
    }

    private fun switchUnavailableModelAndRetry(targetModelId: String) {
        val retryMsgId = _state.value.unavailableModelPrompt?.retryMessageId
        _state.update { it.copy(unavailableModelPrompt = null) }
        selectModel(targetModelId)
        if (retryMsgId != null) {
            resendLastOrTarget(retryMsgId)
        }
    }

    private fun refreshModels() {
        viewModelScope.launch {
            _state.update { it.copy(isLoadingModels = true, modelsError = null) }
            try {
                val ranked = modelRouter.fetchRankedModels()
                _state.update { it.copy(models = ranked, isLoadingModels = false, modelsError = null) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update {
                    it.copy(
                        isLoadingModels = false,
                        modelsError = err.message ?: "Unable to fetch configured models",
                    )
                }
            }
        }
    }

    private fun selectModel(modelId: String) {
        viewModelScope.launch {
            val cleanId = modelId.ifBlank { "auto" }
            val pickedObj = if (cleanId == "auto") null else _state.value.models.firstOrNull { it.modelId == cleanId }
            val forceNoTools = pickedObj != null && !pickedObj.supportsToolCalling
            val hadToolsEnabled = _state.value.toolsEnabled
            val nextToolsEnabled = if (forceNoTools) false else hadToolsEnabled

            _state.update {
                it.copy(
                    selectedModelId = cleanId,
                    toolsEnabled = nextToolsEnabled,
                    showModelSheet = false,
                )
            }
            runCatching {
                prefsAndExtensions.updatePreferences {
                    it.copy(selectedModelId = cleanId)
                }
            }
            if (forceNoTools && hadToolsEnabled) {
                _effects.send(WorkspaceUiEffect.ShowSnackbar("Selected model does not support tool calling — Tools paused for this model."))
            }
            val convId = _state.value.activeConversation?.id ?: return@launch
            try {
                val updated = conversationCatalog.updateModel(convId, cleanId, resetPin = true)
                _state.update { it.copy(activeConversation = updated) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update { it.copy(errorPopupMessage = err.message ?: "Model update failed") }
            }
        }
    }

    private fun pingNextModel() {
        viewModelScope.launch {
            _state.update { it.copy(isProbingModel = true, probeStatus = "") }
            try {
                val res = modelRouter.probeNext()
                val label = if (res.modelId.isNotBlank()) {
                    val lat = res.latencyMs?.let { "${it} ms" } ?: "-"
                    "${res.modelId.substringAfterLast("/")}: $lat (${res.status})"
                } else {
                    res.message.ifBlank { "No probeable model available (${res.status})" }
                }
                _state.update {
                    it.copy(
                        isProbingModel = false,
                        probeStatus = label,
                    )
                }
                refreshModels()
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update { it.copy(isProbingModel = false, probeStatus = err.message ?: "Probe failed") }
            }
        }
    }

    private fun probeAllModels() {
        viewModelScope.launch {
            _state.update { it.copy(isProbingModel = true, probeStatus = "Pinging verified models…") }
            try {
                val count = modelRouter.probeAll()
                refreshModels()
                _state.update {
                    it.copy(
                        isProbingModel = false,
                        probeStatus = "Updated $count models (lowest ping first)",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update { it.copy(isProbingModel = false, probeStatus = err.message ?: "Sweep failed") }
            }
        }
    }

    private fun startPeriodicModelPing() {
        if (periodicPingJob?.isActive == true) return
        periodicPingJob = viewModelScope.launch {
            while (isActive) {
                delay(180_000L)
                val st = _state.value
                if (!st.isStreaming && st.currentUser?.hasApiKey == true) {
                    runCatching {
                        modelRouter.probeNext()
                        refreshModels()
                    }
                }
            }
        }
    }

    private fun refreshMemories() {
        viewModelScope.launch {
            try {
                val list = memoryVault.search(_state.value.memorySearch, _state.value.memoryCategoryFilter)
                _state.update { it.copy(memories = list) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
            }
        }
    }

    private fun saveMemory(event: WorkspaceUiEvent.SaveMemory) {
        viewModelScope.launch {
            try {
                memoryVault.save(event.category, event.key, event.valueText, event.pinned)
                refreshMemories()
                _effects.send(WorkspaceUiEffect.ShowSnackbar("Memory saved"))
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update { it.copy(errorPopupMessage = err.message ?: "Failed to save memory") }
            }
        }
    }

    private fun toggleMemoryPin(memoryId: String, pinned: Boolean) {
        viewModelScope.launch {
            try {
                memoryVault.togglePin(memoryId, pinned)
                refreshMemories()
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update { it.copy(errorPopupMessage = err.message ?: "Failed to update pin") }
            }
        }
    }

    private fun confirmDeleteMemory(memory: MemoryEntry) {
        _state.update {
            it.copy(
                pendingConfirmation = DestructiveConfirmationRequest(
                    title = "Delete saved memory?",
                    explanation = "Remove memory \"${memory.memKey}\" (${memory.category}) permanently from Persistent Memory.",
                    reversibleNote = "This memory will no longer be recalled in chats and cannot be undone.",
                    confirmLabel = "Delete Memory",
                    onConfirm = { deleteMemory(memory.id) },
                )
            )
        }
    }

    private fun deleteMemory(memoryId: String) {
        viewModelScope.launch {
            try {
                memoryVault.delete(memoryId)
                refreshMemories()
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update { it.copy(errorPopupMessage = err.message ?: "Failed to delete memory") }
            }
        }
    }

    private fun refreshFiles() {
        viewModelScope.launch {
            try {
                val (deliverables, wsFiles) = filesVault.loadAllFiles()
                _state.update { it.copy(deliverables = deliverables, workspaceFiles = wsFiles) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
            }
        }
    }

    private fun downloadFile(file: DeliverableFile, action: String) {
        viewModelScope.launch {
            _state.update { it.copy(isDownloadingFile = true) }
            try {
                when (action) {
                    "save" -> {
                        filesVault.saveToDownloads(file)
                        _effects.send(WorkspaceUiEffect.ShowSnackbar("Saved ${file.filename} to Downloads/AgenticOS"))
                    }
                    "open" -> {
                        val temp = filesVault.fetchTempShareFile(file)
                        _effects.send(WorkspaceUiEffect.OpenLocalFile(temp, file.mimeType))
                    }
                    "share" -> {
                        val temp = filesVault.fetchTempShareFile(file)
                        _effects.send(WorkspaceUiEffect.ShareLocalFile(temp, file.mimeType))
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update { it.copy(errorPopupMessage = err.message ?: "Download failed") }
            } finally {
                _state.update { it.copy(isDownloadingFile = false) }
            }
        }
    }

    private fun saveOnboardingApiKey(rawKey: String) {
        viewModelScope.launch {
            _state.update { it.copy(isSavingOnboardingApiKey = true, onboardingApiKeyError = null) }
            try {
                val updatedUser = profileSecurity.saveNvidiaApiKey(rawKey, validateKey = true)
                prefsAndExtensions.updatePreferences { it.copy(tutorialCompleted = true) }
                _state.update {
                    it.copy(
                        currentUser = updatedUser,
                        isSavingOnboardingApiKey = false,
                        onboardingApiKeyError = null,
                        showTutorialDialog = false,
                    )
                }
                _effects.send(WorkspaceUiEffect.ShowSnackbar("NVIDIA NIM API key verified & saved under your isolated profile"))
                delay(4000L)
                refreshModels()
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update {
                    it.copy(
                        isSavingOnboardingApiKey = false,
                        onboardingApiKeyError = err.message ?: "Failed to verify NVIDIA NIM API key",
                    )
                }
            }
        }
    }

    private fun completeTutorial() {
        _state.update { it.copy(showTutorialDialog = false, onboardingApiKeyError = null) }
        viewModelScope.launch {
            runCatching {
                prefsAndExtensions.updatePreferences { it.copy(tutorialCompleted = true) }
            }
        }
    }

    private fun cycleTheme() {
        viewModelScope.launch {
            val current = _state.value.preferences?.themeMode ?: ThemeMode.DARK
            val next = if (current == ThemeMode.LIGHT) ThemeMode.DARK else ThemeMode.LIGHT
            prefsAndExtensions.updatePreferences { it.copy(themeMode = next) }
        }
    }

    private fun appendTranscriptToPrompt(transcript: String) {
        val clean = transcript.trim()
        if (clean.isEmpty()) return
        _state.update { st ->
            val separator = if (st.promptText.isBlank()) "" else " "
            st.copy(promptText = st.promptText.trimEnd() + separator + clean)
        }
    }

    private fun startVoiceListening() {
        val personaWords = _state.value.personalityConfig.personalities
            .flatMap { it.name.split(Regex("[^A-Za-z]+")) }
            .filter { it.length >= 3 }
        voiceAssistant.startListening(_state.value.voicePrefs, personaWords, ::appendTranscriptToPrompt)
    }

    private fun stopVoiceListening() {
        voiceAssistant.stopListening(::appendTranscriptToPrompt)
    }

    private fun syncActiveConversationOnResume() {
        val st = _state.value
        val convId = st.activeConversation?.id ?: return
        val needsSync = st.isStreaming ||
            st.lastRetryMessageId != null ||
            st.messages.any { it.status == "streaming" || it.status == "failed" }
        if (!needsSync) return
        viewModelScope.launch {
            runCatching { conversationCatalog.loadMessages(convId) }.onSuccess { (conv, synced) ->
                val latestAsst = synced.lastOrNull { it.role == "assistant" }
                if (latestAsst != null && latestAsst.status == "completed") {
                    streamJob?.cancel()
                    streamJob = null
                    _state.update { cur ->
                        cur.copy(
                            activeConversation = conv,
                            messages = synced,
                            activeRequestId = null,
                            activeRequestMode = null,
                            requestLifecycle = RequestLifecycleState.COMPLETED,
                            isStreaming = false,
                            activeToolName = null,
                            errorPopupMessage = null,
                            lastRetryMessageId = null,
                        )
                    }
                    refreshFiles()
                }
            }
        }
    }

    private fun speakOrToggleMessage(messageId: String, text: String) {
        val status = _state.value.voiceStatus
        if (status.ttsState == TtsPlaybackState.SPEAKING && status.speakingMessageId == messageId) {
            voiceAssistant.stopSpeaking()
        } else {
            val activePersonaId = _state.value.personalityConfig.activePersonalityId
            voiceAssistant.speak(messageId, text, _state.value.voicePrefs, activePersonaId)
        }
    }

    private fun handleDevicePlugin(request: DevicePluginActionRequest) {
        if (request.pluginId.requiresConfirmation) {
            _state.update {
                it.copy(
                    pendingConfirmation = DestructiveConfirmationRequest(
                        title = "Run ${request.pluginId.title}?",
                        explanation = request.title.ifBlank { "Execute local Android plugin action (${request.target})." },
                        reversibleNote = "Local device action runs on your phone without uploading private hardware state unless you send the message.",
                        confirmLabel = "Run Action",
                        onConfirm = { executeConfirmedDevicePlugin(request) },
                    )
                )
            }
        } else {
            executeConfirmedDevicePlugin(request)
        }
    }

    private fun executeConfirmedDevicePlugin(request: DevicePluginActionRequest) {
        val result = devicePlugin.execute(request)
        if (result.success && request.pluginId == DevicePluginId.DEVICE_INFO) {
            _state.update { st ->
                val block = "[Device Context]\n${result.message}"
                val nextPrompt = if (st.promptText.isBlank()) block else "${st.promptText.trimEnd()}\n\n$block"
                st.copy(promptText = nextPrompt)
            }
            _effects.trySend(WorkspaceUiEffect.ShowSnackbar("Inserted local device diagnostics into composer"))
        } else {
            _effects.trySend(WorkspaceUiEffect.ShowSnackbar(result.message))
        }
    }
}
