package com.agenticos.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.heightIn
import com.agenticos.app.R
import com.agenticos.app.domain.model.PromptTreeParser
import com.agenticos.app.domain.model.RecalledMemoryChip
import com.agenticos.app.domain.model.RequestLifecycleState
import com.agenticos.app.domain.model.SourceReference
import com.agenticos.app.domain.model.ToolRun
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AosAgentNarrationBar(
    isStreaming: Boolean,
    activeToolName: String?,
    thinkingText: String,
    toolRuns: List<ToolRun>,
    recalledMemories: List<RecalledMemoryChip>,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
    requestLifecycle: RequestLifecycleState = if (isStreaming) RequestLifecycleState.THINKING else RequestLifecycleState.COMPLETED,
) {
    val hasActivityDetails = recalledMemories.isNotEmpty() || toolRuns.isNotEmpty() || !activeToolName.isNullOrBlank() || thinkingText.isNotBlank()
    val hasContent = hasActivityDetails ||
        (isStreaming && requestLifecycle.isActive() && requestLifecycle != RequestLifecycleState.RESPONDING)
    if (!hasContent) return

    val semantic = LocalAtelierColors.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    var userPinnedCollapsed by rememberSaveable { mutableStateOf(false) }
    val isRespondingNow = isStreaming && requestLifecycle == RequestLifecycleState.RESPONDING
    val isActivityLive = isStreaming && !isRespondingNow && requestLifecycle.isActive()
    val showLiveWindow = isActivityLive && hasActivityDetails && !userPinnedCollapsed
    val showPanel = hasActivityDetails && (expanded || showLiveWindow)
    val activeToolLower = activeToolName?.lowercase().orEmpty()
    val statusLabel = when {
        !activeToolName.isNullOrBlank() && activeToolLower.contains("search") -> "Searching ($activeToolName)…"
        !activeToolName.isNullOrBlank() -> "Running $activeToolName…"
        isActivityLive && requestLifecycle == RequestLifecycleState.THINKING -> "Thinking…"
        isActivityLive && requestLifecycle == RequestLifecycleState.PREPARING -> "Preparing response…"
        toolRuns.isNotEmpty() && thinkingText.isNotBlank() -> "Thought & ${toolRuns.size} tools · tap to review"
        toolRuns.isNotEmpty() -> "${toolRuns.size} tools · tap to review"
        thinkingText.isNotBlank() -> "Thought process · tap to review"
        else -> "${recalledMemories.size} memory items"
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = 32.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(enabled = hasActivityDetails) {
                    if (showLiveWindow && !expanded) {
                        userPinnedCollapsed = true
                    } else {
                        expanded = !expanded
                        userPinnedCollapsed = !expanded
                    }
                }
                .padding(vertical = 4.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isActivityLive) {
                if (reducedMotion) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = semantic.telemetrySky,
                        modifier = Modifier.size(14.dp),
                    )
                } else {
                    LoadingIndicator(
                        color = semantic.telemetrySky,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            AnimatedContent(
                targetState = statusLabel,
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clipToBounds(),
                transitionSpec = {
                    if (reducedMotion) {
                        fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                    } else {
                        fadeIn(tween(140)) togetherWith fadeOut(tween(90))
                    }
                },
                label = "narration_swap",
            ) { text ->
                Text(
                    text = text,
                    style = MonoTelemetryStyle,
                    color = if (isActivityLive) semantic.telemetrySky else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (hasActivityDetails) {
                Icon(
                    imageVector = if (showPanel) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        val activityScroll = rememberScrollState()
        LaunchedEffect(thinkingText.length, toolRuns.size, activeToolName, showPanel) {
            if (showLiveWindow && activityScroll.maxValue > 0) {
                if (reducedMotion) activityScroll.scrollTo(activityScroll.maxValue)
                else activityScroll.animateScrollTo(activityScroll.maxValue)
            }
        }

        AnimatedVisibility(
            visible = showPanel,
            enter = expandVertically(tween(if (reducedMotion) 1 else 180)) + fadeIn(tween(150)),
            exit = shrinkVertically(tween(if (reducedMotion) 1 else 140)) + fadeOut(tween(120)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = if (showLiveWindow) 132.dp else 260.dp)
                    .verticalScroll(activityScroll)
                    .clip(RoundedCornerShape(12.dp))
                    .background(semantic.codeWell)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isActivityLive && !reducedMotion) {
                    LinearWavyProgressIndicator(
                        color = semantic.telemetrySky,
                        trackColor = semantic.telemetrySky.copy(alpha = 0.16f),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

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

                if (isActivityLive && !activeToolName.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 1.8.dp,
                            color = semantic.signal,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = if (activeToolLower.contains("search")) {
                                "Searching via $activeToolName…"
                            } else {
                                "Executing $activeToolName…"
                            },
                            style = MonoTelemetryStyle,
                            color = semantic.signal,
                        )
                    }
                }

                if (thinkingText.isNotBlank()) {
                    QwenLiveThinkingPeek(
                        thinkingText = thinkingText,
                        isLivePeek = false,
                        reducedMotion = reducedMotion,
                    )
                }
            }
        }
    }
}

@Composable
private fun QwenLiveThinkingPeek(
    thinkingText: String,
    isLivePeek: Boolean,
    reducedMotion: Boolean,
) {
    val peekScroll = rememberScrollState()
    LaunchedEffect(thinkingText.length, isLivePeek) {
        if (isLivePeek && peekScroll.maxValue > 0) {
            if (reducedMotion) {
                peekScroll.scrollTo(peekScroll.maxValue)
            } else {
                peekScroll.animateScrollTo(peekScroll.maxValue)
            }
        }
    }

    val scrollModifier = if (isLivePeek) {
        Modifier
            .fillMaxWidth()
            .heightIn(max = 96.dp)
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithContent {
                drawContent()
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.18f to Color.Black,
                        0.84f to Color.Black,
                        1.0f to Color.Transparent,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
            .verticalScroll(peekScroll)
            .padding(vertical = 4.dp)
    } else {
        Modifier.fillMaxWidth()
    }

    Box(modifier = scrollModifier) {
        Text(
            text = thinkingText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val UNTRUSTED_XML_WRAPPER_RE = Regex(
    "</?(?:untrusted_web_content|untrusted_web_search_results|untrusted_github_repo)(?:\\s+[^>]*)?>",
    RegexOption.IGNORE_CASE,
)
private val HTTP_TOOL_ERROR_RE = Regex("^HTTP\\s+[45]\\d{2}\\b", RegexOption.IGNORE_CASE)

@Composable
private fun ToolStepRow(run: ToolRun) {
    val semantic = LocalAtelierColors.current
    val cleanedPreview = run.outputPreview.replace(UNTRUSTED_XML_WRAPPER_RE, "").trim()
    val isErr = run.status in setOf("error", "blocked", "denied") ||
        cleanedPreview.startsWith("Web search error:") ||
        cleanedPreview.startsWith("Fetch blocked or failed:") ||
        cleanedPreview.startsWith("Error:") ||
        cleanedPreview.startsWith("Tool error (") ||
        cleanedPreview == "No search results returned." ||
        HTTP_TOOL_ERROR_RE.containsMatchIn(cleanedPreview)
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
        if (cleanedPreview.isNotBlank()) {
            Text(
                text = cleanedPreview.take(180),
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
    onOpenSourcesSheet: (List<SourceReference>) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val visible = references.filter { it.url.isNotBlank() || it.title.isNotBlank() }
    if (visible.isEmpty()) return
    val semantic = LocalAtelierColors.current
    val domains = visible.map { PromptTreeParser.extractDomain(it.url, it.title.ifBlank { it.type }) }.distinct()
    val badges = domains.take(3)

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = CircleShape,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .defaultMinSize(minHeight = 32.dp)
            .clip(CircleShape)
            .clickable { onOpenSourcesSheet(visible) },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                badges.forEachIndexed { idx, domain ->
                    Box(
                        modifier = Modifier
                            .offset(x = (-idx * 4).dp)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(if (idx % 2 == 0) semantic.signal else semantic.telemetrySky),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = domain.firstOrNull()?.uppercaseChar()?.toString() ?: "S",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.Black,
                        )
                    }
                }
            }
            Text(
                text = "${visible.size} ${if (visible.size == 1) "source" else "sources"}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            Icon(
                imageVector = Icons.Outlined.Language,
                contentDescription = "Inspect sources",
                modifier = Modifier.size(13.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AosSourcesDetailSheet(
    references: List<SourceReference>,
    onDismiss: () -> Unit,
) {
    val semantic = LocalAtelierColors.current
    val uriHandler = LocalUriHandler.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Scanned Sources (${references.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            references.forEach { ref ->
                val domain = PromptTreeParser.extractDomain(ref.url, ref.title.ifBlank { ref.type })
                val canOpen = ref.url.startsWith("http", ignoreCase = true)
                Surface(
                    color = semantic.codeWell,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = canOpen) {
                            runCatching { uriHandler.openUri(ref.url) }
                        },
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = domain,
                                style = MonoTelemetryStyle,
                                color = semantic.signal,
                                maxLines = 1,
                            )
                            if (canOpen) {
                                Icon(
                                    imageVector = Icons.Outlined.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (ref.title.isNotBlank()) {
                            Text(
                                text = ref.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        if (ref.url.isNotBlank()) {
                            Text(
                                text = ref.url,
                                style = MonoTelemetryStyle,
                                color = semantic.telemetrySky,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (ref.detail.isNotBlank()) {
                            Text(
                                text = ref.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
