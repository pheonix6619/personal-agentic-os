package com.agenticos.app.ui.screens.settings

import android.content.ClipData
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.agenticos.app.BuildConfig
import com.agenticos.app.R
import com.agenticos.app.domain.model.AccentPreset
import com.agenticos.app.domain.model.ThemeMode
import com.agenticos.app.ui.components.AosDestructiveConfirmDialog
import com.agenticos.app.ui.components.ApkInstallerHelper
import com.agenticos.app.ui.components.OnboardingTutorialDialog
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle

@Composable
fun SettingsRoute(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                SettingsUiEffect.NavigateBack -> onBack()
                is SettingsUiEffect.InstallApkFile -> {
                    ApkInstallerHelper.launchApkInstall(context, effect.apkFile)
                }
            }
        }
    }

    SettingsScreen(state = state, onEvent = viewModel::onEvent)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onEvent: (SettingsUiEvent) -> Unit,
) {
    val semantic = LocalAtelierColors.current
    var showApiKeyPlaintext by rememberSaveable { mutableStateOf(false) }
    var expandedSection by rememberSaveable { mutableStateOf("api_key") }
    fun toggleSection(id: String) {
        expandedSection = if (expandedSection == id) "" else id
    }

    OnboardingTutorialDialog(
        visible = state.showTutorialDialog,
        initialStep = 0,
        user = state.currentUser,
        isSavingKey = state.isSavingApiKey,
        apiKeyError = state.errorMessage,
        onSaveApiKey = { onEvent(SettingsUiEvent.SaveApiKey(it)) },
        onFinishTutorial = { onEvent(SettingsUiEvent.ShowTutorial(false)) },
    )

    if (state.showAttachMcpDialog) {
        AttachMcpDialog(
            onDismiss = { onEvent(SettingsUiEvent.ShowAttachMcpDialog(false)) },
            onConfirm = { name, url, transport ->
                onEvent(SettingsUiEvent.AttachMcpServer(name, url, transport))
            },
        )
    }

    if (state.showAddPluginDialog) {
        AddPluginDialog(
            onDismiss = { onEvent(SettingsUiEvent.ShowAddPluginDialog(false)) },
            onConfirm = { name -> onEvent(SettingsUiEvent.AddPlugin(name)) },
        )
    }

    state.personalityEditor?.let { editor ->
        PersonalityEditorDialog(
            editor = editor,
            onChange = { onEvent(SettingsUiEvent.UpdatePersonalityEditor(it)) },
            onSave = { onEvent(SettingsUiEvent.SavePersonalityEditor) },
            onDismiss = { onEvent(SettingsUiEvent.ClosePersonalityEditor) },
        )
    }

    if (state.showPromptPreviewDialog) {
        PromptPreviewDialog(
            config = state.personalityConfig,
            onDismiss = { onEvent(SettingsUiEvent.TogglePromptPreview(false)) },
        )
    }

    if (state.showImportExportDialog) {
        ImportExportPersonalityDialog(
            jsonDraft = state.importExportDraft,
            onDraftChange = { onEvent(SettingsUiEvent.ImportExportDraftChanged(it)) },
            onImport = { onEvent(SettingsUiEvent.ImportPersonalityJson) },
            onDismiss = { onEvent(SettingsUiEvent.OpenImportExportDialog(false)) },
        )
    }

    AosDestructiveConfirmDialog(
        request = state.pendingConfirmation,
        onDismiss = { onEvent(SettingsUiEvent.DismissConfirmation) },
    )

    state.diagnosticReportPreview?.let { report ->
        val clipboard = LocalClipboard.current
        AlertDialog(
            onDismissRequest = { onEvent(SettingsUiEvent.DismissDiagnosticsPreview) },
            title = { Text("Diagnostic Export Ready") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Saved to Downloads/AgenticOS/AgenticOS_Diagnostics.json",
                        style = MaterialTheme.typography.bodySmall,
                        color = semantic.signal,
                    )
                    TextButton(
                        onClick = {
                            clipboard.nativeClipboard.setPrimaryClip(ClipData.newPlainText("diagnostics.json", report))
                        },
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(" Copy Full JSON")
                    }
                    Column(
                        modifier = Modifier
                            .heightIn(max = 280.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text(report.take(3000), style = MonoTelemetryStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onEvent(SettingsUiEvent.DismissDiagnosticsPreview) }) {
                    Text("Close")
                }
            },
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(stringResource(R.string.title_settings)) },
                navigationIcon = {
                    IconButton(
                        onClick = { onEvent(SettingsUiEvent.NavigateBack) },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 620.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (!state.statusMessage.isNullOrBlank()) {
                    Text(
                        text = state.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = semantic.signal,
                    )
                }
                if (!state.errorMessage.isNullOrBlank()) {
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = semantic.errorCoral,
                    )
                }

                val u = state.currentUser
                val keySummary = when {
                    u?.hasApiKey == true -> "Personal key: ${u.apiKeyMasked ?: "Saved"} (hash: ${u.keyHashPrefix ?: "—"})"
                    u?.serverFallbackAvailable == true -> "No personal key set · Using shared fallback"
                    else -> "Required: Enter your NVIDIA NIM API key"
                }

                // 1. NVIDIA NIM API Key & Onboarding
                AccordionSectionCard(
                    title = "NVIDIA NIM API Key",
                    summary = keySummary,
                    summaryColor = if (u?.hasApiKey == true) semantic.signal else semantic.warningAmber,
                    expanded = expandedSection == "api_key",
                    onToggle = { toggleSection("api_key") },
                    headerAction = {
                        TextButton(onClick = { onEvent(SettingsUiEvent.ShowTutorial(true)) }) {
                            Icon(Icons.Outlined.HelpOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" Guide", maxLines = 1)
                        }
                    },
                ) {
                    OutlinedTextField(
                        value = state.apiKeyDraft,
                        onValueChange = { onEvent(SettingsUiEvent.ApiKeyDraftChanged(it)) },
                        label = { Text("NVIDIA NIM API Key (nvapi-...)") },
                        placeholder = { Text("nvapi-xxxxxxxxxxxxxxxx") },
                        singleLine = true,
                        textStyle = MonoTelemetryStyle,
                        visualTransformation = if (showApiKeyPlaintext) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showApiKeyPlaintext = !showApiKeyPlaintext }) {
                                Icon(
                                    imageVector = if (showApiKeyPlaintext) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = null,
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { onEvent(SettingsUiEvent.SaveApiKey()) },
                            enabled = !state.isSavingApiKey && state.apiKeyDraft.trim().length >= 12,
                            shape = CircleShape,
                            modifier = Modifier.weight(1f),
                        ) {
                            if (state.isSavingApiKey) {
                                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            } else {
                                Text("Verify & Save Key")
                            }
                        }
                        if (u?.hasApiKey == true) {
                            OutlinedButton(
                                onClick = { onEvent(SettingsUiEvent.RequestRemoveApiKey) },
                                shape = CircleShape,
                            ) {
                                Text("Remove", color = semantic.errorCoral)
                            }
                        }
                    }
                }

                // 2. Appearance & Motion
                val themeLabel = when (state.preferences.themeMode) {
                    ThemeMode.SYSTEM -> "System"
                    ThemeMode.DARK -> "Dark"
                    ThemeMode.LIGHT -> "Light"
                }
                AccordionSectionCard(
                    title = "Appearance & Motion",
                    summary = "$themeLabel · ${state.preferences.accentPreset.label} · ${if (state.preferences.hapticsEnabled) "Haptics On" else "Haptics Off"}",
                    expanded = expandedSection == "appearance",
                    onToggle = { toggleSection("appearance") },
                ) {
                    val modes = listOf(
                        ThemeMode.SYSTEM to "System",
                        ThemeMode.DARK to "Dark",
                        ThemeMode.LIGHT to "Light",
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        modes.forEachIndexed { idx, (mode, label) ->
                            SegmentedButton(
                                selected = state.preferences.themeMode == mode,
                                onClick = { onEvent(SettingsUiEvent.SelectThemeMode(mode)) },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = modes.size),
                            ) {
                                Text(label)
                            }
                        }
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        SettingsToggleRow(
                            label = stringResource(R.string.label_dynamic_color),
                            checked = state.preferences.useDynamicColor,
                            onCheckedChange = { onEvent(SettingsUiEvent.ToggleDynamicColor(it)) },
                        )
                    }

                    if (!state.preferences.useDynamicColor) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.label_accent_color),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AccentPreset.entries.forEach { preset ->
                                    val selected = state.preferences.accentPreset == preset
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(Color(preset.seedHex))
                                            .then(
                                                if (selected) {
                                                    Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .clickable { onEvent(SettingsUiEvent.SelectAccent(preset)) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Outlined.Check,
                                                contentDescription = preset.label,
                                                tint = Color(0xFF0F0F0E),
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    SettingsToggleRow(
                        label = stringResource(R.string.label_haptics),
                        checked = state.preferences.hapticsEnabled,
                        onCheckedChange = { onEvent(SettingsUiEvent.ToggleHaptics(it)) },
                    )
                    SettingsToggleRow(
                        label = stringResource(R.string.label_reduced_motion),
                        checked = state.preferences.reducedMotionOverride,
                        onCheckedChange = { onEvent(SettingsUiEvent.ToggleReducedMotion(it)) },
                    )
                }

                // 3. Assistant Persona & Style (On-Device)
                val activePersona = state.personalityConfig.personalities.firstOrNull {
                    it.id == state.personalityConfig.activePersonalityId
                }
                AccordionSectionCard(
                    title = "Persona & Style (On-Device)",
                    summary = "${activePersona?.name ?: "Friendly"} · ${state.personalityConfig.stylePrefs.tone} · ${state.personalityConfig.stylePrefs.responseLength}",
                    expanded = expandedSection == "persona",
                    onToggle = { toggleSection("persona") },
                ) {
                    SettingsPersonalitySection(
                        config = state.personalityConfig,
                        hapticsEnabled = state.preferences.hapticsEnabled,
                        onEvent = onEvent,
                        embedded = true,
                    )
                }

                // 4. Agent Tools, MCP & Plugins (Global system prompt removed — internally audited)
                val enabledPlugins = state.plugins.count { it.enabled }
                val modeSummary = if (state.defaultMode == "agent") "Agent" else "Chat"
                AccordionSectionCard(
                    title = "Agent Tools & Extensions",
                    summary = "$modeSummary · Quiz ${if (state.quizEnabled) "On" else "Off"} · $enabledPlugins/${state.plugins.size} plugins · ${state.mcpServers.size} MCP",
                    expanded = expandedSection == "agent",
                    onToggle = { toggleSection("agent") },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                            .padding(10.dp),
                    ) {
                        Icon(Icons.Outlined.Lock, contentDescription = null, tint = semantic.signal, modifier = Modifier.size(16.dp))
                        Text(
                            text = "Global system prompt & ASD-STE100 schema are internally audited on the server.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    val defaultModes = listOf("chat" to "Chat", "agent" to "Agent Tools")
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        defaultModes.forEachIndexed { idx, (id, label) ->
                            SegmentedButton(
                                selected = state.defaultMode == id,
                                onClick = { onEvent(SettingsUiEvent.DefaultModeChanged(id)) },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = defaultModes.size),
                            ) {
                                Text(label)
                            }
                        }
                    }
                    SettingsToggleRow(
                        label = stringResource(R.string.label_quiz_schema),
                        checked = state.quizEnabled,
                        onCheckedChange = { onEvent(SettingsUiEvent.ToggleQuizSchema(it)) },
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(stringResource(R.string.section_mcp_servers), style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = { onEvent(SettingsUiEvent.ShowAttachMcpDialog(true)) }) {
                            Text("+ ${stringResource(R.string.action_attach_mcp)}", color = semantic.signal)
                        }
                    }
                    if (state.mcpServers.isEmpty()) {
                        Text(
                            text = "No external MCP servers attached yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        state.mcpServers.forEach { mcp ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(mcp.name, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "${mcp.transport}  ${mcp.url}",
                                        style = MonoTelemetryStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = mcp.enabled,
                                    onCheckedChange = { onEvent(SettingsUiEvent.ToggleMcpServer(mcp.id, it)) },
                                )
                                IconButton(
                                    onClick = { onEvent(SettingsUiEvent.RequestRemoveMcpServer(mcp)) },
                                    modifier = Modifier.size(44.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = null,
                                        tint = semantic.errorCoral,
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(stringResource(R.string.section_plugins), style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = { onEvent(SettingsUiEvent.ShowAddPluginDialog(true)) }) {
                            Text("+ Add Plugin", color = semantic.signal)
                        }
                    }
                    state.plugins.forEach { plugin ->
                        SettingsToggleRow(
                            label = plugin.name,
                            checked = plugin.enabled,
                            onCheckedChange = { onEvent(SettingsUiEvent.TogglePlugin(plugin.id, it)) },
                        )
                    }

                    Button(
                        onClick = { onEvent(SettingsUiEvent.SaveExtensions) },
                        enabled = !state.isSavingExtensions,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) {
                        if (state.isSavingExtensions) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        } else {
                            Text(stringResource(R.string.action_save_extensions))
                        }
                    }
                }

                // 5. System, OTA & Diagnostics
                val sysSummary = buildString {
                    append("v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})")
                    if (state.healthSummary.isNotBlank()) append(" · ${state.healthSummary}")
                }
                AccordionSectionCard(
                    title = "Server, OTA & Diagnostics",
                    summary = sysSummary,
                    summaryColor = if (state.healthHealthy == false) semantic.errorCoral else MaterialTheme.colorScheme.onSurfaceVariant,
                    expanded = expandedSection == "system",
                    onToggle = { toggleSection("system") },
                ) {
                    OutlinedTextField(
                        value = state.serverUrlDraft,
                        onValueChange = { onEvent(SettingsUiEvent.ServerUrlChanged(it)) },
                        label = { Text(stringResource(R.string.label_server_url)) },
                        textStyle = MonoTelemetryStyle,
                        singleLine = true,
                        trailingIcon = {
                            TextButton(
                                onClick = { onEvent(SettingsUiEvent.TestServerHealth) },
                                enabled = !state.isTestingHealth,
                            ) {
                                Text(stringResource(R.string.action_test))
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (state.healthSummary.isNotBlank()) {
                        Text(
                            text = state.healthSummary,
                            style = MonoTelemetryStyle,
                            color = if (state.healthHealthy == true) semantic.signal else semantic.errorCoral,
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Text("App Updates (OTA)", style = MaterialTheme.typography.titleSmall)
                    val rel = state.otaRelease
                    val hasUpdate = rel != null && rel.available && rel.versionCode > BuildConfig.VERSION_CODE
                    if (rel != null && rel.available) {
                        Text(
                            text = if (hasUpdate) {
                                "Available: v${rel.versionName} (${rel.byteSize / 1024} KB)"
                            } else {
                                "Server latest: v${rel.versionName} · Up to date"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (hasUpdate) semantic.signal else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (rel.releaseNotes.isNotBlank()) {
                            Text(
                                text = rel.releaseNotes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onEvent(SettingsUiEvent.CheckAppUpdate) },
                            enabled = !state.isCheckingUpdate && !state.isDownloadingUpdate,
                            shape = CircleShape,
                            modifier = Modifier.weight(1f),
                        ) {
                            if (state.isCheckingUpdate) {
                                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            } else {
                                Text("Check Updates")
                            }
                        }
                        if (hasUpdate) {
                            Button(
                                onClick = { onEvent(SettingsUiEvent.InstallAppUpdate) },
                                enabled = !state.isDownloadingUpdate,
                                shape = CircleShape,
                                modifier = Modifier.weight(1f),
                            ) {
                                if (state.isDownloadingUpdate) {
                                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                } else {
                                    Text("Install v${rel.versionName}")
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Text("Diagnostics & Chat Export", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "Export redacted app config, personalities, errors, and cached chat history to Downloads/AgenticOS/AgenticOS_Diagnostics.json.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = { onEvent(SettingsUiEvent.ExportDiagnostics) },
                        enabled = !state.isExportingDiagnostics,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (state.isExportingDiagnostics) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        } else {
                            Icon(Icons.Outlined.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(" Export Chat History & App Config")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccordionSectionCard(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    summaryColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = summaryColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                headerAction?.invoke()
                Icon(
                    imageVector = if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    content()
                }
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun AttachMcpDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, url: String, transport: String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("https://") }
    var transport by remember { mutableStateOf("http") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_attach_mcp)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Server name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Endpoint URL") },
                    textStyle = MonoTelemetryStyle,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                val transports = listOf("http", "sse")
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    transports.forEachIndexed { idx, mode ->
                        SegmentedButton(
                            selected = transport == mode,
                            onClick = { transport = mode },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = transports.size),
                        ) {
                            Text(mode.uppercase())
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name, url, transport) },
                enabled = name.isNotBlank() && url.length > 8,
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_dismiss))
            }
        },
    )
}

@Composable
private fun AddPluginDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Plugin") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Plugin or tool name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_dismiss))
            }
        },
    )
}
