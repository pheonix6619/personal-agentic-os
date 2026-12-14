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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle
import kotlinx.coroutines.delay

/**
 * Lightweight animated Buddy Splash Overlay (~1.1s total, +20% paced reveal)
 * aligned with the borderless `>-` mark (> active personality accent, - pure #FFFFFF).
 */
@Composable
fun AosSplashOverlay(
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    var visible by remember { mutableStateOf(true) }
    var animateIn by remember { mutableStateOf(false) }

    val progress by animateFloatAsState(
        targetValue = if (animateIn) 1f else 0f,
        animationSpec = tween(durationMillis = if (reducedMotion) 260 else 520, easing = FastOutSlowInEasing),
        label = "splashReveal",
    )

    LaunchedEffect(reducedMotion) {
        animateIn = true
        delay(if (reducedMotion) 460L else 680L)
        visible = false
    }

    AnimatedVisibility(
        visible = visible,
        exit = fadeOut(tween(if (reducedMotion) 180 else 220)),
        modifier = modifier,
    ) {
        val semantic = LocalAtelierColors.current
        val signalColor = semantic.signal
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
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .graphicsLayer { alpha = 0.2f + 0.8f * progress }
                        .then(
                            if (!semantic.isDark) {
                                Modifier
                                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
                                    .background(Color(0xFF1C1C1E))
                            } else {
                                Modifier
                            }
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.size(64.dp)) {
                        val stroke = size.minDimension * 0.115f
                        val cx = size.width * 0.22f
                        val eyeY = size.height * 0.50f
                        val step = size.minDimension * 0.17f
                        val chevronP = (progress * 1.25f).coerceIn(0f, 1f)
                        drawLine(
                            color = signalColor,
                            start = Offset(cx, eyeY - step * 0.9f),
                            end = Offset(
                                cx + step * 1.15f * chevronP,
                                (eyeY - step * 0.9f) + step * 0.9f * chevronP,
                            ),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round,
                        )
                        if (progress > 0.35f) {
                            val legP = ((progress - 0.35f) / 0.65f).coerceIn(0f, 1f)
                            drawLine(
                                color = signalColor,
                                start = Offset(cx + step * 1.15f, eyeY),
                                end = Offset(
                                    cx + step * 1.15f * (1f - legP),
                                    eyeY + step * 0.9f * legP,
                                ),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round,
                            )
                        }
                        if (progress > 0.52f) {
                            val barP = ((progress - 0.52f) / 0.48f).coerceIn(0f, 1f)
                            drawLine(
                                color = Color.White,
                                start = Offset(cx + step * 2.15f, eyeY),
                                end = Offset(cx + step * (2.15f + 1.25f * barP), eyeY),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                }
                Text(
                    text = "BUDDY",
                    style = MonoTelemetryStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = progress),
                )
            }
        }
    }
}
