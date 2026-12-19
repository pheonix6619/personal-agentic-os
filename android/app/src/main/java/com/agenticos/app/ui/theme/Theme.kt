package com.agenticos.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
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
    val uiHeading: Color,
    val warningAmber: Color,
    val errorCoral: Color,
    val agentContainer: Color,
    val agentBorder: Color,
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
        uiHeading = Color(0xFFA7F3D0),
        warningAmber = Color(0xFFF59E0B),
        errorCoral = Color(0xFFF87171),
        agentContainer = Color(0xFFB91C1C),
        agentBorder = Color(0xFFF87171),
        codeWell = Color(0xFF0A0A0C),
        codeText = Color(0xFFE6EDF3),
        quizSelectedSurface = Color(0xFF132820),
        topEdgeSheen = Color(0x14FFFFFF),
    )
}

@Composable
fun AtelierTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    accentPreset: AccentPreset = AccentPreset.SAGE_EMERALD,
    activePersonalityId: String = "jarvis",
    activePersonalityAccentHex: String? = null,
    useDynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    val harmonic = remember(activePersonalityId, isDark, activePersonalityAccentHex) {
        personalityHarmonicPalette(activePersonalityId, isDark, activePersonalityAccentHex)
    }
    val context = LocalContext.current
    val colorScheme = remember(useDynamicColor, isDark, accentPreset, harmonic) {
        if (useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            if (isDark) atelierDarkColorScheme(accentPreset, harmonic) else atelierLightColorScheme(accentPreset, harmonic)
        }
    }

    val semantic = remember(isDark, harmonic, colorScheme) {
        if (isDark) {
            AtelierSemanticColors(
                isDark = true,
                signal = harmonic.signal,
                telemetrySky = harmonic.thinkingTone,
                uiHeading = harmonic.uiHeading,
                warningAmber = Color(0xFFF59E0B),
                errorCoral = Color(0xFFFF453A),
                agentContainer = harmonic.agentContainer,
                agentBorder = harmonic.agentBorder,
                codeWell = colorScheme.surfaceContainerLowest,
                codeText = Color(0xFFE6EDF3),
                quizSelectedSurface = harmonic.surfaceTint,
                topEdgeSheen = Color(0x14FFFFFF),
            )
        } else {
            AtelierSemanticColors(
                isDark = false,
                signal = harmonic.signal,
                telemetrySky = harmonic.thinkingTone,
                uiHeading = harmonic.uiHeading,
                warningAmber = Color(0xFFB45309),
                errorCoral = Color(0xFFDC2626),
                agentContainer = harmonic.agentContainer,
                agentBorder = harmonic.agentBorder,
                codeWell = colorScheme.surfaceContainerLowest,
                codeText = Color(0xFF14181F),
                quizSelectedSurface = harmonic.surfaceTint,
                topEdgeSheen = Color(0x0F000000),
            )
        }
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
