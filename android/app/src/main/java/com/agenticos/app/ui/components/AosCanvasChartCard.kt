package com.agenticos.app.ui.components

import android.content.ClipData
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.agenticos.app.domain.model.ChartBlock
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AosCanvasChartCard(
    chart: ChartBlock,
    modifier: Modifier = Modifier,
    rawSource: String = "",
) {
    val semantic = LocalAtelierColors.current
    val clipboard = LocalClipboard.current
    var copiedSource by remember(chart.id) { mutableStateOf(false) }
    LaunchedEffect(copiedSource) {
        if (copiedSource) {
            kotlinx.coroutines.delay(1800L)
            copiedSource = false
        }
    }
    val palette = remember(semantic) {
        listOf(
            semantic.signal,
            semantic.telemetrySky,
            semantic.warningAmber,
            Color(0xFFA855F7),
            semantic.errorCoral,
            Color(0xFF14B8A6),
        )
    }
    var selectedIdx by remember(chart.id) { mutableIntStateOf(0) }
    val safeSelectedIdx = selectedIdx.coerceIn(0, (chart.labels.size - 1).coerceAtLeast(0))
    val kind = chart.type.lowercase()
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    val surfaceBg = MaterialTheme.colorScheme.surface

    Surface(
        color = semantic.codeWell,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = chart.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (rawSource.isNotBlank()) {
                        TextButton(
                            onClick = {
                                runCatching {
                                    clipboard.nativeClipboard.setPrimaryClip(ClipData.newPlainText("chart_source", rawSource))
                                }.onSuccess { copiedSource = true }
                            },
                        ) {
                            Icon(
                                imageVector = if (copiedSource) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                                contentDescription = "Copy chart source",
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = if (copiedSource) " Copied" else " Source",
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(semantic.quizSelectedSurface)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = kind.uppercase(),
                            style = MonoTelemetryStyle,
                            color = semantic.signal,
                        )
                    }
                }
            }

            if (kind == "pie" || kind == "donut") {
                val values = chart.series.firstOrNull()?.values.orEmpty()
                val total = values.sumOf { abs(it) }.takeIf { it > 0.0 } ?: 1.0
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.size(164.dp)) {
                        var startAngle = -90f
                        values.forEachIndexed { idx, v ->
                            val sweep = ((abs(v) / total) * 360.0).toFloat()
                            val col = palette[idx % palette.size]
                            val pad = if (idx == safeSelectedIdx && values.size > 1) 6f else 0f
                            drawArc(
                                color = col,
                                startAngle = startAngle,
                                sweepAngle = (sweep - 1.5f).coerceAtLeast(1f),
                                useCenter = true,
                                topLeft = Offset(pad, pad),
                                size = Size(size.width - pad * 2f, size.height - pad * 2f),
                            )
                            startAngle += sweep
                        }
                        if (kind == "donut") {
                            drawCircle(
                                color = surfaceBg,
                                radius = size.minDimension * 0.28f,
                            )
                        }
                    }
                }
            } else {
                val allVals = chart.series.flatMap { it.values }
                val rawMax = (allVals.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
                val maxLabel = formatChartNum(rawMax)
                val midLabel = formatChartNum(rawMax / 2.0)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.height(170.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.End,
                    ) {
                        Text(maxLabel, style = MonoTelemetryStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(midLabel, style = MonoTelemetryStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("0", style = MonoTelemetryStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Canvas(
                        modifier = Modifier
                            .weight(1f)
                            .height(170.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(surfaceBg.copy(alpha = 0.65f))
                            .padding(horizontal = 10.dp, vertical = 12.dp),
                    ) {
                        val h = size.height
                        val w = size.width
                        for (g in 0..2) {
                            val gy = h * (g / 2f)
                            drawLine(gridColor, start = Offset(0f, gy), end = Offset(w, gy), strokeWidth = 1.5f)
                        }
                        val nCats = chart.labels.size.coerceAtLeast(1)
                        val groupW = w / nCats
                        if (kind == "line") {
                            chart.series.forEachIndexed { sIdx, s ->
                                val col = palette[sIdx % palette.size]
                                val path = Path()
                                val pts = s.values.take(nCats).mapIndexed { cIdx, v ->
                                    val x = groupW * (cIdx + 0.5f)
                                    val ratio = (v / rawMax).toFloat().coerceIn(0f, 1f)
                                    val y = h - (ratio * h)
                                    Offset(x, y)
                                }
                                pts.forEachIndexed { idx, p ->
                                    if (idx == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                                }
                                drawPath(
                                    path = path,
                                    color = col,
                                    style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                                )
                                pts.forEachIndexed { idx, p ->
                                    drawCircle(color = col, radius = if (idx == safeSelectedIdx) 8f else 5f, center = p)
                                }
                            }
                        } else {
                            val nSeries = chart.series.size.coerceAtLeast(1)
                            val slotW = (groupW * 0.72f) / nSeries
                            chart.series.forEachIndexed { sIdx, s ->
                                val col = palette[sIdx % palette.size]
                                s.values.take(nCats).forEachIndexed { cIdx, v ->
                                    val barH = ((v / rawMax).toFloat().coerceIn(0f, 1f)) * h
                                    val left = cIdx * groupW + (groupW * 0.14f) + (sIdx * slotW)
                                    drawRoundRect(
                                        color = if (cIdx == safeSelectedIdx) col else col.copy(alpha = 0.85f),
                                        topLeft = Offset(left, h - barH),
                                        size = Size((slotW - 3f).coerceAtLeast(4f), barH.coerceAtLeast(2f)),
                                        cornerRadius = CornerRadius(4f, 4f),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (chart.labels.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    chart.labels.forEachIndexed { idx, label ->
                        val active = idx == safeSelectedIdx
                        val valSummary = if (kind == "pie" || kind == "donut") {
                            val v = chart.series.firstOrNull()?.values?.getOrNull(idx)
                            val tot = chart.series.firstOrNull()?.values?.sumOf { abs(it) }?.takeIf { it > 0.0 } ?: 1.0
                            if (v != null) "$label: ${formatChartNum(v)} (${((abs(v) / tot) * 100).roundToInt()}%)" else label
                        } else {
                            val v = chart.series.mapNotNull { it.values.getOrNull(idx) }.joinToString("/") { formatChartNum(it) }
                            if (v.isNotEmpty()) "$label: $v" else label
                        }
                        val chipDotColor = palette[idx % palette.size]
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) semantic.quizSelectedSurface else surfaceBg)
                                .clickable { selectedIdx = idx }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            if (kind == "pie" || kind == "donut") {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(chipDotColor),
                                )
                            }
                            Text(
                                text = valSummary,
                                style = MonoTelemetryStyle.copy(
                                    fontFeatureSettings = "tnum",
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (active) semantic.signal else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (chart.series.size > 1 && kind != "pie" && kind != "donut") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    chart.series.forEachIndexed { idx, s ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(palette[idx % palette.size]),
                            )
                            Text(
                                text = s.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatChartNum(v: Double): String {
    val rounded = v.roundToInt().toDouble()
    return if (abs(v - rounded) < 0.001) rounded.toInt().toString() else String.format(java.util.Locale.US, "%.1f", v)
}
