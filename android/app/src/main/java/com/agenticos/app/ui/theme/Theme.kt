package com.agenticos.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.agenticos.app.domain.model.AccentPreset
import com.agenticos.app.domain.model.ThemeMode

@Immutable
data class AtelierSemanticColors(
    val isDark: Boolean,
    val signal: Color,
    val telemetrySky: Color,
    val warningAmber: Color,
    val errorCoral: Color,
    val codeWell: Color,
    val codeText: Color,
    val quizSelectedSurface: Color,
    val topEdgeSheen: Color,
)

val LocalAtelierColors = staticCompositionLocalOf {
    AtelierSemanticColors(
        isDark = true,
        signal = Color(0xFF34D399),
        telemetrySky = Color(0xFF38BDF8),
        warningAmber = Color(0xFFF59E0B),
        errorCoral = Color(0xFFF87171),
        codeWell = Color(0xFF080807),
        codeText = Color(0xFFE6EDF3),
        quizSelectedSurface = Color(0xFF152820),
        topEdgeSheen = Color(0x10FFFFFF),
    )
}

@Composable
fun AtelierTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    accentPreset: AccentPreset = AccentPreset.SAGE_EMERALD,
    useDynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    val context = LocalContext.current
    val colorScheme = if (useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        if (isDark) atelierDarkColorScheme(accentPreset) else atelierLightColorScheme(accentPreset)
    }

    val semantic = if (isDark) {
        AtelierSemanticColors(
            isDark = true,
            signal = Color(accentPreset.seedHex),
            telemetrySky = Color(0xFF38BDF8),
            warningAmber = Color(0xFFF59E0B),
            errorCoral = Color(0xFFF87171),
            codeWell = colorScheme.surfaceContainerLowest,
            codeText = Color(0xFFE6EDF3),
            quizSelectedSurface = colorScheme.primaryContainer,
            topEdgeSheen = Color(0x10FFFFFF),
        )
    } else {
        AtelierSemanticColors(
            isDark = false,
            signal = colorScheme.secondary,
            telemetrySky = Color(0xFF0284C7),
            warningAmber = Color(0xFFB45309),
            errorCoral = Color(0xFFDC2626),
            codeWell = colorScheme.surfaceContainerLowest,
            codeText = Color(0xFF14181F),
            quizSelectedSurface = colorScheme.primaryContainer,
            topEdgeSheen = Color(0x0F000000),
        )
    }

    CompositionLocalProvider(LocalAtelierColors provides semantic) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AtelierTypography,
            shapes = AtelierShapes,
            content = content,
        )
    }
}
