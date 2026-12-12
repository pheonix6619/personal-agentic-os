package com.agenticos.app.ui.screens.sheets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.agenticos.app.R
import com.agenticos.app.domain.model.DeliverableFile
import com.agenticos.app.domain.model.PendingApproval
import com.agenticos.app.ui.components.formatByteSize
import com.agenticos.app.ui.screens.workspace.FilesFilterTab
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle
import java.time.Duration
import java.time.Instant

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesBottomSheet(
    deliverables: List<DeliverableFile>,
    workspaceFiles: List<DeliverableFile>,
    activeFilter: FilesFilterTab,
    isDownloading: Boolean,
    onSelectFilter: (FilesFilterTab) -> Unit,
    onSave: (DeliverableFile) -> Unit,
    onOpen: (DeliverableFile) -> Unit,
    onShare: (DeliverableFile) -> Unit,
    onDismiss: () -> Unit,
) {
    val semantic = LocalAtelierColors.current
    val visibleItems = when (activeFilter) {
        FilesFilterTab.ALL -> (deliverables + workspaceFiles).distinctBy { it.downloadUrl }
        FilesFilterTab.DELIVERABLES -> deliverables
        FilesFilterTab.WORKSPACE -> workspaceFiles
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.title_files),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.action_dismiss))
                }
            }

            if (isDownloading) {
                LinearProgressIndicator(
                    color = semantic.signal,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            val tabs = listOf(
                FilesFilterTab.ALL to stringResource(R.string.filter_all_files),
                FilesFilterTab.DELIVERABLES to stringResource(R.string.filter_deliverables),
                FilesFilterTab.WORKSPACE to stringResource(R.string.filter_workspace),
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                tabs.forEachIndexed { idx, (tab, label) ->
                    SegmentedButton(
                        selected = activeFilter == tab,
                        onClick = { onSelectFilter(tab) },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = tabs.size),
                    ) {
                        Text(label, maxLines = 1)
                    }
                }
            }

            if (visibleItems.isEmpty()) {
                Text(
                    text = stringResource(R.string.empty_files),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 18.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                ) {
                    items(visibleItems, key = { it.downloadUrl }) { file ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = file.filename,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = formatFileSubtitle(file),
                                    style = MonoTelemetryStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = { onSave(file) },
                                modifier = Modifier.size(44.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Download,
                                    contentDescription = stringResource(R.string.action_download),
                                    tint = semantic.signal,
                                )
                            }
                            IconButton(
                                onClick = { onOpen(file) },
                                modifier = Modifier.size(44.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.OpenInNew,
                                    contentDescription = stringResource(R.string.action_open),
                                )
                            }
                            IconButton(
                                onClick = { onShare(file) },
                                modifier = Modifier.size(44.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Share,
                                    contentDescription = stringResource(R.string.action_share),
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}

@Composable
fun Tier3ApprovalDialog(
    approval: PendingApproval,
    onDeny: () -> Unit,
    onApprove: () -> Unit,
) {
    val semantic = LocalAtelierColors.current

    Dialog(onDismissRequest = onDeny) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.5.dp, semantic.warningAmber),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = semantic.warningAmber,
                        modifier = Modifier.size(24.dp),
                    )
                    Text(
                        text = stringResource(R.string.title_approval),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(semantic.codeWell)
                        .horizontalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Tool: ${approval.toolName}",
                        style = MonoTelemetryStyle,
                        color = semantic.warningAmber,
                    )
                    Text(
                        text = approval.argsJson,
                        style = MonoTelemetryStyle,
                        color = semantic.codeText,
                    )
                }

                Text(
                    text = stringResource(R.string.subtitle_approval),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onDeny,
                        border = BorderStroke(1.dp, semantic.errorCoral),
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.action_deny),
                            color = semantic.errorCoral,
                        )
                    }
                    Button(
                        onClick = onApprove,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(stringResource(R.string.action_approve_run))
                    }
                }
            }
        }
    }
}

private fun formatFileSubtitle(file: DeliverableFile): String {
    val base = "${formatByteSize(file.byteSize)} · ${file.source}"
    val rawExp = file.expiresAt?.takeIf { it.isNotBlank() } ?: return base
    val expInstant = runCatching { Instant.parse(rawExp) }.getOrNull() ?: return base
    val remaining = Duration.between(Instant.now(), expInstant)
    val label = when {
        remaining.isNegative || remaining.isZero -> "expiring soon"
        remaining.toHours() >= 1 -> "expires in ${remaining.toHours()}h"
        else -> "expires in ${remaining.toMinutes().coerceAtLeast(1)}m"
    }
    return "$base · $label"
}
