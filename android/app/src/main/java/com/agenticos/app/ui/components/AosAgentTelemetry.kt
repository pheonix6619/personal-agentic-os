package com.agenticos.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.agenticos.app.R
import com.agenticos.app.domain.model.RecalledMemoryChip
import com.agenticos.app.domain.model.SourceReference
import com.agenticos.app.domain.model.ToolRun
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle

@Composable
fun AosAgentNarrationBar(
    isStreaming: Boolean,
    activeToolName: String?,
    thinkingText: String,
    toolRuns: List<ToolRun>,
    recalledMemories: List<RecalledMemoryChip>,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val hasContent = isStreaming || thinkingText.isNotBlank() || toolRuns.isNotEmpty() || recalledMemories.isNotEmpty()
    if (!hasContent) return

    var expanded by rememberSaveable { mutableStateOf(false) }
    val semantic = LocalAtelierColors.current
    val statusLabel = when {
        !activeToolName.isNullOrBlank() -> "Running $activeToolName…"
        isStreaming && thinkingText.isNotBlank() -> "Thinking…"
        isStreaming -> "Connecting…"
        toolRuns.isNotEmpty() -> "${toolRuns.size} tools used"
        thinkingText.isNotBlank() -> stringResource(R.string.label_thought_process)
        else -> "${recalledMemories.size} memory items"
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = 40.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable { expanded = !expanded }
                .padding(vertical = 6.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isStreaming) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = semantic.telemetrySky,
                    modifier = Modifier.size(14.dp),
                )
                if (!reducedMotion) {
                    AosAcousticWave(reducedMotion = false, color = semantic.telemetrySky)
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(semantic.telemetrySky),
                )
            }

            AnimatedContent(
                targetState = statusLabel,
                transitionSpec = {
                    if (reducedMotion) {
                        fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                    } else {
                        (fadeIn(tween(160)) + slideInVertically { it / 2 }) togetherWith
                            (fadeOut(tween(120)) + slideOutVertically { -it / 2 })
                    }
                },
                label = "narration_swap",
            ) { text ->
                Text(
                    text = text,
                    style = MonoTelemetryStyle,
                    color = semantic.telemetrySky,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (thinkingText.isNotBlank() && toolRuns.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.label_thought_process),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Icon(
                imageVector = if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(if (reducedMotion) 1 else 180)) + fadeIn(tween(150)),
            exit = shrinkVertically(tween(if (reducedMotion) 1 else 140)) + fadeOut(tween(120)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(semantic.codeWell)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (recalledMemories.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.label_recalled_memory),
                        style = MaterialTheme.typography.labelMedium,
                        color = semantic.signal,
                    )
                    recalledMemories.forEach { mem ->
                        Text(
                            text = "${mem.category}:${mem.memKey} = ${mem.valueText}",
                            style = MonoTelemetryStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (toolRuns.isNotEmpty()) {
                    toolRuns.forEach { run ->
                        ToolStepRow(run = run)
                    }
                }

                if (thinkingText.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.label_thought_process),
                            style = MaterialTheme.typography.labelMedium,
                            color = semantic.telemetrySky,
                        )
                        if (isStreaming) {
                            CircularProgressIndicator(
                                strokeWidth = 1.8.dp,
                                color = semantic.telemetrySky,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                    Text(
                        text = thinkingText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (isStreaming && toolRuns.isEmpty() && recalledMemories.isEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = semantic.telemetrySky,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = if (!activeToolName.isNullOrBlank()) {
                                "Executing $activeToolName…"
                            } else {
                                "Waiting for model reasoning & response…"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolStepRow(run: ToolRun) {
    val semantic = LocalAtelierColors.current
    val isErr = run.status == "error" || run.status == "blocked" || run.status == "denied"
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = if (isErr) Icons.Outlined.ErrorOutline else Icons.Outlined.CheckCircle,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = if (isErr) semantic.errorCoral else semantic.signal,
            )
            Text(
                text = run.toolName,
                style = MonoTelemetryStyle,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (run.durationMs != null) {
                Text(
                    text = "${run.durationMs} ms",
                    style = MonoTelemetryStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (run.outputPreview.isNotBlank()) {
            Text(
                text = run.outputPreview.take(180),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun AosSourcesRow(
    references: List<SourceReference>,
    modifier: Modifier = Modifier,
) {
    val visible = references.filter { it.url.isNotBlank() || it.title.isNotBlank() }
    if (visible.isEmpty()) return
    val uriHandler = LocalUriHandler.current

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        visible.take(6).forEach { ref ->
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .defaultMinSize(minHeight = 36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = ref.url.startsWith("http")) {
                        runCatching { uriHandler.openUri(ref.url) }
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = ref.title.ifBlank { ref.type },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (ref.url.startsWith("http")) {
                        Icon(
                            imageVector = Icons.Outlined.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
