package com.agenticos.app.ui.screens.auth

import com.agenticos.app.BuildConfig
import com.agenticos.app.domain.model.ThemeMode

enum class AuthTab {
    SIGN_IN,
    SIGN_UP,
    RESET,
}

enum class ConnectionProbeState {
    IDLE,
    CHECKING,
    CONNECTED,
    UNAVAILABLE,
}

data class AuthUiState(
    val isBootstrapping: Boolean = true,
    val serverInitialized: Boolean = true,
    val allowRegistration: Boolean = true,
    val activeTab: AuthTab = AuthTab.SIGN_IN,
    val serverUrl: String = BuildConfig.DEFAULT_SERVER_URL,
    val serverExpanded: Boolean = false,
    val connectionState: ConnectionProbeState = ConnectionProbeState.IDLE,
    val connectionDetail: String = "",
    val username: String = "",
    val password: String = "",
    val recoveryCode: String = "",
    val passwordVisible: Boolean = false,
    val rememberCredentials: Boolean = true,
    val showResetOption: Boolean = false,
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val generatedRecoveryCode: String? = null,
    val themeMode: ThemeMode = ThemeMode.DARK,
)

sealed interface AuthUiEvent {
    data class SelectTab(val tab: AuthTab) : AuthUiEvent
    data object ToggleServerSection : AuthUiEvent
    data class ServerUrlChanged(val value: String) : AuthUiEvent
    data object CheckServerConnection : AuthUiEvent
    data class UsernameChanged(val value: String) : AuthUiEvent
    data class PasswordChanged(val value: String) : AuthUiEvent
    data class RecoveryCodeChanged(val value: String) : AuthUiEvent
    data object TogglePasswordVisibility : AuthUiEvent
    data object ToggleRememberCredentials : AuthUiEvent
    data object ToggleResetOption : AuthUiEvent
    data object CycleThemeMode : AuthUiEvent
    data object Submit : AuthUiEvent
    data object ContinueAfterRecoveryNotice : AuthUiEvent
}

sealed interface AuthUiEffect {
    data object NavigateToWorkspace : AuthUiEffect
}
