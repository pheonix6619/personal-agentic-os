package com.agenticos.app.ui.screens.sheets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.agenticos.app.R
import com.agenticos.app.domain.model.ModelEntry
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ModelRouterBottomSheet(
    models: List<ModelEntry>,
    selectedModelId: String,
    isLoadingModels: Boolean,
    modelsError: String?,
    hasPendingImages: Boolean,
    isProbing: Boolean,
    probeStatus: String,
    onSelectModel: (String) -> Unit,
    onRefreshModels: () -> Unit,
    onPingNext: () -> Unit,
    onProbeAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    val semantic = LocalAtelierColors.current
    val activeModels = models.filter { it.status == "active" }
    val otherModels = models.filterNot { it.status == "active" }
    var showUnverified by rememberSaveable { mutableStateOf(false) }

    val topModel = activeModels.firstOrNull { it.circuitState == "CLOSED" } ?: models.firstOrNull()
    val selectedObj = models.firstOrNull { it.modelId == selectedModelId }
    val showVisionWarn = hasPendingImages && selectedObj != null && !selectedObj.supportsVision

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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.title_model_router),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Sorted by lowest latency · Tap to select",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.action_dismiss))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = onProbeAll,
                    enabled = !isProbing,
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = semantic.signal.copy(alpha = 0.14f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    border = BorderStroke(1.dp, semantic.signal.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                ) {
                    if (isProbing) {
                        CircularProgressIndicator(strokeWidth = 2.dp, color = semantic.signal, modifier = Modifier.size(16.dp))
                    } else {
                        Icon(Icons.Outlined.TravelExplore, contentDescription = null, tint = semantic.signal, modifier = Modifier.size(16.dp))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Sweep All", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FilledTonalButton(
                    onClick = onPingNext,
                    enabled = !isProbing,
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                ) {
                    if (isProbing) {
                        CircularProgressIndicator(strokeWidth = 2.dp, color = semantic.signal, modifier = Modifier.size(16.dp))
                    } else {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(16.dp))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_ping_next), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            if (probeStatus.isNotBlank()) {
                Text(text = probeStatus, style = MonoTelemetryStyle, color = semantic.signal)
            }

            if (modelsError != null) {
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = modelsError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onRefreshModels) {
                            Text("Retry")
                        }
                    }
                }
            }

            if (showVisionWarn) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = semantic.warningAmber)
                        Text(
                            text = stringResource(R.string.vision_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }

            val autoSelected = selectedModelId == "auto"
            Surface(
                color = if (autoSelected) semantic.quizSelectedSurface else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (autoSelected) Modifier.border(1.dp, semantic.signal, RoundedCornerShape(14.dp))
                        else Modifier
                    )
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onSelectModel("auto") },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.auto_fastest),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.auto_fastest_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        topModel?.ewmaTtftMs?.let { ttft ->
                            Text(text = "${ttft.toInt()} ms", style = MonoTelemetryStyle, color = semantic.signal)
                        }
                        if (autoSelected) {
                            Icon(Icons.Outlined.Check, contentDescription = null, tint = semantic.signal)
                        }
                    }
                }
            }

            if (isLoadingModels && models.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp, color = semantic.signal, modifier = Modifier.size(22.dp))
                    Text("  Loading registered models…", style = MaterialTheme.typography.bodySmall)
                }
            } else {
                val visibleModels = if (showUnverified || activeModels.isEmpty()) models else activeModels
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                ) {
                    items(visibleModels, key = { it.modelId }) { model ->
                        val isSelected = selectedModelId == model.modelId
                        val available = model.status == "active" && model.circuitState == "CLOSED"
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 56.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isSelected) semantic.quizSelectedSurface else MaterialTheme.colorScheme.surface
                                )
                                .clickable { onSelectModel(model.modelId) }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = model.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    val latencyLabel = model.ewmaTtftMs?.let { "${it.toInt()} ms" } ?: "—"
                                    Text(
                                        text = latencyLabel,
                                        style = MonoTelemetryStyle,
                                        color = if (available) semantic.signal else semantic.warningAmber,
                                    )
                                    if (isSelected) {
                                        Icon(
                                            Icons.Outlined.Check,
                                            contentDescription = "Selected",
                                            tint = semantic.signal,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(5.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                CapabilityTag(formatProviderLabel(model.providerId), MaterialTheme.colorScheme.onSurfaceVariant)
                                if (model.supportsVision) {
                                    CapabilityTag(stringResource(R.string.cap_vision), semantic.telemetrySky)
                                }
                                if (model.supportsToolCalling) {
                                    CapabilityTag(stringResource(R.string.cap_tools), semantic.signal)
                                }
                                CapabilityTag("${model.contextWindowTokens / 1000}K", MaterialTheme.colorScheme.onSurfaceVariant)
                                val statusLabel = when {
                                    model.status != "active" -> model.status.replaceFirstChar { it.uppercase() }
                                    model.circuitState == "CLOSED" -> stringResource(R.string.circuit_closed)
                                    model.circuitState == "HALF_OPEN" -> stringResource(R.string.circuit_cooldown)
                                    else -> stringResource(R.string.circuit_open)
                                }
                                Text(
                                    text = statusLabel,
                                    style = MonoTelemetryStyle,
                                    color = if (available) semantic.signal else semantic.warningAmber,
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }

                    if (otherModels.isNotEmpty() && activeModels.isNotEmpty()) {
                        item(key = "toggle_unverified") {
                            TextButton(
                                onClick = { showUnverified = !showUnverified },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(
                                    imageVector = if (showUnverified) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (showUnverified) {
                                        "Hide unverified / offline (${otherModels.size})"
                                    } else {
                                        "Show unverified / offline (${otherModels.size})"
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatProviderLabel(providerId: String): String = when (providerId) {
    "nvidia_nim" -> "NVIDIA NIM"
    else -> providerId.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

@Composable
private fun CapabilityTag(text: String, color: androidx.compose.ui.graphics.Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(text = text, style = MonoTelemetryStyle, color = color)
    }
}
