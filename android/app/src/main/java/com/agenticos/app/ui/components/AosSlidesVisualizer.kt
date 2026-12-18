package com.agenticos.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.agenticos.app.domain.model.SlidesVisualizerBlock
import com.agenticos.app.domain.model.VisualArrayCell
import com.agenticos.app.domain.model.VisualArrayPointer
import com.agenticos.app.domain.model.VisualGridTrace
import com.agenticos.app.domain.model.VisualSlideEdge
import com.agenticos.app.domain.model.VisualSlideItem
import com.agenticos.app.domain.model.VisualSlideNode
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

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
    var isPlaying by remember(block.id) { mutableStateOf(false) }

    LaunchedEffect(isPlaying, currentIdx, block.slides.size, reducedMotion) {
        if (isPlaying && !reducedMotion && block.slides.size > 1) {
            delay(3500L)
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

        if (slide.array.isNotEmpty()) {
            ArrayTraceStage(array = slide.array, pointers = slide.pointers)
        }

        if (slide.grid != null && slide.grid.rows.isNotEmpty()) {
            GridTraceStage(grid = slide.grid)
        }

        if (slide.nodes.isNotEmpty()) {
            if (slide.edges.isNotEmpty()) {
                NodeEdgeCanvasStage(nodes = slide.nodes, edges = slide.edges)
            } else {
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
        } else if (slide.nodes.isEmpty() && slide.array.isEmpty() && slide.grid == null && slide.codeLine.isBlank()) {
            Text(
                text = "No extra details provided for this step.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            )
        }
    }
}

@Composable
private fun ArrayTraceStage(
    array: List<VisualArrayCell>,
    pointers: List<VisualArrayPointer>,
) {
    val semantic = LocalAtelierColors.current
    val ptrByIdx = pointers.groupBy { it.index }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        array.forEach { cell ->
            val cellBorder = when (cell.state) {
                "active", "swapped" -> semantic.signal
                "comparing" -> semantic.warningAmber
                "locked" -> semantic.errorCoral
                "done" -> semantic.telemetrySky
                else -> MaterialTheme.colorScheme.outlineVariant
            }
            val cellBg = when (cell.state) {
                "active", "swapped" -> semantic.quizSelectedSurface
                else -> MaterialTheme.colorScheme.surfaceVariant
            }
            val matchedPtrs = ptrByIdx[cell.index].orEmpty()
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                if (matchedPtrs.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(semantic.signal.copy(alpha = 0.16f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = matchedPtrs.joinToString(",") { it.name },
                            style = MonoTelemetryStyle,
                            color = semantic.signal,
                            maxLines = 1,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 44.dp, minHeight = 40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(cellBg)
                        .border(1.5.dp, cellBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = cell.value,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    text = "[${cell.index}]",
                    style = MonoTelemetryStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun GridTraceStage(grid: VisualGridTrace) {
    val semantic = LocalAtelierColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (grid.colHeaders.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (grid.rowHeaders.isNotEmpty()) {
                    Box(modifier = Modifier.width(42.dp))
                }
                grid.colHeaders.forEach { ch ->
                    Text(
                        text = ch,
                        style = MonoTelemetryStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(44.dp),
                    )
                }
            }
        }
        grid.rows.forEachIndexed { rIdx, row ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val rh = grid.rowHeaders.getOrNull(rIdx)
                if (rh != null) {
                    Text(
                        text = rh,
                        style = MonoTelemetryStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(42.dp),
                    )
                }
                row.forEach { cell ->
                    val borderColor = when (cell.state) {
                        "active" -> semantic.signal
                        "comparing" -> semantic.warningAmber
                        "locked" -> semantic.errorCoral
                        "done" -> semantic.telemetrySky
                        else -> MaterialTheme.colorScheme.outlineVariant
                    }
                    Box(
                        modifier = Modifier
                            .width(44.dp)
                            .defaultMinSize(minHeight = 32.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (cell.state == "active") semantic.quizSelectedSurface else MaterialTheme.colorScheme.surfaceVariant)
                            .border(1.dp, borderColor, RoundedCornerShape(6.dp))
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = cell.value,
                            style = MonoTelemetryStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NodeEdgeCanvasStage(
    nodes: List<VisualSlideNode>,
    edges: List<VisualSlideEdge>,
) {
    val semantic = LocalAtelierColors.current
    val idleLine = MaterialTheme.colorScheme.outlineVariant
    val activeLine = semantic.signal
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(210.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
    ) {
        val wPx = with(density) { maxWidth.toPx() }
        val hPx = with(density) { maxHeight.toPx() }
        val cx = wPx / 2f
        val cy = hPx / 2f
        val rx = (wPx * 0.34f).coerceAtLeast(40f)
        val ry = (hPx * 0.33f).coerceAtLeast(35f)

        val positions = remember(nodes, wPx, hPx) {
            nodes.mapIndexed { idx, node ->
                val angle = -PI / 2.0 + (2.0 * PI * idx / nodes.size.coerceAtLeast(1))
                val x = cx + (rx * cos(angle)).toFloat()
                val y = cy + (ry * sin(angle)).toFloat()
                node.id to Offset(x, y)
            }.toMap()
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            edges.forEach { edge ->
                val p1 = positions[edge.from] ?: return@forEach
                val p2 = positions[edge.to] ?: return@forEach
                val color = if (edge.active) activeLine else idleLine
                val stroke = if (edge.active) 4f else 2.2f
                drawLine(color = color, start = p1, end = p2, strokeWidth = stroke, cap = StrokeCap.Round)

                val angle = atan2((p2.y - p1.y).toDouble(), (p2.x - p1.x).toDouble())
                val tip = Offset(
                    x = p2.x - (18f * cos(angle)).toFloat(),
                    y = p2.y - (18f * sin(angle)).toFloat(),
                )
                val headLen = 11f
                drawLine(
                    color = color,
                    start = tip,
                    end = Offset(
                        tip.x - (headLen * cos(angle - 0.45)).toFloat(),
                        tip.y - (headLen * sin(angle - 0.45)).toFloat(),
                    ),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = color,
                    start = tip,
                    end = Offset(
                        tip.x - (headLen * cos(angle + 0.45)).toFloat(),
                        tip.y - (headLen * sin(angle + 0.45)).toFloat(),
                    ),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
        }

        val chipHalfW = with(density) { 42.dp.roundToPx() }
        val chipHalfH = with(density) { 18.dp.roundToPx() }
        nodes.forEach { node ->
            val pos = positions[node.id] ?: return@forEach
            Box(
                modifier = Modifier
                    .offset { IntOffset(pos.x.roundToInt() - chipHalfW, pos.y.roundToInt() - chipHalfH) },
            ) {
                AnimatedSlideNodeChip(node)
            }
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
