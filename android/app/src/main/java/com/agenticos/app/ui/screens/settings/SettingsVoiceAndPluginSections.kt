package com.agenticos.app.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.agenticos.app.R
import com.agenticos.app.domain.model.BuiltInPersonaVoices
import com.agenticos.app.domain.model.DeclarativePluginInstall
import com.agenticos.app.domain.model.DevicePluginActionRequest
import com.agenticos.app.domain.model.DevicePluginId
import com.agenticos.app.domain.model.VoiceEngineType
import com.agenticos.app.domain.model.VoiceLanguage
import com.agenticos.app.domain.model.VoiceModelInstallState
import com.agenticos.app.domain.model.VoiceModelKind
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsVoiceContent(
    state: SettingsUiState,
    onEvent: (SettingsUiEvent) -> Unit,
) {
    val semantic = LocalAtelierColors.current
    val vp = state.voicePrefs

    Text(stringResource(R.string.label_stt_engine), style = MaterialTheme.typography.titleSmall)
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        VoiceEngineType.entries.forEachIndexed { idx, engine ->
            SegmentedButton(
                selected = vp.sttEngine == engine,
                onClick = { onEvent(SettingsUiEvent.SelectSttEngine(engine)) },
                shape = SegmentedButtonDefaults.itemShape(index = idx, count = VoiceEngineType.entries.size),
            ) {
                Text(engine.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    Text(stringResource(R.string.label_tts_engine), style = MaterialTheme.typography.titleSmall)
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        VoiceEngineType.entries.forEachIndexed { idx, engine ->
            SegmentedButton(
                selected = vp.ttsEngine == engine,
                onClick = { onEvent(SettingsUiEvent.SelectTtsEngine(engine)) },
                shape = SegmentedButtonDefaults.itemShape(index = idx, count = VoiceEngineType.entries.size),
            ) {
                Text(engine.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    Text(
        text = "Server (NIM) uses your NVIDIA key for instant Parakeet/Whisper STT and expressive Magpie voices.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Text(stringResource(R.string.label_voice_language), style = MaterialTheme.typography.titleSmall)
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        VoiceLanguage.entries.forEach { lang ->
            FilterChip(
                selected = vp.language == lang,
                onClick = { onEvent(SettingsUiEvent.SelectVoiceLanguage(lang)) },
                label = { Text(lang.label) },
            )
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "${stringResource(R.string.label_speech_speed)}: ${String.format(Locale.US, "%.2fx", vp.speechSpeed)}",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    Slider(
        value = vp.speechSpeed,
        onValueChange = { onEvent(SettingsUiEvent.SetSpeechSpeed(it)) },
        valueRange = 0.75f..1.5f,
        steps = 5,
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = stringResource(R.string.label_auto_speak),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = vp.autoSpeakReplies,
            onCheckedChange = { onEvent(SettingsUiEvent.ToggleAutoSpeak(it)) },
        )
    }

    if (state.availableSystemVoices.isNotEmpty()) {
        var expandedVoices by remember { mutableStateOf(false) }
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expandedVoices = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(
                    text = " System Voice: ${vp.selectedSystemVoiceName.ifBlank { "Device Default" }}",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            DropdownMenu(
                expanded = expandedVoices,
                onDismissRequest = { expandedVoices = false },
            ) {
                DropdownMenuItem(
                    text = { Text("Device Default") },
                    onClick = {
                        expandedVoices = false
                        onEvent(SettingsUiEvent.SelectSystemVoice(""))
                    },
                )
                state.availableSystemVoices.forEach { voiceName ->
                    DropdownMenuItem(
                        text = { Text(voiceName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        onClick = {
                            expandedVoices = false
                            onEvent(SettingsUiEvent.SelectSystemVoice(voiceName))
                        },
                    )
                }
            }
        }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = stringResource(R.string.label_prefer_offline_stt),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = vp.preferOfflineSystemStt,
            onCheckedChange = { onEvent(SettingsUiEvent.TogglePreferOfflineSystemStt(it)) },
        )
    }

    OutlinedButton(
        onClick = {
            onEvent(
                SettingsUiEvent.RunDeviceToolAction(
                    DevicePluginActionRequest(
                        pluginId = DevicePluginId.APP_LAUNCHER,
                        title = "Android TTS Settings",
                        target = "settings:voice",
                    )
                )
            )
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("Open Android System TTS Settings")
    }

    // Per-personality Voice Profile configurator (Magpie Cloud voice + Kokoro offline backup + cadence/pitch/pauses)
    val personalities = state.personalityConfig.personalities
    var selectedVoicePersonaId by remember(state.personalityConfig.activePersonalityId, personalities) {
        mutableStateOf(
            personalities.firstOrNull { it.id == state.personalityConfig.activePersonalityId }?.id
                ?: personalities.firstOrNull()?.id
                ?: "jarvis"
        )
    }
    val personaProfile = vp.effectiveProfileFor(selectedVoicePersonaId)
    val hasVoiceOverride = vp.personaVoiceOverrides.containsKey(selectedVoicePersonaId)
    var expandedMagpieVoices by remember { mutableStateOf(false) }
    var expandedSpeakers by remember { mutableStateOf(false) }
    val selectedMagpieLabel = BuiltInPersonaVoices.magpieVoices
        .firstOrNull { it.first == personaProfile.magpieVoice }?.second
        ?: personaProfile.magpieVoice.substringAfterLast(".")
    val selectedSpeakerName = BuiltInPersonaVoices.kokoroSpeakers
        .firstOrNull { it.first == personaProfile.kokoroSpeakerId }?.second
        ?: "Speaker #${personaProfile.kokoroSpeakerId}"

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Text("Personality Voices & Cadence", style = MaterialTheme.typography.titleSmall)
    Text(
        text = "Cloud NIM streams natural Magpie voices sentence-by-sentence with distinct persona tones. Offline Kokoro runs locally as backup.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        personalities.forEach { persona ->
            FilterChip(
                selected = selectedVoicePersonaId == persona.id,
                onClick = { selectedVoicePersonaId = persona.id },
                label = { Text(persona.name.substringBefore(" (")) },
            )
        }
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { expandedMagpieVoices = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Cloud Voice (Magpie): $selectedMagpieLabel", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                DropdownMenu(
                    expanded = expandedMagpieVoices,
                    onDismissRequest = { expandedMagpieVoices = false },
                ) {
                    BuiltInPersonaVoices.magpieVoices.forEach { (voiceId, label) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            onClick = {
                                expandedMagpieVoices = false
                                onEvent(
                                    SettingsUiEvent.UpdatePersonaVoiceProfile(
                                        selectedVoicePersonaId,
                                        personaProfile.copy(magpieVoice = voiceId),
                                    )
                                )
                            },
                        )
                    }
                }
            }
            Box(modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { expandedSpeakers = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Offline Kokoro Voice: $selectedSpeakerName", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                DropdownMenu(
                    expanded = expandedSpeakers,
                    onDismissRequest = { expandedSpeakers = false },
                ) {
                    BuiltInPersonaVoices.kokoroSpeakers.forEach { (sid, label) ->
                        DropdownMenuItem(
                            text = { Text("$label (sid=$sid)") },
                            onClick = {
                                expandedSpeakers = false
                                onEvent(
                                    SettingsUiEvent.UpdatePersonaVoiceProfile(
                                        selectedVoicePersonaId,
                                        personaProfile.copy(kokoroSpeakerId = sid),
                                    )
                                )
                            },
                        )
                    }
                }
            }
            Text(
                text = "Base Cadence Speed: ${String.format(Locale.US, "%.2fx", personaProfile.baseSpeed)}",
                style = MaterialTheme.typography.bodySmall,
            )
            Slider(
                value = personaProfile.baseSpeed,
                onValueChange = { next ->
                    onEvent(
                        SettingsUiEvent.UpdatePersonaVoiceProfile(
                            selectedVoicePersonaId,
                            personaProfile.copy(baseSpeed = next.coerceIn(0.75f, 1.35f)),
                        )
                    )
                },
                valueRange = 0.75f..1.35f,
            )
            Text(
                text = "Tone Pitch (System TTS): ${String.format(Locale.US, "%.2fx", personaProfile.basePitch)}",
                style = MaterialTheme.typography.bodySmall,
            )
            Slider(
                value = personaProfile.basePitch,
                onValueChange = { next ->
                    onEvent(
                        SettingsUiEvent.UpdatePersonaVoiceProfile(
                            selectedVoicePersonaId,
                            personaProfile.copy(basePitch = next.coerceIn(0.70f, 1.30f)),
                        )
                    )
                },
                valueRange = 0.70f..1.30f,
            )
            Text(
                text = "Sentence Pause Scale: ${String.format(Locale.US, "%.2fx", personaProfile.pauseMultiplier)}",
                style = MaterialTheme.typography.bodySmall,
            )
            Slider(
                value = personaProfile.pauseMultiplier,
                onValueChange = { next ->
                    onEvent(
                        SettingsUiEvent.UpdatePersonaVoiceProfile(
                            selectedVoicePersonaId,
                            personaProfile.copy(pauseMultiplier = next.coerceIn(0.75f, 1.35f)),
                        )
                    )
                },
                valueRange = 0.75f..1.35f,
            )
            if (hasVoiceOverride) {
                TextButton(
                    onClick = { onEvent(SettingsUiEvent.ResetPersonaVoiceProfile(selectedVoicePersonaId)) },
                ) {
                    Text("Reset Persona Voice Default")
                }
            }
        }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

    Text(stringResource(R.string.section_offline_voice_models), style = MaterialTheme.typography.titleSmall)
    Text(
        text = "Only the 2 best offline backup models (Indian English STT + Kokoro Multi-Voice TTS) are kept here. Server (NIM) requires zero downloads.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    state.voiceModels.forEach { item ->
        val spec = item.spec
        val isActive = (spec.kind == VoiceModelKind.STT && vp.activeSttModelId == spec.id) ||
            (spec.kind == VoiceModelKind.TTS && vp.activeTtsModelId == spec.id)
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(
                1.dp,
                if (isActive) semantic.signal.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outlineVariant,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(spec.name, style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "${spec.kind.name} · ${spec.languageLabel} · ~${spec.sizeMb} MB · ${spec.ramMb} MB RAM · ${spec.license}",
                            style = MonoTelemetryStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (isActive) {
                        Text(
                            text = "ACTIVE",
                            style = MaterialTheme.typography.labelSmall,
                            color = semantic.signal,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Text(
                    text = spec.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (item.installState == VoiceModelInstallState.DOWNLOADING) {
                    com.agenticos.app.ui.components.AosDownloadProgress(
                        label = "Downloading ${spec.name}…",
                        progress = item.progress.coerceIn(0f, 1f),
                    )
                }
                if (!item.errorMessage.isNullOrBlank()) {
                    Text(
                        text = item.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = semantic.errorCoral,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    when (item.installState) {
                        VoiceModelInstallState.NOT_INSTALLED, VoiceModelInstallState.ERROR -> {
                            OutlinedButton(
                                onClick = { onEvent(SettingsUiEvent.DownloadVoiceModel(spec.id)) },
                            ) {
                                Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(" Download")
                            }
                        }
                        VoiceModelInstallState.DOWNLOADING -> {
                            OutlinedButton(
                                onClick = { onEvent(SettingsUiEvent.CancelVoiceModelDownload(spec.id)) },
                            ) {
                                Text("Cancel (${(item.progress * 100).toInt()}%)")
                            }
                        }
                        VoiceModelInstallState.INSTALLED, VoiceModelInstallState.UPDATE_AVAILABLE -> {
                            if (spec.kind != VoiceModelKind.VAD && !isActive) {
                                Button(
                                    onClick = { onEvent(SettingsUiEvent.SelectActiveVoiceModel(spec.id, spec.kind)) },
                                ) {
                                    Text("Use Model")
                                }
                            }
                            if (item.installState == VoiceModelInstallState.UPDATE_AVAILABLE) {
                                OutlinedButton(
                                    onClick = { onEvent(SettingsUiEvent.DownloadVoiceModel(spec.id)) },
                                ) {
                                    Text("Update")
                                }
                            }
                            IconButton(
                                onClick = { onEvent(SettingsUiEvent.RequestDeleteVoiceModel(item)) },
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Delete model",
                                    tint = semantic.errorCoral,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsMcpAndPluginsContent(
    state: SettingsUiState,
    onEvent: (SettingsUiEvent) -> Unit,
) {
    val semantic = LocalAtelierColors.current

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
            val discovered = state.mcpDiscoveryResults[mcp.id]
            val isDiscovering = state.discoveringMcpId == mcp.id
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(mcp.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "${mcp.transport.uppercase()} · ${if (mcp.readOnly) "read-only" else "read/write"} · ${if (mcp.hasAuth) "auth ${mcp.authHint}" else "open"}",
                                style = MonoTelemetryStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = mcp.url,
                                style = MonoTelemetryStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Switch(
                            checked = mcp.enabled,
                            onCheckedChange = { onEvent(SettingsUiEvent.ToggleMcpServer(mcp.id, it)) },
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = { onEvent(SettingsUiEvent.DiscoverMcpTools(mcp.id)) },
                            enabled = !isDiscovering && mcp.enabled,
                        ) {
                            if (isDiscovering) {
                                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                            } else {
                                Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(" ${stringResource(R.string.action_discover_tools)}")
                            }
                        }
                        IconButton(
                            onClick = { onEvent(SettingsUiEvent.RequestRemoveMcpServer(mcp)) },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Remove MCP server",
                                tint = semantic.errorCoral,
                            )
                        }
                    }
                    discovered?.let { res ->
                        Text(
                            text = "${res.tools.size} tool(s) (${res.latencyMs} ms): " +
                                res.tools.take(5).joinToString(", ") { it.rawName.ifBlank { it.namespacedName } },
                            style = MaterialTheme.typography.bodySmall,
                            color = semantic.signal,
                        )
                    }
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
            Text("+ ${stringResource(R.string.action_install_plugin)}", color = semantic.signal)
        }
    }

    val categories = remember(state.plugins) {
        listOf("all") + state.plugins.map { it.category }.distinct().sorted()
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        categories.forEach { cat ->
            FilterChip(
                selected = state.pluginCategoryFilter == cat,
                onClick = { onEvent(SettingsUiEvent.SelectPluginCategory(cat)) },
                label = { Text(cat.replaceFirstChar { it.uppercase() }) },
            )
        }
    }

    val filteredPlugins = remember(state.plugins, state.pluginCategoryFilter) {
        if (state.pluginCategoryFilter == "all") state.plugins
        else state.plugins.filter { it.category.equals(state.pluginCategoryFilter, ignoreCase = true) }
    }

    filteredPlugins.forEach { plugin ->
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Extension,
                        contentDescription = null,
                        tint = if (plugin.enabled) semantic.signal else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(plugin.name, style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "${plugin.category} · ${plugin.executionScope} · ${plugin.license} · ${plugin.supportedModes.joinToString("/")}",
                            style = MonoTelemetryStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!plugin.isBuiltIn) {
                        IconButton(
                            onClick = { onEvent(SettingsUiEvent.RequestUninstallPlugin(plugin)) },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Uninstall plugin",
                                tint = semantic.errorCoral,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Switch(
                        checked = plugin.enabled,
                        onCheckedChange = { onEvent(SettingsUiEvent.TogglePlugin(plugin.id, it)) },
                    )
                }
                if (plugin.description.isNotBlank()) {
                    Text(
                        text = plugin.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (plugin.requiredPermissions.isNotEmpty() || plugin.telemetry.runsCount > 0 || plugin.requiresConfirmation) {
                    val metaLine = buildString {
                        if (plugin.requiredPermissions.isNotEmpty()) {
                            append("Perms: ${plugin.requiredPermissions.joinToString(", ")}")
                        }
                        if (plugin.requiresConfirmation) {
                            if (isNotEmpty()) append(" · ")
                            append("Confirm required")
                        }
                        if (plugin.telemetry.runsCount > 0) {
                            if (isNotEmpty()) append(" · ")
                            append("Runs: ${plugin.telemetry.runsCount} (${plugin.telemetry.avgDurationMs} ms)")
                        }
                    }
                    Text(
                        text = metaLine,
                        style = MonoTelemetryStyle,
                        color = semantic.signal,
                    )
                }
            }
        }
    }
}

@Composable
fun UpgradedAttachMcpDialog(
    canUseStdio: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (name: String, url: String, transport: String, readOnly: Boolean, authHeader: String, authToken: String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("https://") }
    var transport by remember { mutableStateOf("http") }
    var readOnly by remember { mutableStateOf(false) }
    var authHeader by remember { mutableStateOf("Authorization") }
    var authToken by remember { mutableStateOf("") }

    val transports = remember(canUseStdio) {
        if (canUseStdio) listOf("http", "sse", "stdio") else listOf("http", "sse")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_attach_mcp)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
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
                    label = { Text(if (transport == "stdio") "Allowlisted command" else "Endpoint URL") },
                    textStyle = MonoTelemetryStyle,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Read-only mode", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = readOnly, onCheckedChange = { readOnly = it })
                }
                if (transport != "stdio") {
                    OutlinedTextField(
                        value = authHeader,
                        onValueChange = { authHeader = it },
                        label = { Text("Auth Header (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = authToken,
                        onValueChange = { authToken = it },
                        label = { Text("Bearer / API Token (encrypted)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name, url, transport, readOnly, authHeader, authToken) },
                enabled = name.isNotBlank() && url.isNotBlank(),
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
fun InstallPluginDialog(
    onDismiss: () -> Unit,
    onInstall: (DeclarativePluginInstall) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var idDraft by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("productivity") }
    var license by remember { mutableStateOf("MIT") }
    var repoUrl by remember { mutableStateOf("") }
    var mcpUrl by remember { mutableStateOf("") }
    var readOnly by remember { mutableStateOf(true) }

    val derivedId = (if (idDraft.isNotBlank()) idDraft else name)
        .lowercase()
        .replace(Regex("[^a-z0-9_.-]+"), "_")
        .trim('_')
        .take(48)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_install_plugin)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Plugin name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = idDraft,
                    onValueChange = { idDraft = it },
                    label = { Text("Plugin ID (auto: $derivedId)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = mcpUrl,
                    onValueChange = { mcpUrl = it },
                    label = { Text("Optional HTTP MCP Endpoint") },
                    textStyle = MonoTelemetryStyle,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = repoUrl,
                    onValueChange = { repoUrl = it },
                    label = { Text("GitHub Repository URL (optional)") },
                    textStyle = MonoTelemetryStyle,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("Category (productivity/development/retrieval/ai)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = license,
                    onValueChange = { license = it },
                    label = { Text("License (e.g. MIT, Apache-2.0)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Read-only MCP permissions", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = readOnly, onCheckedChange = { readOnly = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onInstall(
                        DeclarativePluginInstall(
                            id = derivedId.ifBlank { "custom_plugin" },
                            name = name.trim(),
                            description = description.trim(),
                            repository = repoUrl.trim(),
                            license = license.trim().ifBlank { "MIT" },
                            category = category.trim().ifBlank { "productivity" },
                            mcpUrl = mcpUrl.trim(),
                            mcpReadOnly = readOnly,
                            requiresConfirmation = !readOnly,
                        )
                    )
                },
                enabled = name.isNotBlank() && derivedId.length >= 2,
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
