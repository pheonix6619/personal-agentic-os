package com.agenticos.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.agenticos.app.R
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle

@Composable
fun KernelMarkIcon(
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
) {
    val semantic = LocalAtelierColors.current
    val signalColor = semantic.signal
    Box(
        modifier = modifier
            .size(size)
            .then(
                if (!semantic.isDark) {
                    Modifier
                        .clip(RoundedCornerShape(size * 0.28f))
                        .background(Color(0xFF1C1C1E))
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size * 0.88f)) {
            val stroke = this.size.minDimension * 0.135f
            val cx = this.size.width * 0.16f
            val eyeY = this.size.height * 0.50f
            val step = this.size.minDimension * 0.21f
            drawLine(
                signalColor,
                Offset(cx, eyeY - step * 0.85f),
                Offset(cx + step * 1.05f, eyeY),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawLine(
                signalColor,
                Offset(cx + step * 1.05f, eyeY),
                Offset(cx, eyeY + step * 0.85f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawLine(
                Color.White,
                Offset(cx + step * 1.95f, eyeY),
                Offset(cx + step * 3.10f, eyeY),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
fun AosTopAppBar(
    modelLabel: String,
    latencyMs: Int?,
    memoryCount: Int,
    onOpenDrawer: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenFiles: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalAtelierColors.current
    val circleBorder = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(58.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onOpenDrawer),
            contentAlignment = Alignment.Center,
        ) {
            KernelMarkIcon(size = 30.dp)
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = CircleShape,
                border = circleBorder,
                modifier = Modifier
                    .defaultMinSize(minHeight = 40.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onOpenModels),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(semantic.signal),
                    )
                    Text(
                        text = modelLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (latencyMs != null) {
                        Text(
                            text = "${latencyMs} ms",
                            style = MonoTelemetryStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(contentAlignment = Alignment.TopEnd) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = CircleShape,
                    border = circleBorder,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onOpenMemory),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Storage,
                            contentDescription = stringResource(R.string.cd_memory_sheet),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                if (memoryCount > 0) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(semantic.signal)
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = memoryCount.toString(),
                            style = MonoTelemetryStyle,
                            color = MaterialTheme.colorScheme.onSecondary,
                        )
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = CircleShape,
                border = circleBorder,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onOpenFiles),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Folder,
                        contentDescription = stringResource(R.string.cd_files_sheet),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun AosErrorBanner(
    message: String?,
    canResend: Boolean,
    reducedMotion: Boolean,
    onDismiss: () -> Unit,
    onResend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalAtelierColors.current
    AnimatedVisibility(
        visible = !message.isNullOrBlank(),
        enter = if (reducedMotion) fadeIn(tween(1)) else fadeIn(tween(180)) + slideInVertically { -it / 2 },
        exit = if (reducedMotion) fadeOut(tween(1)) else fadeOut(tween(140)) + slideOutVertically { -it / 2 },
        modifier = modifier,
    ) {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(48.dp)
                        .background(semantic.errorCoral),
                )
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = semantic.errorCoral,
                    modifier = Modifier
                        .padding(start = 12.dp)
                        .size(18.dp),
                )
                Text(
                    text = message.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                )
                TextButton(
                    onClick = onDismiss,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                ) {
                    Text(
                        text = stringResource(R.string.action_dismiss),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
                if (canResend) {
                    Button(
                        onClick = onResend,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier
                            .padding(end = 10.dp)
                            .defaultMinSize(minHeight = 36.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.action_resend),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AosAcousticWave(
    reducedMotion: Boolean,
    color: Color = LocalAtelierColors.current.signal,
    modifier: Modifier = Modifier,
) {
    if (reducedMotion) {
        Box(
            modifier = modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        return
    }
    val transition = rememberInfiniteTransition(label = "wave")
    val bars = listOf(0, 140, 280).map { delayMs ->
        transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 520, delayMillis = delayMs, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "bar_$delayMs",
        )
    }
    Row(
        modifier = modifier.height(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        bars.forEach { state ->
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .graphicsLayer { scaleY = state.value }
                    .clip(CircleShape)
                    .background(color),
            )
        }
    }
}

@Composable
fun AosSkeletonBlock(
    reducedMotion: Boolean,
    height: Dp = 56.dp,
    modifier: Modifier = Modifier,
) {
    val alpha = if (reducedMotion) {
        0.55f
    } else {
        val transition = rememberInfiniteTransition(label = "skeleton")
        val anim by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.72f,
            animationSpec = infiniteRepeatable(
                animation = tween(900),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "skeleton_alpha",
        )
        anim
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .graphicsLayer { this.alpha = alpha }
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    )
}

/**
 * Prevents Compose from auto-focusing or restoring focus onto an input field during drawer/screen transitions.
 * Focus is allowed strictly when the user directly taps the field, and clears immediately once focus leaves.
 */
fun Modifier.tapOnlyFocus(enabled: Boolean = true): Modifier = composed {
    var allowFocus by remember { mutableStateOf(false) }
    var isFocusedNow by remember { mutableStateOf(false) }

    LaunchedEffect(enabled) {
        if (!enabled) {
            allowFocus = false
        }
    }
    LaunchedEffect(allowFocus) {
        if (allowFocus) {
            kotlinx.coroutines.delay(450L)
            if (!isFocusedNow) {
                allowFocus = false
            }
        }
    }

    this
        .pointerInput(enabled) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (enabled && event.type == PointerEventType.Press) {
                        allowFocus = true
                    }
                }
            }
        }
        .onFocusChanged { state ->
            isFocusedNow = state.isFocused
            if (!state.isFocused) {
                allowFocus = false
            }
        }
        .focusProperties {
            canFocus = enabled && allowFocus
        }
}
