package com.agenticos.app.domain.model

/** Authenticated user account metadata. */
data class UserProfile(
    val id: String,
    val username: String,
    val role: String,
    val hasApiKey: Boolean = false,
    val apiKeyMasked: String? = null,
    val keyHashPrefix: String? = null,
    val serverFallbackAvailable: Boolean = true,
)

/** Server initialization and open-registration flags. */
data class AuthStatus(
    val initialized: Boolean,
    val allowRegistration: Boolean,
)

/** Response from auth login/register/bootstrap/reset flows. */
data class AuthSessionOutcome(
    val user: UserProfile,
    val csrfToken: String,
    val recoveryCode: String? = null,
)

/** Live /health runtime status from FastAPI. */
data class ServerHealth(
    val status: String,
    val sqlite: String,
    val rssMb: Double?,
    val modelsClosed: Int,
    val modelsOpen: Int,
    val nvidiaKeyConfigured: Boolean,
)

enum class ThemeMode {
    SYSTEM,
    DARK,
    LIGHT,
}

enum class AccentPreset(val label: String, val seedHex: Long) {
    SAGE_EMERALD("Sage Emerald", 0xFF34D399),
    SKY_SIGNAL("Sky Signal", 0xFF38BDF8),
    WARM_AMBER("Warm Amber", 0xFFF59E0B),
    IVORY_INK("Ivory Ink", 0xFFD6D3CD),
}

/** Local user UI & server connection preferences stored in DataStore. */
data class AppPreferences(
    val serverUrl: String,
    val themeMode: ThemeMode,
    val accentPreset: AccentPreset,
    val useDynamicColor: Boolean,
    val hapticsEnabled: Boolean,
    val reducedMotionOverride: Boolean,
    val selectedModelId: String = "auto",
    val agentModeEnabled: Boolean = false,
    val thinkingEnabled: Boolean = true,
    val toolsEnabled: Boolean = true,
    val tutorialCompleted: Boolean = false,
)

/** Published Over-the-Air (OTA) Android release metadata. */
data class OtaReleaseInfo(
    val available: Boolean = false,
    val versionCode: Int = 0,
    val versionName: String = "",
    val sha256: String = "",
    val byteSize: Long = 0,
    val releaseNotes: String = "",
    val downloadUrl: String = "/api/app/download",
    val publishedAt: String = "",
)
