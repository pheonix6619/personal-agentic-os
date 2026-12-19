package com.agenticos.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle
import java.util.Locale

/**
 * Material 3 expressive download progress indicator using [LinearWavyProgressIndicator]
 * with smooth progress interpolation and accessible reduced-motion fallback.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AosDownloadProgress(
    label: String,
    progress: Float,
    downloadedBytes: Long = 0L,
    totalBytes: Long = 0L,
    reducedMotion: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalAtelierColors.current
    val clamped = progress.coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = clamped,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 180),
        label = "aos_download_progress",
    )
    val isIndeterminate = totalBytes <= 0L && clamped <= 0.01f
    val statusText = when {
        totalBytes > 0L -> String.format(
            Locale.US,
            "%.1f / %.1f MB · %d%%",
            downloadedBytes / (1024f * 1024f),
            totalBytes / (1024f * 1024f),
            (clamped * 100f).toInt(),
        )
        downloadedBytes > 0L -> String.format(
            Locale.US,
            "%.1f MB downloaded",
            downloadedBytes / (1024f * 1024f),
        )
        else -> "${(clamped * 100f).toInt()}%"
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = statusText,
                style = MonoTelemetryStyle,
                color = semantic.signal,
            )
        }
        when {
            reducedMotion && isIndeterminate -> LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = semantic.signal,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
            reducedMotion -> LinearProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier.fillMaxWidth(),
                color = semantic.signal,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
            isIndeterminate -> LinearWavyProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = semantic.signal,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
            else -> LinearWavyProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier.fillMaxWidth(),
                color = semantic.signal,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
    }
}
