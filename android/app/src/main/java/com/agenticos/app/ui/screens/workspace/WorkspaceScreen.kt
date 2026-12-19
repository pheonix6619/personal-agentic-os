package com.agenticos.app.ui.screens.workspace

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SettingsVoice
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.agenticos.app.R
import com.agenticos.app.domain.model.ChatMessage
import com.agenticos.app.domain.model.DevicePluginActionRequest
import com.agenticos.app.domain.model.DevicePluginId
import com.agenticos.app.domain.model.RequestLifecycleState
import com.agenticos.app.domain.model.ThemeMode
import com.agenticos.app.domain.model.TtsPlaybackState
import kotlinx.coroutines.delay
import com.agenticos.app.ui.components.AosAgentNarrationBar
import com.agenticos.app.ui.components.AosAttachmentPickerSheet
import com.agenticos.app.ui.components.AosComposerDock
import com.agenticos.app.ui.components.AosDestructiveConfirmDialog
import com.agenticos.app.ui.components.AosErrorBanner
import com.agenticos.app.ui.components.AosInlineFilePill
import com.agenticos.app.ui.components.AosRichMessageBody
import com.agenticos.app.ui.components.AosSkeletonBlock
import com.agenticos.app.ui.components.AosSourcesDetailSheet
import com.agenticos.app.ui.components.AosSourcesRow
import com.agenticos.app.ui.components.AosTopAppBar
import com.agenticos.app.ui.components.FullscreenSlidesDialog
import com.agenticos.app.ui.components.FullscreenTableDialog
import com.agenticos.app.ui.components.FullscreenVisualizerDialog
import com.agenticos.app.ui.components.KernelMarkIcon
import com.agenticos.app.ui.components.OnboardingTutorialDialog
import com.agenticos.app.ui.components.PromptTreeSheet
import com.agenticos.app.ui.components.rememberReducedMotion
import com.agenticos.app.ui.components.triggerAosHaptic
import com.agenticos.app.ui.screens.sheets.FilesBottomSheet
import com.agenticos.app.ui.screens.sheets.MemoryBottomSheet
import com.agenticos.app.ui.screens.sheets.ModelRouterBottomSheet
import com.agenticos.app.ui.screens.sheets.Tier3ApprovalDialog
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun WorkspaceRoute(
    widthSizeClass: WindowWidthSizeClass,
    sharedText: String?,
    sharedImages: List<Uri>,
    onConsumeShares: () -> Unit,
    onNavigateToAuth: () -> Unit,
    onNavigateToProfile: () -> Unit,
    onNavigateToSettings: () -> Unit,
    viewModel: WorkspaceViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(sharedText, sharedImages) {
        if (!sharedText.isNullOrBlank()) {
            viewModel.onEvent(WorkspaceUiEvent.SharedTextReceived(sharedText))
        }
        if (sharedImages.isNotEmpty()) {
            viewModel.onEvent(WorkspaceUiEvent.SharedImagesReceived(sharedImages))
        }
        if (!sharedText.isNullOrBlank() || sharedImages.isNotEmpty()) {
            onConsumeShares()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                WorkspaceUiEffect.NavigateToAuth -> onNavigateToAuth()
                WorkspaceUiEffect.NavigateToProfile -> onNavigateToProfile()
                WorkspaceUiEffect.NavigateToSettings -> onNavigateToSettings()
                is WorkspaceUiEffect.ShowSnackbar -> scope.launch {
                    snackbarHostState.showSnackbar(effect.message)
                }
                is WorkspaceUiEffect.OpenLocalFile -> {
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", effect.file)
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, effect.mimeType)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { context.startActivity(Intent.createChooser(intent, effect.file.name)) }
                }
                is WorkspaceUiEffect.ShareLocalFile -> {
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", effect.file)
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = effect.mimeType
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { context.startActivity(Intent.createChooser(intent, effect.file.name)) }
                }
            }
        }
    }

    WorkspaceScreen(
        state = state,
        widthSizeClass = widthSizeClass,
        snackbarHostState = snackbarHostState,
        onEvent = viewModel::onEvent,
    )
}

@Composable
fun WorkspaceScreen(
    state: WorkspaceUiState,
    widthSizeClass: WindowWidthSizeClass,
    snackbarHostState: SnackbarHostState,
    onEvent: (WorkspaceUiEvent) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val isExpanded = widthSizeClass == WindowWidthSizeClass.Expanded
    val hapticsEnabled = state.preferences?.hapticsEnabled ?: true
    val reducedMotion = rememberReducedMotion(state.preferences?.reducedMotionOverride ?: false)
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    // Dismiss active focus and keyboard whenever the modal sidebar transitions open or closed.
    LaunchedEffect(drawerState.currentValue, drawerState.targetValue, isExpanded) {
        if (!isExpanded) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }

    var pendingCameraUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCameraFilePath by rememberSaveable { mutableStateOf<String?>(null) }

    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 4)
    ) { uris ->
        if (uris.isNotEmpty()) onEvent(WorkspaceUiEvent.AttachImages(uris))
    }

    val pdfPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onEvent(WorkspaceUiEvent.AttachImages(listOf(uri)))
    }

    val recordAudioLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onEvent(WorkspaceUiEvent.StartVoiceInput)
        } else {
            onEvent(WorkspaceUiEvent.RecordAudioPermissionDenied)
        }
    }

    var pendingNotificationAction by remember { mutableStateOf<DevicePluginActionRequest?>(null) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingNotificationAction
        pendingNotificationAction = null
        if (granted && pending != null) {
            onEvent(WorkspaceUiEvent.RunDevicePlugin(pending))
        } else if (!granted) {
            scope.launch { snackbarHostState.showSnackbar("Notification permission denied.") }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val uriStr = pendingCameraUriString
        val filePath = pendingCameraFilePath
        pendingCameraUriString = null
        pendingCameraFilePath = null
        if (success) {
            val capturedUri = uriStr?.let { runCatching { Uri.parse(it) }.getOrNull() }
                ?: filePath?.let { path ->
                    val f = File(path)
                    if (f.isFile && f.length() > 0L) {
                        runCatching {
                            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                        }.getOrNull() ?: Uri.fromFile(f)
                    } else null
                }
            if (capturedUri != null) {
                onEvent(WorkspaceUiEvent.AttachImages(listOf(capturedUri)))
            } else {
                scope.launch {
                    snackbarHostState.showSnackbar("Camera photo could not be read. Please try Gallery or retake.")
                }
            }
        }
    }

    fun launchCamera() {
        runCatching {
            val dir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
            val photoFile = File(dir, "capture_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
            pendingCameraFilePath = photoFile.absolutePath
            pendingCameraUriString = uri.toString()
            cameraLauncher.launch(uri)
        }.onFailure { err ->
            pendingCameraUriString = null
            pendingCameraFilePath = null
            scope.launch {
                snackbarHostState.showSnackbar("Camera failed: ${err.message ?: "unavailable"}")
            }
        }
    }

    BackHandler(enabled = drawerState.isOpen || state.showModelSheet || state.showMemorySheet || state.showFilesSheet) {
        when {
            state.showModelSheet -> onEvent(WorkspaceUiEvent.OpenModelSheet(false))
            state.showMemorySheet -> onEvent(WorkspaceUiEvent.OpenMemorySheet(false))
            state.showFilesSheet -> onEvent(WorkspaceUiEvent.OpenFilesSheet(false))
            drawerState.isOpen -> scope.launch { drawerState.close() }
        }
    }

    val drawerBody: @Composable () -> Unit = {
        NavigationDrawerContent(
            conversations = state.conversations,
            activeConversationId = state.activeConversation?.id,
            searchQuery = state.conversationSearch,
            currentUser = state.currentUser,
            themeMode = state.preferences?.themeMode ?: ThemeMode.DARK,
            onSearchChange = { onEvent(WorkspaceUiEvent.ConversationSearchChanged(it)) },
            onNewChat = {
                onEvent(WorkspaceUiEvent.CreateNewChat)
                if (!isExpanded) scope.launch { drawerState.close() }
            },
            onSelectConversation = { id ->
                onEvent(WorkspaceUiEvent.SelectConversation(id))
                if (!isExpanded) scope.launch { drawerState.close() }
            },
            onDeleteConversation = { convId ->
                state.conversations.firstOrNull { it.id == convId }?.let { conv ->
                    onEvent(WorkspaceUiEvent.RequestDeleteConversation(conv))
                }
            },
            onCycleTheme = { onEvent(WorkspaceUiEvent.CycleTheme) },
            onOpenFilesModule = {
                if (!isExpanded) scope.launch { drawerState.close() }
                onEvent(WorkspaceUiEvent.OpenFilesSheet(true))
            },
            onOpenSettingsModule = {
                if (!isExpanded) scope.launch { drawerState.close() }
                onEvent(WorkspaceUiEvent.NavigateToSettings)
            },
            onOpenTutorial = {
                if (!isExpanded) scope.launch { drawerState.close() }
                onEvent(WorkspaceUiEvent.OpenTutorial(0))
            },
            onOpenProfile = {
                if (!isExpanded) scope.launch { drawerState.close() }
                onEvent(WorkspaceUiEvent.NavigateToProfile)
            },
            onPlannedModuleClick = { note ->
                scope.launch { snackbarHostState.showSnackbar(note) }
            },
            searchFocusable = isExpanded || drawerState.currentValue == DrawerValue.Open,
        )
    }

    val mainWorkspaceContent: @Composable () -> Unit = {
        val activeModel = state.models.firstOrNull { it.modelId == state.selectedModelId }
            ?: state.models.firstOrNull()
        val modelLabel = if (state.selectedModelId == "auto") {
            stringResource(R.string.auto_fastest)
        } else {
            activeModel?.displayName?.substringBefore(" (") ?: state.selectedModelId
        }
        val latencyMs = activeModel?.ewmaTtftMs?.toInt()

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                AosTopAppBar(
                    modelLabel = modelLabel,
                    latencyMs = latencyMs,
                    memoryCount = state.memories.size,
                    onOpenDrawer = {
                        focusManager.clearFocus(force = true)
                        keyboardController?.hide()
                        if (!isExpanded) scope.launch { drawerState.open() }
                    },
                    onOpenModels = {
                        focusManager.clearFocus(force = true)
                        keyboardController?.hide()
                        onEvent(WorkspaceUiEvent.OpenModelSheet(true))
                    },
                    onOpenMemory = {
                        focusManager.clearFocus(force = true)
                        keyboardController?.hide()
                        onEvent(WorkspaceUiEvent.OpenMemorySheet(true))
                    },
                    onOpenFiles = {
                        focusManager.clearFocus(force = true)
                        keyboardController?.hide()
                        onEvent(WorkspaceUiEvent.OpenFilesSheet(true))
                    },
                    modifier = Modifier.statusBarsPadding(),
                )
            },
            bottomBar = {
                val manualModel = if (state.selectedModelId == "auto") null else state.models.firstOrNull { it.modelId == state.selectedModelId }
                val supportsTools = if (manualModel != null) manualModel.supportsToolCalling else (state.models.isEmpty() || state.models.any { it.supportsToolCalling && it.circuitState == "CLOSED" })

                AosComposerDock(
                    promptText = state.promptText,
                    thinkingEnabled = state.thinkingEnabled,
                    toolsEnabled = state.toolsEnabled,
                    supportsTools = supportsTools,
                    pendingImages = state.pendingImages,
                    isUploadingImage = state.isUploadingImage,
                    isStreaming = state.isStreaming,
                    hapticsEnabled = hapticsEnabled,
                    onPromptChange = { onEvent(WorkspaceUiEvent.PromptChanged(it)) },
                    onToggleThinking = { onEvent(WorkspaceUiEvent.ToggleThinking) },
                    onToggleTools = { onEvent(WorkspaceUiEvent.ToggleTools) },
                    onOpenAttachments = { onEvent(WorkspaceUiEvent.OpenAttachmentSheet(true)) },
                    onRemoveImage = { onEvent(WorkspaceUiEvent.RemovePendingImage(it)) },
                    onSend = { onEvent(WorkspaceUiEvent.SendPrompt) },
                    onStop = { onEvent(WorkspaceUiEvent.StopStreaming) },
                    voiceSttState = state.voiceStatus.sttState,
                    voiceTtsState = state.voiceStatus.ttsState,
                    partialTranscript = state.voiceStatus.partialTranscript,
                    voiceLanguageLabel = state.voicePrefs.language.name.replace('_', '-'),
                    onStartVoice = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            onEvent(WorkspaceUiEvent.StartVoiceInput)
                        } else {
                            recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    onStopVoice = { onEvent(WorkspaceUiEvent.StopVoiceInput) },
                    onCancelVoice = { onEvent(WorkspaceUiEvent.CancelVoiceInput) },
                    onStopSpeaking = { onEvent(WorkspaceUiEvent.StopSpeaking) },
                )
            },
        ) { innerPadding ->
            val listState = rememberLazyListState()
            val activePersona = state.personalityConfig.personalities.firstOrNull {
                it.id == state.personalityConfig.activePersonalityId
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier
                        .widthIn(max = 780.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val semantic = LocalAtelierColors.current
                    FilterChip(
                        selected = false,
                        onClick = { onEvent(WorkspaceUiEvent.OpenPersonalitySheet(true)) },
                        leadingIcon = {
                            Icon(
                                Icons.Outlined.Psychology,
                                contentDescription = null,
                                tint = semantic.signal,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = {
                            Text(
                                text = activePersona?.name ?: "J.A.R.V.I.S.",
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            labelColor = MaterialTheme.colorScheme.onSurface,
                            iconColor = semantic.signal,
                        ),
                    )

                    var showDeviceMenu by remember { mutableStateOf(false) }
                    Box {
                        FilterChip(
                            selected = showDeviceMenu,
                            onClick = { showDeviceMenu = true },
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.Devices,
                                    contentDescription = null,
                                    tint = semantic.telemetrySky,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = {
                                Text(
                                    text = stringResource(R.string.device_tools_chip),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                labelColor = MaterialTheme.colorScheme.onSurface,
                                iconColor = semantic.telemetrySky,
                            ),
                        )
                        DropdownMenu(
                            expanded = showDeviceMenu,
                            onDismissRequest = { showDeviceMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Insert Device Info") },
                                leadingIcon = { Icon(Icons.Outlined.Devices, contentDescription = null) },
                                onClick = {
                                    showDeviceMenu = false
                                    onEvent(
                                        WorkspaceUiEvent.RunDevicePlugin(
                                            DevicePluginActionRequest(
                                                pluginId = DevicePluginId.DEVICE_INFO,
                                                title = "Read Device Info",
                                            )
                                        )
                                    )
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Post Local Reminder") },
                                leadingIcon = { Icon(Icons.Outlined.NotificationsActive, contentDescription = null) },
                                onClick = {
                                    showDeviceMenu = false
                                    val req = DevicePluginActionRequest(
                                        pluginId = DevicePluginId.LOCAL_NOTIFICATIONS,
                                        title = "Buddy Reminder",
                                        detail = state.promptText.trim().ifBlank { "Scheduled check-in from Buddy" },
                                    )
                                    if (Build.VERSION.SDK_INT >= 33 &&
                                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                    ) {
                                        pendingNotificationAction = req
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        onEvent(WorkspaceUiEvent.RunDevicePlugin(req))
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Android TTS Settings") },
                                leadingIcon = { Icon(Icons.Outlined.SettingsVoice, contentDescription = null) },
                                onClick = {
                                    showDeviceMenu = false
                                    onEvent(
                                        WorkspaceUiEvent.RunDevicePlugin(
                                            DevicePluginActionRequest(
                                                pluginId = DevicePluginId.APP_LAUNCHER,
                                                title = "Open Android TTS settings",
                                                target = "settings:voice",
                                            )
                                        )
                                    )
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Voice & Plugins Hub") },
                                leadingIcon = { Icon(Icons.Outlined.SettingsVoice, contentDescription = null) },
                                onClick = {
                                    showDeviceMenu = false
                                    onEvent(WorkspaceUiEvent.NavigateToSettings)
                                },
                            )
                        }
                    }
                }

                AosErrorBanner(
                    message = state.errorPopupMessage,
                    canResend = state.lastRetryMessageId != null && !state.isStreaming,
                    reducedMotion = reducedMotion,
                    onDismiss = { onEvent(WorkspaceUiEvent.DismissErrorPopup) },
                    onResend = { onEvent(WorkspaceUiEvent.ResendMessage(state.lastRetryMessageId)) },
                )

                MessageStreamArea(
                    state = state,
                    listState = listState,
                    hapticsEnabled = hapticsEnabled,
                    reducedMotion = reducedMotion,
                    onEvent = onEvent,
                    modifier = Modifier
                        .weight(1f)
                        .widthIn(max = 780.dp)
                        .fillMaxWidth(),
                )
            }
        }
    }

    if (isExpanded) {
        Row(modifier = Modifier.fillMaxSize()) {
            drawerBody()
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                mainWorkspaceContent()
            }
        }
    } else {
        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = true,
            drawerContent = {
                ModalDrawerSheet(
                    drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                ) {
                    drawerBody()
                }
            },
        ) {
            mainWorkspaceContent()
        }
    }

    if (state.showModelSheet) {
        ModelRouterBottomSheet(
            models = state.models,
            selectedModelId = state.selectedModelId,
            isLoadingModels = state.isLoadingModels,
            modelsError = state.modelsError,
            hasPendingImages = state.pendingImages.any { !it.mimeType.equals("application/pdf", ignoreCase = true) },
            isProbing = state.isProbingModel,
            probeStatus = state.probeStatus,
            onSelectModel = { onEvent(WorkspaceUiEvent.SelectModel(it)) },
            onRefreshModels = { onEvent(WorkspaceUiEvent.RefreshModels) },
            onPingNext = { onEvent(WorkspaceUiEvent.PingNextModel) },
            onProbeAll = { onEvent(WorkspaceUiEvent.ProbeAllModels) },
            onDismiss = { onEvent(WorkspaceUiEvent.OpenModelSheet(false)) },
        )
    }

    if (state.showPersonalitySheet) {
        PersonalityQuickBottomSheet(
            config = state.personalityConfig,
            onSelectPersonality = { onEvent(WorkspaceUiEvent.SelectPersonality(it)) },
            onOpenSettings = {
                onEvent(WorkspaceUiEvent.OpenPersonalitySheet(false))
                onEvent(WorkspaceUiEvent.NavigateToSettings)
            },
            onDismiss = { onEvent(WorkspaceUiEvent.OpenPersonalitySheet(false)) },
        )
    }

    UnavailableModelDialog(
        prompt = state.unavailableModelPrompt,
        onSwitchModel = { onEvent(WorkspaceUiEvent.SwitchUnavailableModel(it)) },
        onDismiss = { onEvent(WorkspaceUiEvent.DismissUnavailableModelDialog) },
    )

    AosDestructiveConfirmDialog(
        request = state.pendingConfirmation,
        onDismiss = { onEvent(WorkspaceUiEvent.DismissConfirmation) },
    )

    if (state.showMemorySheet) {
        MemoryBottomSheet(
            memories = state.memories,
            searchQuery = state.memorySearch,
            selectedCategory = state.memoryCategoryFilter,
            onSearchChange = { onEvent(WorkspaceUiEvent.MemorySearchChanged(it)) },
            onCategoryChange = { onEvent(WorkspaceUiEvent.MemoryCategoryChanged(it)) },
            onSaveMemory = { cat, key, valText, pin ->
                onEvent(WorkspaceUiEvent.SaveMemory(cat, key, valText, pin))
            },
            onTogglePin = { id, pin -> onEvent(WorkspaceUiEvent.ToggleMemoryPin(id, pin)) },
            onDeleteMemory = { entry -> onEvent(WorkspaceUiEvent.RequestDeleteMemory(entry)) },
            onDismiss = { onEvent(WorkspaceUiEvent.OpenMemorySheet(false)) },
        )
    }

    if (state.showFilesSheet) {
        FilesBottomSheet(
            deliverables = state.deliverables,
            workspaceFiles = state.workspaceFiles,
            activeFilter = state.filesFilter,
            isDownloading = state.isDownloadingFile,
            onSelectFilter = { onEvent(WorkspaceUiEvent.SelectFilesFilter(it)) },
            onSave = { onEvent(WorkspaceUiEvent.SaveFileToDownloads(it)) },
            onOpen = { onEvent(WorkspaceUiEvent.OpenDownloadedFile(it)) },
            onShare = { onEvent(WorkspaceUiEvent.ShareDownloadedFile(it)) },
            onDismiss = { onEvent(WorkspaceUiEvent.OpenFilesSheet(false)) },
        )
    }

    state.pendingApproval?.let { approval ->
        Tier3ApprovalDialog(
            approval = approval,
            onDeny = { onEvent(WorkspaceUiEvent.ResolveApproval(false)) },
            onApprove = { onEvent(WorkspaceUiEvent.ResolveApproval(true)) },
        )
    }

    OnboardingTutorialDialog(
        visible = state.showTutorialDialog,
        initialStep = state.tutorialInitialStep,
        user = state.currentUser,
        isSavingKey = state.isSavingOnboardingApiKey,
        apiKeyError = state.onboardingApiKeyError,
        onSaveApiKey = { onEvent(WorkspaceUiEvent.SaveOnboardingApiKey(it)) },
        onFinishTutorial = { onEvent(WorkspaceUiEvent.CompleteTutorial) },
    )

    state.fullscreenVisualizer?.let { viz ->
        FullscreenVisualizerDialog(
            title = viz.title,
            htmlSource = viz.htmlSource,
            hapticsEnabled = hapticsEnabled,
            onDismiss = { onEvent(WorkspaceUiEvent.CloseFullscreenVisualizer) },
        )
    }

    state.fullscreenTable?.let { tbl ->
        FullscreenTableDialog(
            headers = tbl.headers,
            rows = tbl.rows,
            onDismiss = { onEvent(WorkspaceUiEvent.CloseFullscreenTable) },
        )
    }

    state.fullscreenSlides?.let { deck ->
        FullscreenSlidesDialog(
            block = deck,
            reducedMotion = reducedMotion,
            hapticsEnabled = hapticsEnabled,
            onDismiss = { onEvent(WorkspaceUiEvent.CloseFullscreenSlides) },
        )
    }

    if (state.showAttachmentSheet) {
        val manualModel = if (state.selectedModelId == "auto") null else state.models.firstOrNull { it.modelId == state.selectedModelId }
        val supportsVision = if (manualModel != null) manualModel.supportsVision else (state.models.isEmpty() || state.models.any { it.supportsVision && it.circuitState == "CLOSED" })
        AosAttachmentPickerSheet(
            supportsVision = supportsVision,
            onPickRecentPhoto = { uri -> onEvent(WorkspaceUiEvent.AttachImages(listOf(uri))) },
            onOpenGallery = {
                galleryPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onOpenCamera = { launchCamera() },
            onOpenPdf = { pdfPicker.launch(arrayOf("application/pdf")) },
            onDismiss = { onEvent(WorkspaceUiEvent.OpenAttachmentSheet(false)) },
        )
    }

    state.activeSourcesSheet?.let { refs ->
        AosSourcesDetailSheet(
            references = refs,
            onDismiss = { onEvent(WorkspaceUiEvent.CloseSourcesSheet) },
        )
    }

    state.activePromptTreeSheet?.let { tree ->
        PromptTreeSheet(
            tree = tree,
            onDismiss = { onEvent(WorkspaceUiEvent.ClosePromptTreeSheet) },
        )
    }
}

@Composable
private fun MessageStreamArea(
    state: WorkspaceUiState,
    listState: LazyListState,
    hapticsEnabled: Boolean,
    reducedMotion: Boolean,
    onEvent: (WorkspaceUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lastMsgBuckets = (state.messages.lastOrNull()?.contentText?.length ?: 0) / 180
    LaunchedEffect(state.messages.size, lastMsgBuckets) {
        if (state.messages.isNotEmpty() && !listState.isScrollInProgress) {
            listState.scrollToItem(state.messages.lastIndex)
        }
    }

    if (state.isLoadingMessages && state.messages.isEmpty()) {
        Column(
            modifier = modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AosSkeletonBlock(reducedMotion = reducedMotion, height = 44.dp)
            AosSkeletonBlock(reducedMotion = reducedMotion, height = 92.dp)
            AosSkeletonBlock(reducedMotion = reducedMotion, height = 56.dp)
        }
        return
    }

    if (state.messages.isEmpty()) {
        Box(
            modifier = modifier.padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KernelMarkIcon(size = 36.dp)
                Text(
                    text = stringResource(R.string.empty_workspace_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = stringResource(R.string.empty_workspace_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    val prevUserPrompts = remember(state.messages) {
        var lastUser: String? = null
        state.messages.map { item ->
            if (item.role == "user") {
                lastUser = item.contentText
                null
            } else {
                lastUser
            }
        }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = modifier,
    ) {
        itemsIndexed(state.messages, key = { _, msg -> msg.id }) { idx, msg ->
            MessageRow(
                message = msg,
                originalUserPrompt = prevUserPrompts.getOrNull(idx),
                isActiveStream = state.isStreaming && msg.status == "streaming",
                isBusyStreaming = state.isStreaming,
                requestLifecycle = state.requestLifecycle,
                activeToolName = state.activeToolName,
                editingMessageId = state.editingMessageId,
                editingDraftText = state.editingDraftText,
                isSpeakingThis = state.voiceStatus.ttsState == TtsPlaybackState.SPEAKING &&
                    state.voiceStatus.speakingMessageId == msg.id,
                hapticsEnabled = hapticsEnabled,
                reducedMotion = reducedMotion,
                onEvent = onEvent,
            )
        }
    }
}

@Composable
private fun MessageRow(
    message: ChatMessage,
    originalUserPrompt: String?,
    isActiveStream: Boolean,
    isBusyStreaming: Boolean,
    requestLifecycle: RequestLifecycleState,
    activeToolName: String?,
    editingMessageId: String?,
    editingDraftText: String,
    isSpeakingThis: Boolean,
    hapticsEnabled: Boolean,
    reducedMotion: Boolean,
    onEvent: (WorkspaceUiEvent) -> Unit,
) {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val view = LocalView.current

    if (message.role == "user") {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (message.attachments.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    message.attachments.forEach { att ->
                        AsyncImage(
                            model = att.localUri ?: att.url,
                            contentDescription = att.filename,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(96.dp)
                                .clip(RoundedCornerShape(12.dp)),
                        )
                    }
                }
            }
            if (editingMessageId == message.id) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.5.dp, LocalAtelierColors.current.signal),
                    modifier = Modifier.fillMaxWidth(0.92f),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = editingDraftText,
                            onValueChange = { onEvent(WorkspaceUiEvent.EditDraftChanged(it)) },
                            minLines = 2,
                            maxLines = 6,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(onClick = { onEvent(WorkspaceUiEvent.CancelEditMessage) }) {
                                Text("Cancel")
                            }
                            Button(
                                onClick = { onEvent(WorkspaceUiEvent.SubmitEditedMessage(message.id)) },
                                enabled = editingDraftText.isNotBlank() && !isBusyStreaming,
                            ) {
                                Text("Save & Regenerate")
                            }
                        }
                    }
                }
            } else if (message.contentText.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.widthIn(max = 310.dp),
                ) {
                    Text(
                        text = message.contentText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (message.siblingCount > 1 && message.siblings.size > 1) {
                        val sorted = message.siblings.sortedBy { it.branchIndex }
                        val curPos = sorted.indexOfFirst { it.id == message.id }.coerceAtLeast(0)
                        IconButton(
                            onClick = {
                                val prev = sorted[(curPos - 1 + sorted.size) % sorted.size]
                                onEvent(WorkspaceUiEvent.SelectBranch(prev.id))
                            },
                            enabled = !isBusyStreaming,
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(Icons.Outlined.ChevronLeft, contentDescription = "Previous branch", modifier = Modifier.size(16.dp))
                        }
                        Text(
                            text = "${curPos + 1}/${sorted.size}",
                            style = MonoTelemetryStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        IconButton(
                            onClick = {
                                val next = sorted[(curPos + 1) % sorted.size]
                                onEvent(WorkspaceUiEvent.SelectBranch(next.id))
                            },
                            enabled = !isBusyStreaming,
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(Icons.Outlined.ChevronRight, contentDescription = "Next branch", modifier = Modifier.size(16.dp))
                        }
                    }
                    if (!isBusyStreaming) {
                        IconButton(
                            onClick = {
                                view.triggerAosHaptic(hapticsEnabled)
                                onEvent(WorkspaceUiEvent.StartEditMessage(message.id, message.contentText))
                            },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = "Edit prompt",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                    AosCopyChipButton(
                        defaultLabel = stringResource(R.string.action_copy),
                        onCopy = {
                            view.triggerAosHaptic(hapticsEnabled)
                            runCatching {
                                clipboard.nativeClipboard.setPrimaryClip(ClipData.newPlainText("prompt", message.contentText))
                            }.onFailure {
                                Toast.makeText(context, "Clipboard unavailable", Toast.LENGTH_SHORT).show()
                            }.isSuccess
                        },
                    )
                }
            }
        }
        return
    }

    // Assistant open-canvas reading layout (zero outer box)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val effectiveLifecycle = if (isActiveStream) requestLifecycle else RequestLifecycleState.COMPLETED
        AosAgentNarrationBar(
            isStreaming = isActiveStream,
            activeToolName = if (isActiveStream) activeToolName else null,
            thinkingText = message.thinkingText,
            toolRuns = message.toolRuns,
            recalledMemories = message.recalledMemories,
            reducedMotion = reducedMotion,
            requestLifecycle = effectiveLifecycle,
        )

        if (message.contentText.isNotBlank()) {
            AosRichMessageBody(
                contentText = message.contentText,
                hapticsEnabled = hapticsEnabled,
                reducedMotion = reducedMotion,
                originalUserPrompt = originalUserPrompt,
                isBusyStreaming = isBusyStreaming,
                onOpenFullscreenVisualizer = { title, html ->
                    onEvent(WorkspaceUiEvent.OpenFullscreenVisualizer(title, html))
                },
                onOpenFullscreenTable = { headers, rows ->
                    onEvent(WorkspaceUiEvent.OpenFullscreenTable(headers, rows))
                },
                onOpenFullscreenSlides = { block ->
                    onEvent(WorkspaceUiEvent.OpenFullscreenSlides(block))
                },
                onSubmitStructuredPrompt = { prompt, onErr ->
                    onEvent(WorkspaceUiEvent.SubmitStructuredPrompt(prompt, onErr))
                },
            )
            if (isActiveStream && effectiveLifecycle == RequestLifecycleState.RESPONDING) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = LocalAtelierColors.current.signal,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = "Responding…",
                        style = MonoTelemetryStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else if (isActiveStream && effectiveLifecycle == RequestLifecycleState.PREPARING && activeToolName.isNullOrBlank() && message.thinkingText.isBlank()) {
            val semantic = LocalAtelierColors.current
            Surface(
                color = semantic.codeWell,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = semantic.signal,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Preparing response…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    AosSkeletonBlock(reducedMotion = reducedMotion, height = 12.dp)
                    AosSkeletonBlock(
                        reducedMotion = reducedMotion,
                        height = 12.dp,
                        modifier = Modifier.fillMaxWidth(0.68f),
                    )
                }
            }
        }

        message.artifacts.forEach { file ->
            AosInlineFilePill(
                file = file,
                onDownload = {
                    view.triggerAosHaptic(hapticsEnabled)
                    onEvent(WorkspaceUiEvent.SaveFileToDownloads(file))
                },
            )
        }

        AosSourcesRow(
            references = message.references,
            onOpenSourcesSheet = { refs -> onEvent(WorkspaceUiEvent.OpenSourcesSheet(refs)) },
        )

        if (!isActiveStream && (message.contentText.isNotBlank() || message.status == "failed" || message.status == "cancelled" || message.status == "partial_interrupted")) {
            val timingLabel = formatResponseTimingLabel(message.timing)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    modifier = Modifier.weight(1f, fill = false),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!message.modelId.isNullOrBlank()) {
                        Text(
                            text = message.modelId.substringAfterLast("/"),
                            style = MonoTelemetryStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (timingLabel != null) {
                        Text(
                            text = "time : $timingLabel",
                            style = MonoTelemetryStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    if (message.contentText.isNotBlank()) {
                        AosCopyChipButton(
                            defaultLabel = stringResource(R.string.action_copy),
                            onCopy = {
                                view.triggerAosHaptic(hapticsEnabled)
                                runCatching {
                                    clipboard.nativeClipboard.setPrimaryClip(ClipData.newPlainText("reply", message.contentText))
                                }.onFailure {
                                    Toast.makeText(context, "Clipboard unavailable", Toast.LENGTH_SHORT).show()
                                }.isSuccess
                            },
                        )
                        TextButton(
                            onClick = { onEvent(WorkspaceUiEvent.SpeakMessage(message.id, message.contentText)) },
                            modifier = Modifier.defaultMinSize(minHeight = 36.dp),
                        ) {
                            Icon(
                                imageVector = if (isSpeakingThis) Icons.Outlined.Stop else Icons.Outlined.VolumeUp,
                                contentDescription = stringResource(if (isSpeakingThis) R.string.action_stop_speaking else R.string.action_speak),
                                modifier = Modifier.size(14.dp),
                            )
                            Text(" ${stringResource(if (isSpeakingThis) R.string.action_stop_speaking else R.string.action_speak)}")
                        }
                        TextButton(
                            onClick = {
                                onEvent(
                                    WorkspaceUiEvent.RunDevicePlugin(
                                        DevicePluginActionRequest(
                                            pluginId = DevicePluginId.CLIPBOARD_SHARE,
                                            title = "share",
                                            detail = message.contentText,
                                        )
                                    )
                                )
                            },
                            modifier = Modifier.defaultMinSize(minHeight = 36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Share,
                                contentDescription = stringResource(R.string.action_share_reply),
                                modifier = Modifier.size(14.dp),
                            )
                            Text(" ${stringResource(R.string.action_share_reply)}")
                        }
                    }
                    message.promptTree?.let { tree ->
                        TextButton(
                            onClick = { onEvent(WorkspaceUiEvent.OpenPromptTreeSheet(tree)) },
                            modifier = Modifier.defaultMinSize(minHeight = 36.dp),
                        ) {
                            Icon(Icons.Outlined.AccountTree, contentDescription = null, modifier = Modifier.size(14.dp))
                            Text(" Tree")
                        }
                    }
                }
                if (message.status == "failed" || message.status == "cancelled" || message.status == "partial_interrupted") {
                    TextButton(
                        onClick = { onEvent(WorkspaceUiEvent.ResendMessage(message.id)) },
                        modifier = Modifier.defaultMinSize(minHeight = 36.dp),
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                        Text(" ${stringResource(R.string.action_resend)}")
                    }
                }
            }
        }
    }
}

@Composable
private fun AosCopyChipButton(
    defaultLabel: String,
    onCopy: () -> Boolean,
) {
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1800L)
            copied = false
        }
    }
    TextButton(
        onClick = {
            if (onCopy()) copied = true
        },
        modifier = Modifier.defaultMinSize(minHeight = 36.dp),
    ) {
        Icon(
            imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
            contentDescription = defaultLabel,
            modifier = Modifier.size(14.dp),
        )
        Text(" ${if (copied) "Copied" else defaultLabel}")
    }
}
