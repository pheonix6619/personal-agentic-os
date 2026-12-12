package com.agenticos.app.ui.screens.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.agenticos.app.domain.model.LocalPersonalityConfig
import com.agenticos.app.domain.model.ResponseTiming
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle
import java.util.Locale

@Composable
fun UnavailableModelDialog(
    prompt: UnavailableModelDialogState?,
    onSwitchModel: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    if (prompt == null) return
    val semantic = LocalAtelierColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = "Selected model unavailable",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = prompt.reasonMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Your manual selection was not replaced automatically. Choose a healthy model or switch to Auto Fastest:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                prompt.alternatives.forEach { alt ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { onSwitchModel(alt.modelId) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(alt.displayName, style = MaterialTheme.typography.labelLarge)
                            Text(alt.providerId, style = MonoTelemetryStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        alt.ewmaTtftMs?.let {
                            Text("${it.toInt()} ms", style = MonoTelemetryStyle, color = semantic.signal)
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Keep Current")
            }
        },
        confirmButton = {
            Button(onClick = { onSwitchModel("auto") }) {
                Text("Switch to AutoFast")
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonalityQuickBottomSheet(
    config: LocalPersonalityConfig,
    onSelectPersonality: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val semantic = LocalAtelierColors.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Switch Personality", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "Applies on your next turn without resetting chat history.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(onClick = onOpenSettings) {
                    Icon(Icons.Outlined.Settings, contentDescription = null)
                    Text(" Customize")
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(config.personalities, key = { it.id }) { persona ->
                    val active = persona.id == config.activePersonalityId
                    Surface(
                        color = if (active) semantic.quizSelectedSurface else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                            .then(
                                if (active) Modifier.border(1.dp, semantic.signal, RoundedCornerShape(12.dp))
                                else Modifier
                            )
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectPersonality(persona.id) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(persona.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = persona.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (active) {
                                Icon(Icons.Outlined.Check, contentDescription = null, tint = semantic.signal)
                            }
                        }
                    }
                }
            }
        }
    }
}

fun formatResponseTimingLabel(timing: ResponseTiming?): String? {
    if (timing == null) return null
    val wholeMs = timing.totalMs ?: timing.clientTotalMs ?: return null
    return formatMsOrSeconds(wholeMs)
}

private fun formatMsOrSeconds(ms: Int): String =
    if (ms >= 1000) String.format(Locale.US, "%.2fs", ms / 1000.0) else "${ms}ms"
