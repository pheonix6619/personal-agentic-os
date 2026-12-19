package com.agenticos.app.ui.components

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.agenticos.app.data.voice.SpeechScriptParser
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.agenticos.app.R
import com.agenticos.app.domain.model.DeliverableFile
import com.agenticos.app.domain.model.SlidesVisualizerBlock
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle

@Composable
fun AosRichMessageBody(
    contentText: String,
    hapticsEnabled: Boolean,
    reducedMotion: Boolean,
    onOpenFullscreenVisualizer: (title: String, html: String) -> Unit,
    modifier: Modifier = Modifier,
    originalUserPrompt: String? = null,
    isBusyStreaming: Boolean = false,
    onSubmitStructuredPrompt: (String, () -> Unit) -> Unit = { _, _ -> },
    onOpenFullscreenTable: (headers: List<String>, rows: List<List<String>>) -> Unit = { _, _ -> },
    onOpenFullscreenSlides: (SlidesVisualizerBlock) -> Unit = {},
) {
    val blocks = remember(contentText, isBusyStreaming) {
        MarkdownBlockParser.parse(contentText, isStreaming = isBusyStreaming)
    }
    val clipboard = LocalClipboard.current
    val view = LocalView.current

    SelectionContainer(modifier = modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            blocks.forEach { block ->
                when (block) {
                    is MarkdownBlock.Heading -> {
                        val style = when (block.level) {
                            1 -> MaterialTheme.typography.titleLarge
                            2 -> MaterialTheme.typography.titleMedium
                            else -> MaterialTheme.typography.titleSmall
                        }
                        Text(
                            text = formatInlineText(block.text),
                            style = style.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }

                    is MarkdownBlock.Paragraph -> {
                        Text(
                            text = formatInlineText(block.text),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }

                    is MarkdownBlock.BulletItem -> {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(start = 4.dp),
                        ) {
                            Text(
                                text = "•",
                                style = MaterialTheme.typography.bodyLarge,
                                color = LocalAtelierColors.current.signal,
                            )
                            Text(
                                text = formatInlineText(block.text),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                        }
                    }

                    is MarkdownBlock.TaskItem -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = if (block.checked) {
                                    Icons.Outlined.CheckBox
                                } else {
                                    Icons.Outlined.CheckBoxOutlineBlank
                                },
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = if (block.checked) {
                                    LocalAtelierColors.current.signal
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            Text(
                                text = formatInlineText(block.text),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                        }
                    }

                    is MarkdownBlock.Quote -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .defaultMinSize(minHeight = 20.dp)
                                    .background(LocalAtelierColors.current.telemetrySky),
                            )
                            Text(
                                text = formatInlineText(block.text),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    is MarkdownBlock.Table -> {
                        MarkdownTableBlock(
                            headers = block.headers,
                            rows = block.rows,
                            onCopyCsv = {
                                view.triggerAosHaptic(hapticsEnabled)
                                val csv = (listOf(block.headers) + block.rows)
                                    .joinToString("\n") { r -> r.joinToString(",") { cell -> "\"${cell.replace("\"", "\"\"")}\"" } }
                                clipboard.nativeClipboard.setPrimaryClip(ClipData.newPlainText("table.csv", csv))
                            },
                            onExpandFullscreen = { onOpenFullscreenTable(block.headers, block.rows) },
                        )
                    }

                    is MarkdownBlock.Code -> {
                        SunkenCodeBlock(
                            language = block.language,
                            code = block.code,
                            onCopy = {
                                view.triggerAosHaptic(hapticsEnabled)
                                clipboard.nativeClipboard.setPrimaryClip(ClipData.newPlainText("code", block.code))
                            },
                        )
                    }

                    is MarkdownBlock.MathBlock -> {
                        AosKaTeXMathBlock(latex = block.latex, closed = block.closed)
                    }

                    is MarkdownBlock.Visualizer -> {
                        if (block.closed) {
                            AosInlineVisualizerCard(
                                title = block.title,
                                htmlSource = block.htmlSource,
                                reducedMotion = reducedMotion,
                                hapticsEnabled = hapticsEnabled,
                                onExpandFullscreen = { onOpenFullscreenVisualizer(block.title, block.htmlSource) },
                            )
                        } else {
                            PendingArtifactPlaceholder("Preparing visual artifact…")
                        }
                    }

                    is MarkdownBlock.Quiz -> {
                        InteractiveQuizCard(
                            quiz = block.quiz,
                            hapticsEnabled = hapticsEnabled,
                            onSendStructuredSubmission = { prompt -> onSubmitStructuredPrompt(prompt) {} },
                        )
                    }

                    is MarkdownBlock.FillBlank -> {
                        InteractiveFillBlankCard(
                            block = block.block,
                            hapticsEnabled = hapticsEnabled,
                            onSendStructuredSubmission = { prompt -> onSubmitStructuredPrompt(prompt) {} },
                        )
                    }

                    is MarkdownBlock.SurveyForm -> {
                        InteractiveSurveyFormCard(
                            form = block.form,
                            originalUserPrompt = originalUserPrompt,
                            isBusyStreaming = isBusyStreaming,
                            hapticsEnabled = hapticsEnabled,
                            onSubmitForm = onSubmitStructuredPrompt,
                        )
                    }

                    is MarkdownBlock.SlidesVisualizer -> {
                        InteractiveSlidesCard(
                            block = block.block,
                            reducedMotion = reducedMotion,
                            hapticsEnabled = hapticsEnabled,
                            onExpandFullscreen = { onOpenFullscreenSlides(block.block) },
                        )
                    }

                    is MarkdownBlock.Chart -> {
                        AosCanvasChartCard(
                            chart = block.block,
                            rawSource = block.rawSource,
                        )
                    }

                    is MarkdownBlock.Mermaid -> {
                        if (block.closed) {
                            AosMermaidDiagramCard(
                                diagram = block.diagram,
                                hapticsEnabled = hapticsEnabled,
                                title = block.title,
                            )
                        } else {
                            PendingArtifactPlaceholder("Rendering Mermaid diagram…")
                        }
                    }

                    is MarkdownBlock.PendingStructuredArtifact -> {
                        PendingArtifactPlaceholder(block.kindLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun SunkenCodeBlock(
    language: String,
    code: String,
    onCopy: () -> Unit,
) {
    val semantic = LocalAtelierColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(semantic.codeWell),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = language.ifBlank { "code" },
                style = MonoTelemetryStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(
                onClick = onCopy,
                modifier = Modifier.defaultMinSize(minHeight = 36.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = " ${stringResource(R.string.action_copy)}",
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        Text(
            text = code,
            style = MonoTelemetryStyle,
            color = semantic.codeText,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
        )
    }
}

@Composable
private fun MarkdownTableBlock(
    headers: List<String>,
    rows: List<List<String>>,
    onCopyCsv: () -> Unit,
    onExpandFullscreen: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Table · ${headers.size}x${rows.size}",
                style = MonoTelemetryStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCopyCsv, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy CSV", modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = onExpandFullscreen, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.Fullscreen, contentDescription = "Fullscreen table", modifier = Modifier.size(18.dp))
                }
            }
        }
        val colWidths = remember(headers, rows) {
            headers.indices.map { colIdx ->
                val headerLen = headers[colIdx].length
                val maxCellLen = rows.maxOfOrNull { r -> r.getOrElse(colIdx) { "" }.length } ?: 0
                (maxOf(headerLen, maxCellLen) * 8 + 28).coerceIn(68, 224).dp
            }
        }
        val numericCols = remember(headers, rows) {
            val numRegex = Regex("^[+-]?[$₹€£]?\\s*\\d[\\d,.\\s]*(?:[%xX]|ms|s|MB|GB|KB|B)?$")
            headers.indices.map { colIdx ->
                val vals = rows.mapNotNull { r -> r.getOrNull(colIdx)?.trim()?.takeIf { it.isNotEmpty() } }
                vals.isNotEmpty() && vals.all { numRegex.matches(it) }
            }
        }
        Column(modifier = Modifier.horizontalScroll(rememberScrollState())) {
            Row(modifier = Modifier.padding(vertical = 6.dp)) {
                headers.forEachIndexed { colIdx, header ->
                    Text(
                        text = formatInlineText(header),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = if (numericCols.getOrElse(colIdx) { false }) TextAlign.End else TextAlign.Start,
                        modifier = Modifier
                            .width(colWidths.getOrElse(colIdx) { 120.dp })
                            .padding(horizontal = 8.dp),
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            rows.forEachIndexed { rIdx, row ->
                Row(
                    modifier = Modifier
                        .background(
                            if (rIdx % 2 == 1) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                            else androidx.compose.ui.graphics.Color.Transparent
                        )
                        .padding(vertical = 6.dp),
                ) {
                    headers.indices.forEach { idx ->
                        val isNum = numericCols.getOrElse(idx) { false }
                        Text(
                            text = formatInlineText(row.getOrElse(idx) { "" }),
                            style = if (isNum) {
                                MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
                            } else {
                                MaterialTheme.typography.bodySmall
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = if (isNum) TextAlign.End else TextAlign.Start,
                            modifier = Modifier
                                .width(colWidths.getOrElse(idx) { 120.dp })
                                .padding(horizontal = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FullscreenTableDialog(
    headers: List<String>,
    rows: List<List<String>>,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboard.current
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
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Close table")
                        }
                        Text(
                            text = "Table (${headers.size} cols · ${rows.size} rows)",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                val csv = (listOf(headers) + rows)
                                    .joinToString("\n") { r -> r.joinToString(",") { "\"${it.replace("\"", "\"\"")}\"" } }
                                clipboard.nativeClipboard.setPrimaryClip(ClipData.newPlainText("table.csv", csv))
                            },
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" CSV")
                        }
                    }
                }
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState())
                    .padding(14.dp),
            ) {
                Row(
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(vertical = 10.dp),
                ) {
                    headers.forEach { header ->
                        Text(
                            text = formatInlineText(header),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .width(176.dp)
                                .padding(horizontal = 10.dp),
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                rows.forEachIndexed { rIdx, row ->
                    Row(
                        modifier = Modifier
                            .background(
                                if (rIdx % 2 == 1) MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
                                else MaterialTheme.colorScheme.background
                            )
                            .padding(vertical = 9.dp),
                    ) {
                        headers.indices.forEach { idx ->
                            Text(
                                text = formatInlineText(row.getOrElse(idx) { "" }),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .width(176.dp)
                                    .padding(horizontal = 10.dp),
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            }
        }
    }
}

@Composable
fun AosInlineFilePill(
    file: DeliverableFile,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Description,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.filename,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = formatByteSize(file.byteSize),
                    style = MonoTelemetryStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(
                onClick = onDownload,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Download,
                    contentDescription = stringResource(R.string.action_download),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

fun formatByteSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024f * 1024f))
    bytes >= 1024 -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024f)
    else -> "$bytes B"
}

@Composable
private fun PendingArtifactPlaceholder(label: String) {
    val semantic = LocalAtelierColors.current
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CircularProgressIndicator(strokeWidth = 2.dp, color = semantic.signal, modifier = Modifier.size(16.dp))
            Text(text = label, style = MonoTelemetryStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun formatInlineText(rawText: String): AnnotatedString {
    val codeBg = LocalAtelierColors.current.codeWell
    return remember(rawText, codeBg) {
        val displayReady = SpeechScriptParser.stripMarkupForDisplay(rawText)
        val text = MathTextFormatter.formatInlineLatex(displayReady)
        buildInlineAnnotatedString(text, codeBg)
    }
}

private fun buildInlineAnnotatedString(text: String, codeBg: androidx.compose.ui.graphics.Color): AnnotatedString {
    return buildAnnotatedString {
        var idx = 0
        while (idx < text.length) {
            if (text[idx] == '`') {
                val end = text.indexOf('`', idx + 1)
                if (end > idx) {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = codeBg,
                        )
                    ) {
                        append(text.substring(idx + 1, end))
                    }
                    idx = end + 1
                    continue
                }
            }
            if (text.startsWith("**", idx)) {
                val end = text.indexOf("**", idx + 2)
                if (end > idx + 1) {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                        append(text.substring(idx + 2, end))
                    }
                    idx = end + 2
                    continue
                }
            }
            if (text[idx] == '*' && (idx == 0 || text[idx - 1] != '\\')) {
                val nextIdx = idx + 1
                if (nextIdx < text.length && !text[nextIdx].isWhitespace() && text[nextIdx] != '*') {
                    val end = text.indexOf('*', nextIdx)
                    if (end > nextIdx && !text[end - 1].isWhitespace() && '\n' !in text.substring(nextIdx, end)) {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                            append(text.substring(nextIdx, end))
                        }
                        idx = end + 1
                        continue
                    }
                }
            }
            append(text[idx])
            idx++
        }
    }
}
