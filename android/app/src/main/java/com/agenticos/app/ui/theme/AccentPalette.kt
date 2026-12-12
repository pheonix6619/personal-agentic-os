package com.agenticos.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.agenticos.app.domain.model.AccentPreset

/** Maps curated Atelier Instrument accent presets onto full Material 3 color schemes. */
fun atelierDarkColorScheme(accent: AccentPreset): ColorScheme {
    val seed = Color(accent.seedHex)
    val onSeed = if (accent == AccentPreset.IVORY_INK) Color(0xFF141412) else Color(0xFF062118)
    val container = when (accent) {
        AccentPreset.SAGE_EMERALD -> Color(0xFF152820)
        AccentPreset.SKY_SIGNAL -> Color(0xFF122533)
        AccentPreset.WARM_AMBER -> Color(0xFF2B2110)
        AccentPreset.IVORY_INK -> Color(0xFF282723)
    }
    val onContainer = when (accent) {
        AccentPreset.SAGE_EMERALD -> Color(0xFFA7F3D0)
        AccentPreset.SKY_SIGNAL -> Color(0xFFBAE6FD)
        AccentPreset.WARM_AMBER -> Color(0xFFFDE68A)
        AccentPreset.IVORY_INK -> Color(0xFFF4F1EA)
    }

    return darkColorScheme(
        primary = Color(0xFFF4F1EA),
        onPrimary = Color(0xFF0F0F0E),
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        secondary = seed,
        onSecondary = onSeed,
        secondaryContainer = Color(0xFF1E2220),
        onSecondaryContainer = Color(0xFFE5E2DA),
        tertiary = Color(0xFF38BDF8),
        onTertiary = Color(0xFF06212E),
        background = Color(0xFF0F0F0E),
        onBackground = Color(0xFFF4F1EA),
        surface = Color(0xFF1A1A18),
        onSurface = Color(0xFFF4F1EA),
        surfaceVariant = Color(0xFF242421),
        onSurfaceVariant = Color(0xFF9D9A91),
        surfaceContainerLowest = Color(0xFF080807),
        surfaceContainerLow = Color(0xFF141413),
        surfaceContainer = Color(0xFF1A1A18),
        surfaceContainerHigh = Color(0xFF242421),
        surfaceContainerHighest = Color(0xFF2C2C28),
        outline = Color(0xFF383833),
        outlineVariant = Color(0xFF262622),
        error = Color(0xFFF87171),
        onError = Color(0xFF2D0A0A),
        errorContainer = Color(0xFF241617),
        onErrorContainer = Color(0xFFFECACA),
    )
}

fun atelierLightColorScheme(accent: AccentPreset): ColorScheme {
    val seed = when (accent) {
        AccentPreset.SAGE_EMERALD -> Color(0xFF0D9468)
        AccentPreset.SKY_SIGNAL -> Color(0xFF0284C7)
        AccentPreset.WARM_AMBER -> Color(0xFFB45309)
        AccentPreset.IVORY_INK -> Color(0xFF2C2B27)
    }
    val container = when (accent) {
        AccentPreset.SAGE_EMERALD -> Color(0xFFD1FAE5)
        AccentPreset.SKY_SIGNAL -> Color(0xFFE0F2FE)
        AccentPreset.WARM_AMBER -> Color(0xFFFEF3C7)
        AccentPreset.IVORY_INK -> Color(0xFFE5E4DD)
    }

    return lightColorScheme(
        primary = Color(0xFF14181F),
        onPrimary = Color(0xFFF6F6F3),
        primaryContainer = container,
        onPrimaryContainer = Color(0xFF111827),
        secondary = seed,
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFECECE6),
        onSecondaryContainer = Color(0xFF14181F),
        tertiary = Color(0xFF0284C7),
        onTertiary = Color(0xFFFFFFFF),
        background = Color(0xFFF6F6F3),
        onBackground = Color(0xFF14181F),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF14181F),
        surfaceVariant = Color(0xFFEBEBE5),
        onSurfaceVariant = Color(0xFF5C6573),
        surfaceContainerLowest = Color(0xFFECECE6),
        surfaceContainerLow = Color(0xFFF9F9F6),
        surfaceContainer = Color(0xFFFFFFFF),
        surfaceContainerHigh = Color(0xFFEFEFE9),
        surfaceContainerHighest = Color(0xFFE5E5DE),
        outline = Color(0xFFD0D0C8),
        outlineVariant = Color(0xFFE1E3DC),
        error = Color(0xFFDC2626),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFEE2E2),
        onErrorContainer = Color(0xFF7F1D1D),
    )
}
