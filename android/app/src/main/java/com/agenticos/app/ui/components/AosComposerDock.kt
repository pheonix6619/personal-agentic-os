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
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.agenticos.app.R
import com.agenticos.app.domain.model.AttachmentItem
import com.agenticos.app.domain.model.SttSessionState
import com.agenticos.app.domain.model.TtsPlaybackState
import com.agenticos.app.ui.theme.LocalAtelierColors

@Composable
fun AosComposerDock(
    promptText: String,
    thinkingEnabled: Boolean,
    toolsEnabled: Boolean,
    supportsTools: Boolean = true,
    pendingImages: List<AttachmentItem>,
    isUploadingImage: Boolean,
    isStreaming: Boolean,
    hapticsEnabled: Boolean,
    onPromptChange: (String) -> Unit,
    onToggleThinking: () -> Unit,
    onToggleTools: () -> Unit,
    onOpenAttachments: () -> Unit,
    onRemoveImage: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    voiceSttState: SttSessionState = SttSessionState.IDLE,
    voiceTtsState: TtsPlaybackState = TtsPlaybackState.IDLE,
    partialTranscript: String = "",
    voiceLanguageLabel: String = "EN-IN",
    onStartVoice: () -> Unit = {},
    onStopVoice: () -> Unit = {},
    onCancelVoice: () -> Unit = {},
    onStopSpeaking: () -> Unit = {},
) {
    val semantic = LocalAtelierColors.current
    val view = LocalView.current
    val effectiveTools = toolsEnabled && supportsTools
    val canSend = !isStreaming && !isUploadingImage && (promptText.isNotBlank() || pendingImages.isNotEmpty())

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
            if (pendingImages.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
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

            if (voiceSttState == SttSessionState.LISTENING || voiceSttState == SttSessionState.PROCESSING) {
                Surface(
                    color = semantic.signal.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (voiceSttState == SttSessionState.LISTENING) semantic.errorCoral else semantic.signal),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (voiceSttState == SttSessionState.PROCESSING) {
                                    "${stringResource(R.string.voice_processing_label)} ($voiceLanguageLabel)"
                                } else {
                                    "${stringResource(R.string.voice_listening_label)} ($voiceLanguageLabel)"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = semantic.signal,
                            )
                            if (partialTranscript.isNotBlank()) {
                                Text(
                                    text = partialTranscript,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        TextButton(onClick = onCancelVoice) {
                            Text(stringResource(R.string.voice_cancel))
                        }
                        TextButton(onClick = onStopVoice) {
                            Text(stringResource(R.string.voice_done), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            } else if (voiceTtsState == TtsPlaybackState.SPEAKING) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.VolumeUp,
                                contentDescription = null,
                                tint = semantic.signal,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.voice_speaking_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        TextButton(onClick = onStopSpeaking) {
                            Text(stringResource(R.string.action_stop_speaking))
                        }
                    }
                }
            }

            val isActivelySpeaking = voiceSttState == SttSessionState.LISTENING || voiceSttState == SttSessionState.PROCESSING
            val livePromptPreview = if (isActivelySpeaking && partialTranscript.isNotBlank()) {
                if (promptText.isBlank()) partialTranscript else "${promptText.trimEnd()} $partialTranscript"
            } else {
                promptText
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (semantic.isDark) Color(0xFF151513) else Color(0xFFF3F3EE))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                BasicTextField(
                    value = livePromptPreview,
                    onValueChange = { next ->
                        if (!isActivelySpeaking) {
                            onPromptChange(next)
                        }
                    },
                    readOnly = isActivelySpeaking,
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
                        if (livePromptPreview.isEmpty()) {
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
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(contentAlignment = Alignment.TopEnd) {
                        IconButton(
                            onClick = {
                                view.triggerAosHaptic(hapticsEnabled)
                                onOpenAttachments()
                            },
                            enabled = !isUploadingImage && !isStreaming,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)),
                        ) {
                            if (isUploadingImage) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp),
                                    color = semantic.signal,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.AttachFile,
                                    contentDescription = "Attach files, photos, or camera",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        if (pendingImages.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(semantic.signal),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "${pendingImages.size}",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.Black,
                                )
                            }
                        }
                    }

                    ComposerControlPill(
                        label = "Think",
                        icon = Icons.Outlined.Psychology,
                        selected = thinkingEnabled,
                        enabled = !isStreaming,
                        activeColor = semantic.telemetrySky,
                        onClick = {
                            view.triggerAosHaptic(hapticsEnabled)
                            onToggleThinking()
                        },
                    )

                    ComposerControlPill(
                        label = "Tools",
                        icon = Icons.Outlined.Build,
                        selected = effectiveTools,
                        enabled = supportsTools && !isStreaming,
                        activeColor = semantic.signal,
                        onClick = {
                            view.triggerAosHaptic(hapticsEnabled)
                            onToggleTools()
                        },
                    )

                    val isListening = voiceSttState == SttSessionState.LISTENING || voiceSttState == SttSessionState.PROCESSING
                    IconButton(
                        onClick = {
                            view.triggerAosHaptic(hapticsEnabled)
                            if (isListening) onStopVoice() else onStartVoice()
                        },
                        enabled = !isStreaming,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                if (isListening) {
                                    semantic.errorCoral.copy(alpha = 0.18f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                }
                            ),
                    ) {
                        Icon(
                            imageVector = if (isListening) Icons.Rounded.Stop else Icons.Outlined.Mic,
                            contentDescription = stringResource(R.string.cd_voice_input),
                            tint = if (isListening) semantic.errorCoral else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp),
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

@Composable
private fun ComposerControlPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    enabled: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
) {
    Surface(
        color = if (selected) activeColor.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = CircleShape,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (selected) activeColor.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .defaultMinSize(minHeight = 36.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
