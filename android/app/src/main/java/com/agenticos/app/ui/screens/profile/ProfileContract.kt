package com.agenticos.app.ui.screens.profile

import com.agenticos.app.domain.model.UserProfile

data class ProfileUiState(
    val user: UserProfile? = null,
    val serverUrl: String = "",
    val apiKeyDraft: String = "",
    val isSavingApiKey: Boolean = false,
    val confirmRemoveApiKeyDialog: Boolean = false,
    val showKeyHelpDialog: Boolean = false,
    val currentPassword: String = "",
    val newUsername: String = "",
    val newPassword: String = "",
    val isSavingCredentials: Boolean = false,
    val recoveryCodePreview: String? = null,
    val isRegeneratingCode: Boolean = false,
    val confirmRegenerateDialog: Boolean = false,
    val confirmSignOutDialog: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

sealed interface ProfileUiEvent {
    data class ApiKeyDraftChanged(val value: String) : ProfileUiEvent
    data object SaveApiKey : ProfileUiEvent
    data class ShowRemoveApiKeyConfirm(val show: Boolean) : ProfileUiEvent
    data object ConfirmRemoveApiKey : ProfileUiEvent
    data class ShowKeyHelpDialog(val show: Boolean) : ProfileUiEvent
    data class CurrentPasswordChanged(val value: String) : ProfileUiEvent
    data class NewUsernameChanged(val value: String) : ProfileUiEvent
    data class NewPasswordChanged(val value: String) : ProfileUiEvent
    data object SaveCredentials : ProfileUiEvent
    data class ShowRegenerateConfirm(val show: Boolean) : ProfileUiEvent
    data object ConfirmRegenerateRecoveryCode : ProfileUiEvent
    data class ShowSignOutConfirm(val show: Boolean) : ProfileUiEvent
    data object ConfirmSignOut : ProfileUiEvent
    data object NavigateBack : ProfileUiEvent
}

sealed interface ProfileUiEffect {
    data object NavigateBack : ProfileUiEffect
    data object NavigateToAuth : ProfileUiEffect
}
