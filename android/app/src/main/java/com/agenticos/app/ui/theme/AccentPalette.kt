package com.agenticos.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.agenticos.app.domain.model.AccentPreset

/** 4-role harmonic palette driven by the selected assistant personality without coloring chat response prose. */
@Immutable
data class PersonalityHarmonicPalette(
    val signal: Color,
    val thinkingTone: Color,
    val uiHeading: Color,
    val surfaceTint: Color,
    val agentContainer: Color,
    val agentBorder: Color,
)

fun personalityHarmonicPalette(personalityId: String, isDark: Boolean): PersonalityHarmonicPalette {
    val norm = personalityId.trim().lowercase()
    return if (isDark) {
        when (norm) {
            "friendly" -> PersonalityHarmonicPalette(
                signal = Color(0xFF34D399),
                thinkingTone = Color(0xFF38BDF8),
                uiHeading = Color(0xFFA7F3D0),
                surfaceTint = Color(0xFF132820),
                agentContainer = Color(0xFFB91C1C),
                agentBorder = Color(0xFFF87171),
            )
            "professional" -> PersonalityHarmonicPalette(
                signal = Color(0xFF3B82F6),
                thinkingTone = Color(0xFF22D3EE),
                uiHeading = Color(0xFFBFDBFE),
                surfaceTint = Color(0xFF132033),
                agentContainer = Color(0xFF9F1239),
                agentBorder = Color(0xFFFB7185),
            )
            "concise" -> PersonalityHarmonicPalette(
                signal = Color(0xFF06B6D4),
                thinkingTone = Color(0xFF818CF8),
                uiHeading = Color(0xFFA5F3FC),
                surfaceTint = Color(0xFF10242B),
                agentContainer = Color(0xFFBE123C),
                agentBorder = Color(0xFFFDA4AF),
            )
            "teacher" -> PersonalityHarmonicPalette(
                signal = Color(0xFFF59E0B),
                thinkingTone = Color(0xFFFB7185),
                uiHeading = Color(0xFFFDE68A),
                surfaceTint = Color(0xFF2B1F10),
                agentContainer = Color(0xFFC2410C),
                agentBorder = Color(0xFFFB923C),
            )
            "technical" -> PersonalityHarmonicPalette(
                signal = Color(0xFF818CF8),
                thinkingTone = Color(0xFF34D399),
                uiHeading = Color(0xFFC7D2FE),
                surfaceTint = Color(0xFF1A1B33),
                agentContainer = Color(0xFFB91C1C),
                agentBorder = Color(0xFFFCA5A5),
            )
            "creative" -> PersonalityHarmonicPalette(
                signal = Color(0xFFF43F5E),
                thinkingTone = Color(0xFFFBBF24),
                uiHeading = Color(0xFFFECDD3),
                surfaceTint = Color(0xFF2B131A),
                agentContainer = Color(0xFFBE185D),
                agentBorder = Color(0xFFF472B6),
            )
            "critical" -> PersonalityHarmonicPalette(
                signal = Color(0xFFA855F7),
                thinkingTone = Color(0xFF22D3EE),
                uiHeading = Color(0xFFE9D5FF),
                surfaceTint = Color(0xFF221433),
                agentContainer = Color(0xFFA21CAF),
                agentBorder = Color(0xFFE879F9),
            )
            else -> PersonalityHarmonicPalette(
                signal = Color(0xFF14B8A6),
                thinkingTone = Color(0xFF60A5FA),
                uiHeading = Color(0xFF99F6E4),
                surfaceTint = Color(0xFF112624),
                agentContainer = Color(0xFFC62828),
                agentBorder = Color(0xFFFF6961),
            )
        }
    } else {
        when (norm) {
            "friendly" -> PersonalityHarmonicPalette(
                signal = Color(0xFF0D9468),
                thinkingTone = Color(0xFF0284C7),
                uiHeading = Color(0xFF065F46),
                surfaceTint = Color(0xFFD1FAE5),
                agentContainer = Color(0xFFB91C1C),
                agentBorder = Color(0xFFF87171),
            )
            "professional" -> PersonalityHarmonicPalette(
                signal = Color(0xFF2563EB),
                thinkingTone = Color(0xFF0891B2),
                uiHeading = Color(0xFF1E40AF),
                surfaceTint = Color(0xFFDBEAFE),
                agentContainer = Color(0xFF9F1239),
                agentBorder = Color(0xFFFB7185),
            )
            "concise" -> PersonalityHarmonicPalette(
                signal = Color(0xFF0891B2),
                thinkingTone = Color(0xFF4F46E5),
                uiHeading = Color(0xFF155E75),
                surfaceTint = Color(0xFFCFFAFE),
                agentContainer = Color(0xFFBE123C),
                agentBorder = Color(0xFFFB7185),
            )
            "teacher" -> PersonalityHarmonicPalette(
                signal = Color(0xFFD97706),
                thinkingTone = Color(0xFFE11D48),
                uiHeading = Color(0xFF92400E),
                surfaceTint = Color(0xFFFEF3C7),
                agentContainer = Color(0xFFC2410C),
                agentBorder = Color(0xFFFB923C),
            )
            "technical" -> PersonalityHarmonicPalette(
                signal = Color(0xFF4F46E5),
                thinkingTone = Color(0xFF0D9468),
                uiHeading = Color(0xFF3730A3),
                surfaceTint = Color(0xFFE0E7FF),
                agentContainer = Color(0xFFB91C1C),
                agentBorder = Color(0xFFF87171),
            )
            "creative" -> PersonalityHarmonicPalette(
                signal = Color(0xFFE11D48),
                thinkingTone = Color(0xFFD97706),
                uiHeading = Color(0xFF9F1239),
                surfaceTint = Color(0xFFFFE4E6),
                agentContainer = Color(0xFFBE185D),
                agentBorder = Color(0xFFF472B6),
            )
            "critical" -> PersonalityHarmonicPalette(
                signal = Color(0xFF9333EA),
                thinkingTone = Color(0xFF0891B2),
                uiHeading = Color(0xFF6B21A8),
                surfaceTint = Color(0xFFF3E8FF),
                agentContainer = Color(0xFFA21CAF),
                agentBorder = Color(0xFFE879F9),
            )
            else -> PersonalityHarmonicPalette(
                signal = Color(0xFF0F766E),
                thinkingTone = Color(0xFF2563EB),
                uiHeading = Color(0xFF115E59),
                surfaceTint = Color(0xFFCCFBF1),
                agentContainer = Color(0xFFC62828),
                agentBorder = Color(0xFFF87171),
            )
        }
    }
}

/** Apple OLED Dark + personality-aligned color scheme keeping reading canvas neutral white. */
fun atelierDarkColorScheme(
    accent: AccentPreset,
    overridePalette: PersonalityHarmonicPalette? = null,
): ColorScheme {
    val seed = overridePalette?.signal ?: Color(accent.seedHex)
    val container = overridePalette?.surfaceTint ?: Color(0xFF132820)
    val onContainer = overridePalette?.uiHeading ?: Color(0xFFA7F3D0)

    return darkColorScheme(
        primary = Color(0xFFF5F5F7),
        onPrimary = Color(0xFF000000),
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        secondary = seed,
        onSecondary = Color(0xFF000000),
        secondaryContainer = Color(0xFF1C1C1E),
        onSecondaryContainer = Color(0xFFF5F5F7),
        tertiary = overridePalette?.thinkingTone ?: Color(0xFF38BDF8),
        onTertiary = Color(0xFF001420),
        background = Color(0xFF000000),
        onBackground = Color(0xFFF5F5F7),
        surface = Color(0xFF1C1C1E),
        onSurface = Color(0xFFF5F5F7),
        surfaceVariant = Color(0xFF242426),
        onSurfaceVariant = Color(0xFF98989D),
        surfaceContainerLowest = Color(0xFF0A0A0C),
        surfaceContainerLow = Color(0xFF141416),
        surfaceContainer = Color(0xFF1C1C1E),
        surfaceContainerHigh = Color(0xFF2C2C2E),
        surfaceContainerHighest = Color(0xFF3A3A3C),
        outline = Color(0xFF2C2C2E),
        outlineVariant = Color(0xFF222224),
        error = Color(0xFFFF453A),
        onError = Color(0xFF2D0A0A),
        errorContainer = Color(0xFF2C1517),
        onErrorContainer = Color(0xFFFECACA),
    )
}

fun atelierLightColorScheme(
    accent: AccentPreset,
    overridePalette: PersonalityHarmonicPalette? = null,
): ColorScheme {
    val seed = overridePalette?.signal ?: Color(0xFF0D9468)
    val container = overridePalette?.surfaceTint ?: Color(0xFFD1FAE5)
    val onContainer = overridePalette?.uiHeading ?: Color(0xFF111827)

    return lightColorScheme(
        primary = Color(0xFF1C1C1E),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        secondary = seed,
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFE5E5EA),
        onSecondaryContainer = Color(0xFF1C1C1E),
        tertiary = overridePalette?.thinkingTone ?: Color(0xFF0284C7),
        onTertiary = Color(0xFFFFFFFF),
        background = Color(0xFFF2F2F7),
        onBackground = Color(0xFF1C1C1E),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF1C1C1E),
        surfaceVariant = Color(0xFFE5E5EA),
        onSurfaceVariant = Color(0xFF636366),
        surfaceContainerLowest = Color(0xFFE5E5EA),
        surfaceContainerLow = Color(0xFFF2F2F7),
        surfaceContainer = Color(0xFFFFFFFF),
        surfaceContainerHigh = Color(0xFFE5E5EA),
        surfaceContainerHighest = Color(0xFFD1D1D6),
        outline = Color(0xFFD1D1D6),
        outlineVariant = Color(0xFFE5E5EA),
        error = Color(0xFFDC2626),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFEE2E2),
        onErrorContainer = Color(0xFF7F1D1D),
    )
}
