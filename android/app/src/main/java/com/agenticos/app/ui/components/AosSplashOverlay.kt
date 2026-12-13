package com.agenticos.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle
import kotlinx.coroutines.delay

/**
 * Lightweight animated Kernel Splash Overlay (<650ms total) aligned with the
 * existing geometric launcher icon (#0F0F0E canvas, #F4F1EA frame, #34D399 chevron).
 */
@Composable
fun AosSplashOverlay(
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    var visible by remember { mutableStateOf(!reducedMotion) }
    var animateIn by remember { mutableStateOf(false) }

    val progress by animateFloatAsState(
        targetValue = if (animateIn) 1f else 0f,
        animationSpec = tween(durationMillis = if (reducedMotion) 1 else 420, easing = FastOutSlowInEasing),
        label = "splashReveal",
    )

    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            visible = false
            return@LaunchedEffect
        }
        animateIn = true
        delay(560)
        visible = false
    }

    AnimatedVisibility(
        visible = visible,
        exit = fadeOut(tween(180)),
        modifier = modifier,
    ) {
        val frameColor = MaterialTheme.colorScheme.onBackground
        val signalColor = LocalAtelierColors.current.signal
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Canvas(modifier = Modifier.size(72.dp)) {
                    val stroke = size.minDimension * 0.085f
                    val inset = stroke * 1.4f
                    drawRoundRect(
                        color = frameColor.copy(alpha = 0.25f + 0.75f * progress),
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - inset * 2, size.height - inset * 2),
                        cornerRadius = CornerRadius(size.minDimension * 0.22f),
                        style = Stroke(width = stroke),
                    )
                    val cx = size.width * 0.27f
                    val eyeY = size.height * 0.46f
                    val step = size.minDimension * 0.14f
                    val chevronP = (progress * 1.25f).coerceIn(0f, 1f)
                    drawLine(
                        color = signalColor,
                        start = Offset(cx, eyeY - step * 0.85f),
                        end = Offset(
                            cx + step * 1.05f * chevronP,
                            (eyeY - step * 0.85f) + step * 0.85f * chevronP,
                        ),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                    if (progress > 0.35f) {
                        val legP = ((progress - 0.35f) / 0.65f).coerceIn(0f, 1f)
                        drawLine(
                            color = signalColor,
                            start = Offset(cx + step * 1.05f, eyeY),
                            end = Offset(
                                cx + step * 1.05f * (1f - legP),
                                eyeY + step * 0.85f * legP,
                            ),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round,
                        )
                    }
                    if (progress > 0.55f) {
                        val barP = ((progress - 0.55f) / 0.45f).coerceIn(0f, 1f)
                        drawLine(
                            color = frameColor,
                            start = Offset(cx + step * 2.1f, eyeY),
                            end = Offset(cx + step * (2.1f + 1.15f * barP), eyeY),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round,
                        )
                    }
                }
                Text(
                    text = "PERSONAL AGENTIC OS",
                    style = MonoTelemetryStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = progress),
                )
            }
        }
    }
}
