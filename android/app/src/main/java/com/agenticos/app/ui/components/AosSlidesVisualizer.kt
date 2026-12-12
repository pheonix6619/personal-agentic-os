package com.agenticos.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.agenticos.app.domain.model.SlidesVisualizerBlock
import com.agenticos.app.domain.model.VisualSlideItem
import com.agenticos.app.domain.model.VisualSlideNode
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle
import kotlinx.coroutines.delay

@Composable
fun InteractiveSlidesCard(
    block: SlidesVisualizerBlock,
    reducedMotion: Boolean,
    hapticsEnabled: Boolean,
    onExpandFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SlidesPlayerBody(
        block = block,
        reducedMotion = reducedMotion,
        hapticsEnabled = hapticsEnabled,
        onExpandFullscreen = onExpandFullscreen,
        modifier = modifier,
    )
}

@Composable
fun FullscreenSlidesDialog(
    block: SlidesVisualizerBlock,
    reducedMotion: Boolean,
    hapticsEnabled: Boolean,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Close")
                        }
                        Text(
                            text = block.title,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                SlidesPlayerBody(
                    block = block,
                    reducedMotion = reducedMotion,
                    hapticsEnabled = hapticsEnabled,
                    onExpandFullscreen = null,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SlidesPlayerBody(
    block: SlidesVisualizerBlock,
    reducedMotion: Boolean,
    hapticsEnabled: Boolean,
    onExpandFullscreen: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalAtelierColors.current
    val view = LocalView.current
    var currentIdx by remember(block.id) { mutableIntStateOf(0) }
    var isPlaying by remember(block.id) { mutableStateOf(!reducedMotion && block.slides.size > 1) }

    LaunchedEffect(isPlaying, currentIdx, block.slides.size, reducedMotion) {
        if (isPlaying && !reducedMotion && block.slides.size > 1) {
            delay(2000L)
            currentIdx = (currentIdx + 1) % block.slides.size
        }
    }

    val safeIdx = currentIdx.coerceIn(0, (block.slides.size - 1).coerceAtLeast(0))
    val slide = block.slides[safeIdx]

    Surface(
        color = semantic.codeWell,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(block.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        text = "Slide ${safeIdx + 1} / ${block.slides.size}",
                        style = MonoTelemetryStyle,
                        color = semantic.signal,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            view.triggerAosHaptic(hapticsEnabled)
                            isPlaying = !isPlaying
                        },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = semantic.signal,
                        )
                    }
                    if (onExpandFullscreen != null) {
                        IconButton(
                            onClick = {
                                view.triggerAosHaptic(hapticsEnabled)
                                onExpandFullscreen()
                            },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(Icons.Outlined.Fullscreen, contentDescription = "Fullscreen slides")
                        }
                    }
                }
            }

            LinearProgressIndicator(
                progress = { (safeIdx + 1f) / block.slides.size.toFloat() },
                modifier = Modifier.fillMaxWidth(),
            )

            AnimatedContent(
                targetState = slide,
                transitionSpec = {
                    if (reducedMotion) {
                        fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                    } else {
                        (fadeIn(tween(220)) + slideInHorizontally { it / 8 })
                            .togetherWith(fadeOut(tween(160)) + slideOutHorizontally { -it / 8 })
                    }
                },
                label = "slideTransition",
            ) { activeSlide ->
                SlideStageContent(slide = activeSlide)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        isPlaying = false
                        view.triggerAosHaptic(hapticsEnabled)
                        currentIdx = if (safeIdx > 0) safeIdx - 1 else block.slides.lastIndex
                    },
                    modifier = Modifier.defaultMinSize(minWidth = 42.dp, minHeight = 42.dp),
                ) {
                    Icon(Icons.Outlined.ChevronLeft, contentDescription = "Previous slide")
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    block.slides.forEachIndexed { idx, _ ->
                        val active = idx == safeIdx
                        Box(
                            modifier = Modifier
                                .size(if (active) 24.dp else 18.dp)
                                .clip(CircleShape)
                                .background(if (active) semantic.signal else MaterialTheme.colorScheme.surfaceVariant)
                                .clickable {
                                    isPlaying = false
                                    view.triggerAosHaptic(hapticsEnabled)
                                    currentIdx = idx
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "${idx + 1}",
                                style = MonoTelemetryStyle,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                IconButton(
                    onClick = {
                        isPlaying = false
                        view.triggerAosHaptic(hapticsEnabled)
                        currentIdx = (safeIdx + 1) % block.slides.size
                    },
                    modifier = Modifier.defaultMinSize(minWidth = 42.dp, minHeight = 42.dp),
                ) {
                    Icon(Icons.Outlined.ChevronRight, contentDescription = "Next slide")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SlideStageContent(slide: VisualSlideItem) {
    val semantic = LocalAtelierColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(slide.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            if (slide.highlightBadge.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(semantic.quizSelectedSurface)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(slide.highlightBadge, style = MonoTelemetryStyle, color = semantic.signal)
                }
            }
        }

        if (slide.nodes.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                slide.nodes.forEach { node ->
                    AnimatedSlideNodeChip(node)
                }
            }
        }

        if (slide.codeLine.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(semantic.codeWell)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(slide.codeLine, style = MonoTelemetryStyle, color = semantic.codeText)
            }
        }

        if (slide.caption.isNotBlank()) {
            Text(
                text = MathTextFormatter.formatInlineLatex(slide.caption),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AnimatedSlideNodeChip(node: VisualSlideNode) {
    val semantic = LocalAtelierColors.current
    val targetBorder = when (node.state) {
        "active" -> semantic.signal
        "locked" -> semantic.warningAmber
        "waiting", "blocked" -> semantic.errorCoral
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    val borderColor by animateColorAsState(targetValue = targetBorder, animationSpec = tween(260), label = "nodeBorder")
    val bgColor = when (node.state) {
        "active" -> semantic.quizSelectedSurface
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val detailColor = when (node.state) {
        "active" -> semantic.signal
        "locked" -> semantic.warningAmber
        "waiting", "blocked" -> semantic.errorCoral
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .border(1.5.dp, borderColor, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(node.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        if (node.detail.isNotBlank()) {
            Text(node.detail, style = MonoTelemetryStyle, color = detailColor)
        }
    }
}
