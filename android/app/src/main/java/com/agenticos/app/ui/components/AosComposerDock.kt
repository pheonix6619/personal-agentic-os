package com.agenticos.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.agenticos.app.R
import com.agenticos.app.domain.model.AttachmentItem
import com.agenticos.app.ui.theme.LocalAtelierColors

@Composable
fun AosComposerDock(
    promptText: String,
    agentMode: Boolean,
    supportsVision: Boolean = true,
    supportsTools: Boolean = true,
    pendingImages: List<AttachmentItem>,
    quizAttachmentSummary: String?,
    isUploadingImage: Boolean,
    isStreaming: Boolean,
    hapticsEnabled: Boolean,
    onPromptChange: (String) -> Unit,
    onToggleAgentMode: () -> Unit,
    onCameraClick: () -> Unit,
    onGalleryClick: () -> Unit,
    onAttachPdfClick: () -> Unit = {},
    onRemoveImage: (String) -> Unit,
    onClearQuizAttachment: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalAtelierColors.current
    val view = LocalView.current
    val effectiveAgentMode = agentMode && supportsTools
    val canSend = !isStreaming && !isUploadingImage && (promptText.isNotBlank() || pendingImages.isNotEmpty() || !quizAttachmentSummary.isNullOrBlank())

    Surface(
        color = if (semantic.isDark) Color(0xFF1F1F1C) else Color(0xFFFFFFFF),
        shape = RoundedCornerShape(24.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        tonalElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!quizAttachmentSummary.isNullOrBlank() || pendingImages.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!quizAttachmentSummary.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = quizAttachmentSummary,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = semantic.signal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                IconButton(
                                    onClick = onClearQuizAttachment,
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = stringResource(R.string.action_remove),
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                        }
                    }

                    pendingImages.forEach { img ->
                        if (img.mimeType.equals("application/pdf", ignoreCase = true) || img.filename.endsWith(".pdf", true)) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Description,
                                        contentDescription = null,
                                        tint = semantic.signal,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = img.filename,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    IconButton(
                                        onClick = { onRemoveImage(img.id) },
                                        modifier = Modifier.size(24.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Close,
                                            contentDescription = stringResource(R.string.action_remove),
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                            }
                        } else {
                            Box(modifier = Modifier.size(52.dp)) {
                                AsyncImage(
                                    model = img.localUri ?: img.url,
                                    contentDescription = img.filename,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(RoundedCornerShape(10.dp)),
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.background.copy(alpha = 0.85f))
                                        .clickable { onRemoveImage(img.id) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = stringResource(R.string.action_remove),
                                        modifier = Modifier.size(12.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (semantic.isDark) Color(0xFF151513) else Color(0xFFF3F3EE))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                BasicTextField(
                    value = promptText,
                    onValueChange = onPromptChange,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(semantic.signal),
                    maxLines = 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 24.dp)
                        .tapOnlyFocus(),
                    decorationBox = { innerTextField ->
                        if (promptText.isEmpty()) {
                            Text(
                                text = stringResource(R.string.composer_hint),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        innerTextField()
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val chatGreenContainer = lerp(Color(0xFF09090B), semantic.signal, 0.42f)
                    val chatGreenBorder = semantic.signal
                    val chatGreenDot = semantic.uiHeading
                    Surface(
                        color = if (effectiveAgentMode) semantic.agentContainer else chatGreenContainer,
                        shape = CircleShape,
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (effectiveAgentMode) semantic.agentBorder else chatGreenBorder,
                        ),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .alpha(if (supportsTools) 1f else 0.78f)
                            .clip(CircleShape)
                            .clickable(enabled = supportsTools) {
                                view.triggerAosHaptic(hapticsEnabled)
                                onToggleAgentMode()
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (effectiveAgentMode) Color.White else chatGreenDot
                                    ),
                            )
                            Text(
                                text = stringResource(if (effectiveAgentMode) R.string.mode_agent else R.string.mode_chat),
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                            )
                        }
                    }

                    val visionEnabled = supportsVision && !isUploadingImage && !isStreaming
                    IconButton(
                        onClick = onCameraClick,
                        enabled = visionEnabled,
                        modifier = Modifier
                            .size(44.dp)
                            .alpha(if (supportsVision) 1f else 0.34f),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CameraAlt,
                            contentDescription = stringResource(R.string.cd_camera),
                            tint = if (supportsVision) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    IconButton(
                        onClick = onGalleryClick,
                        enabled = visionEnabled,
                        modifier = Modifier
                            .size(44.dp)
                            .alpha(if (supportsVision) 1f else 0.34f),
                    ) {
                        if (isUploadingImage) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp),
                                color = semantic.signal,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.PhotoLibrary,
                                contentDescription = stringResource(R.string.cd_gallery),
                                tint = if (supportsVision) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    IconButton(
                        onClick = onAttachPdfClick,
                        enabled = !isUploadingImage && !isStreaming,
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AttachFile,
                            contentDescription = stringResource(R.string.cd_attach_pdf),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                IconButton(
                    onClick = {
                        view.triggerAosHaptic(hapticsEnabled, strong = true)
                        if (isStreaming) onStop() else if (canSend) onSend()
                    },
                    enabled = isStreaming || canSend,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            if (isStreaming) {
                                MaterialTheme.colorScheme.errorContainer
                            } else if (canSend) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ),
                ) {
                    Icon(
                        imageVector = if (isStreaming) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.Send,
                        contentDescription = stringResource(if (isStreaming) R.string.cd_stop else R.string.cd_send),
                        tint = if (isStreaming) {
                            semantic.errorCoral
                        } else if (canSend) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
