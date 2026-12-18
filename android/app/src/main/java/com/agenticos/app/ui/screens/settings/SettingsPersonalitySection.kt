package com.agenticos.app.ui.screens.settings

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ImportExport
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.agenticos.app.R
import com.agenticos.app.domain.model.AssistantPersonality
import com.agenticos.app.domain.model.EvolutionLogEntry
import com.agenticos.app.domain.model.LocalPersonalityConfig
import com.agenticos.app.domain.model.PromptComposer
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsPersonalitySection(
    config: LocalPersonalityConfig,
    hapticsEnabled: Boolean,
    onEvent: (SettingsUiEvent) -> Unit,
    embedded: Boolean = false,
) {
    val semantic = LocalAtelierColors.current
    val personas = config.personalities
    val activeIdx = personas.indexOfFirst { it.id == config.activePersonalityId }.coerceAtLeast(0)
    val activePersona = personas.getOrNull(activeIdx)

    val body: @Composable () -> Unit = {
        Column(
            modifier = if (embedded) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Assistant Personality (On-Device)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Stored locally on this phone. Takes effect immediately.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row {
                    TextButton(onClick = { onEvent(SettingsUiEvent.SyncPersonas) }) {
                        Text(stringResource(R.string.action_sync_personas))
                    }
                    IconButton(onClick = { onEvent(SettingsUiEvent.OpenImportExportDialog(true)) }) {
                        Icon(Icons.Outlined.ImportExport, contentDescription = "Import or export personalities")
                    }
                    IconButton(onClick = { onEvent(SettingsUiEvent.OpenPersonalityEditor(null)) }) {
                        Icon(Icons.Outlined.Add, contentDescription = "Create custom personality")
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                personas.forEach { persona ->
                    val selected = persona.id == config.activePersonalityId
                    val isDefault = persona.id == config.defaultPersonalityId
                    FilterChip(
                        selected = selected,
                        onClick = { onEvent(SettingsUiEvent.SelectPersonality(persona.id)) },
                        label = { Text(if (isDefault) "${persona.name} (Default)" else persona.name) },
                    )
                }
            }

            if (activePersona != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(activePersona.description, style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = activePersona.instructions,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (activePersona.id != config.defaultPersonalityId) {
                            OutlinedButton(onClick = { onEvent(SettingsUiEvent.SetDefaultPersonality(activePersona.id)) }) {
                                Text("Set Default")
                            }
                        }
                        OutlinedButton(onClick = { onEvent(SettingsUiEvent.OpenPersonalityEditor(activePersona)) }) {
                            Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(if (activePersona.isBuiltIn) " Customize Copy" else " Edit")
                        }
                        OutlinedButton(onClick = { onEvent(SettingsUiEvent.DuplicatePersonality(activePersona.id)) }) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" Duplicate")
                        }
                        if (!activePersona.isBuiltIn) {
                            TextButton(onClick = { onEvent(SettingsUiEvent.RequestDeletePersonality(activePersona)) }) {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = null,
                                    tint = semantic.errorCoral,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(" Delete", color = semantic.errorCoral)
                            }
                        }
                    }
                }
            }

            if (activePersona != null) {
                PersonaSlidersAndEvolutionCard(
                    persona = activePersona,
                    logs = config.evolutionLogs.filter { it.personaId == activePersona.id },
                    onEvent = onEvent,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Text("System Behavior Preferences", style = MaterialTheme.typography.titleSmall)
            val style = config.stylePrefs
            StyleChipGroup(
                title = "Tone",
                options = listOf("Balanced", "Warm", "Direct", "Academic"),
                selected = style.tone,
                onSelect = { onEvent(SettingsUiEvent.UpdateStylePrefs(style.copy(tone = it))) },
            )
            StyleChipGroup(
                title = "Response Length",
                options = listOf("Adaptive", "Concise", "Detailed"),
                selected = style.responseLength,
                onSelect = { onEvent(SettingsUiEvent.UpdateStylePrefs(style.copy(responseLength = it))) },
            )
            StyleChipGroup(
                title = "Formatting",
                options = listOf("Structured Markdown", "Plain Prose", "Step-by-Step"),
                selected = style.formattingStyle,
                onSelect = { onEvent(SettingsUiEvent.UpdateStylePrefs(style.copy(formattingStyle = it))) },
            )
            StyleChipGroup(
                title = "Explanation Depth",
                options = listOf("Practical", "Foundational", "Deep Expert"),
                selected = style.explanationDepth,
                onSelect = { onEvent(SettingsUiEvent.UpdateStylePrefs(style.copy(explanationDepth = it))) },
            )

            OutlinedTextField(
                value = style.customInstructions,
                onValueChange = { onEvent(SettingsUiEvent.UpdateStylePrefs(style.copy(customInstructions = it))) },
                label = { Text("Custom behavior instructions (Layer 3)") },
                minLines = 2,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { onEvent(SettingsUiEvent.TogglePromptPreview(true)) }) {
                    Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(" Preview 5-Layer Prompt")
                }
                TextButton(onClick = { onEvent(SettingsUiEvent.RequestResetStylePrefs) }) {
                    Text("Reset Defaults")
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                    .padding(10.dp),
            ) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = semantic.signal, modifier = Modifier.size(16.dp))
                Text(
                    text = "Global system prompt & ASD-STE100 rules (Layer 1) are internally audited and locked.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (embedded) {
        body()
    } else {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
        ) {
            body()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StyleChipGroup(
    title: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { opt ->
                FilterChip(
                    selected = opt == selected,
                    onClick = { onSelect(opt) },
                    label = { Text(opt) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PersonaSlidersAndEvolutionCard(
    persona: AssistantPersonality,
    logs: List<EvolutionLogEntry>,
    onEvent: (SettingsUiEvent) -> Unit,
) {
    val semantic = LocalAtelierColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.section_persona_evolution), style = MaterialTheme.typography.titleSmall)
        if (persona.sliders.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                persona.sliders.entries.take(8).forEach { (key, value) ->
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = "$key: ${"%.2f".format(value)}",
                            style = MonoTelemetryStyle,
                            color = semantic.signal,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
        val activeLogs = logs.filter { it.status == "pending" || it.status == "applied" }.take(5)
        if (activeLogs.isEmpty()) {
            Text(
                text = stringResource(R.string.label_no_evolutions),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            activeLogs.forEach { entry ->
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${entry.sliderKey}: ${"%.2f".format(entry.oldVal)} -> ${"%.2f".format(entry.newVal)}",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (entry.status == "pending") semantic.telemetrySky else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (entry.status == "pending") {
                                    "${stringResource(R.string.label_pending_approval)} · ${entry.reason}"
                                } else {
                                    "${stringResource(R.string.label_auto_drifted)} · ${entry.reason}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (entry.status == "pending") {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { onEvent(SettingsUiEvent.ResolveEvolution(persona.id, entry.id, true)) }) {
                                    Text(stringResource(R.string.action_approve))
                                }
                                TextButton(onClick = { onEvent(SettingsUiEvent.ResolveEvolution(persona.id, entry.id, false)) }) {
                                    Text(stringResource(R.string.action_reject))
                                }
                            }
                        } else if (entry.status == "applied") {
                            TextButton(onClick = { onEvent(SettingsUiEvent.RollbackEvolution(persona.id, entry.id)) }) {
                                Text(stringResource(R.string.action_undo))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PersonalityEditorDialog(
    editor: PersonalityEditorState,
    onChange: (PersonalityEditorState) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editor.editingId == null) "Create Custom Personality" else "Edit Personality") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = editor.name,
                    onValueChange = { onChange(editor.copy(name = it)) },
                    label = { Text("Personality Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = editor.description,
                    onValueChange = { onChange(editor.copy(description = it)) },
                    label = { Text("Short Description") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = editor.instructions,
                    onValueChange = { onChange(editor.copy(instructions = it)) },
                    label = { Text("Behavior Instructions (Layer 2)") },
                    minLines = 3,
                    maxLines = 7,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
        confirmButton = {
            Button(
                onClick = onSave,
                enabled = editor.name.isNotBlank() && editor.instructions.isNotBlank(),
            ) {
                Text("Save Locally")
            }
        },
    )
}

@Composable
fun PromptPreviewDialog(
    config: LocalPersonalityConfig,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("5-Layer Prompt Composition") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 400.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = PromptComposer.renderPreview(config),
                    style = MonoTelemetryStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
fun ImportExportPersonalityDialog(
    jsonDraft: String,
    onDraftChange: (String) -> Unit,
    onImport: () -> Unit,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboard.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Export / Import Personalities (JSON)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = {
                        clipboard.nativeClipboard.setPrimaryClip(ClipData.newPlainText("personalities.json", jsonDraft))
                    },
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(" Copy Export JSON")
                }
                OutlinedTextField(
                    value = jsonDraft,
                    onValueChange = onDraftChange,
                    label = { Text("Personality JSON") },
                    textStyle = MonoTelemetryStyle,
                    minLines = 5,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
        confirmButton = {
            Button(onClick = onImport, enabled = jsonDraft.isNotBlank()) { Text("Import") }
        },
    )
}
