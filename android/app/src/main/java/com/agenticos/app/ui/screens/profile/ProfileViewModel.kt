package com.agenticos.app.ui.screens.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.agenticos.app.domain.usecase.ManageProfileSecurityUseCase
import com.agenticos.app.domain.usecase.PreferencesAndExtensionsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val profileSecurity: ManageProfileSecurityUseCase,
    private val preferencesUseCase: PreferencesAndExtensionsUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow(ProfileUiState())
    val state: StateFlow<ProfileUiState> = _state.asStateFlow()

    private val _effects = Channel<ProfileUiEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    init {
        loadProfile()
    }

    fun onEvent(event: ProfileUiEvent) {
        when (event) {
            is ProfileUiEvent.ApiKeyDraftChanged -> _state.update {
                it.copy(apiKeyDraft = event.value, errorMessage = null, statusMessage = null)
            }
            ProfileUiEvent.SaveApiKey -> saveApiKey()
            is ProfileUiEvent.ShowRemoveApiKeyConfirm -> _state.update {
                it.copy(confirmRemoveApiKeyDialog = event.show)
            }
            ProfileUiEvent.ConfirmRemoveApiKey -> removeApiKey()
            is ProfileUiEvent.ShowKeyHelpDialog -> _state.update {
                it.copy(showKeyHelpDialog = event.show)
            }
            is ProfileUiEvent.CurrentPasswordChanged -> _state.update {
                it.copy(currentPassword = event.value, errorMessage = null, statusMessage = null)
            }
            is ProfileUiEvent.NewUsernameChanged -> _state.update {
                it.copy(newUsername = event.value, errorMessage = null, statusMessage = null)
            }
            is ProfileUiEvent.NewPasswordChanged -> _state.update {
                it.copy(newPassword = event.value, errorMessage = null, statusMessage = null)
            }
            ProfileUiEvent.SaveCredentials -> saveCredentials()
            is ProfileUiEvent.ShowRegenerateConfirm -> _state.update {
                it.copy(confirmRegenerateDialog = event.show)
            }
            ProfileUiEvent.ConfirmRegenerateRecoveryCode -> regenerateCode()
            is ProfileUiEvent.ShowSignOutConfirm -> _state.update {
                it.copy(confirmSignOutDialog = event.show)
            }
            ProfileUiEvent.ConfirmSignOut -> signOut()
            ProfileUiEvent.NavigateBack -> _effects.trySend(ProfileUiEffect.NavigateBack)
        }
    }

    private fun loadProfile() {
        viewModelScope.launch {
            try {
                val prefs = preferencesUseCase.observePreferences().first()
                val user = profileSecurity.fetchMe()
                _state.update { it.copy(user = user, serverUrl = prefs.serverUrl) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update { it.copy(errorMessage = err.message ?: "Unable to load profile") }
            }
        }
    }

    private fun saveApiKey() {
        val candidate = _state.value.apiKeyDraft
        viewModelScope.launch {
            _state.update { it.copy(isSavingApiKey = true, errorMessage = null, statusMessage = null) }
            try {
                val updated = profileSecurity.saveNvidiaApiKey(candidate, validateKey = true)
                _state.update {
                    it.copy(
                        user = updated,
                        apiKeyDraft = "",
                        isSavingApiKey = false,
                        statusMessage = "NVIDIA NIM API key hashed, encrypted, and saved under your profile",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update {
                    it.copy(
                        isSavingApiKey = false,
                        errorMessage = err.message ?: "Failed to verify and save API key",
                    )
                }
            }
        }
    }

    private fun removeApiKey() {
        viewModelScope.launch {
            _state.update { it.copy(confirmRemoveApiKeyDialog = false, isSavingApiKey = true, errorMessage = null) }
            try {
                val updated = profileSecurity.deleteNvidiaApiKey()
                _state.update {
                    it.copy(
                        user = updated,
                        isSavingApiKey = false,
                        statusMessage = "Personal NVIDIA NIM API key removed",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update {
                    it.copy(
                        isSavingApiKey = false,
                        errorMessage = err.message ?: "Failed to remove API key",
                    )
                }
            }
        }
    }

    private fun saveCredentials() {
        val current = _state.value
        viewModelScope.launch {
            _state.update { it.copy(isSavingCredentials = true, errorMessage = null, statusMessage = null) }
            try {
                val updated = profileSecurity.changeCredentials(
                    currentPassword = current.currentPassword,
                    newUsername = current.newUsername,
                    newPassword = current.newPassword,
                )
                _state.update {
                    it.copy(
                        user = updated,
                        currentPassword = "",
                        newUsername = "",
                        newPassword = "",
                        isSavingCredentials = false,
                        statusMessage = "Credentials updated",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update {
                    it.copy(
                        isSavingCredentials = false,
                        errorMessage = err.message ?: "Failed to update credentials",
                    )
                }
            }
        }
    }

    private fun regenerateCode() {
        viewModelScope.launch {
            _state.update {
                it.copy(confirmRegenerateDialog = false, isRegeneratingCode = true, errorMessage = null)
            }
            try {
                val code = profileSecurity.regenerateRecoveryCode()
                _state.update {
                    it.copy(
                        isRegeneratingCode = false,
                        recoveryCodePreview = code,
                        statusMessage = "New one-time recovery code generated",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update {
                    it.copy(
                        isRegeneratingCode = false,
                        errorMessage = err.message ?: "Failed to regenerate recovery code",
                    )
                }
            }
        }
    }

    private fun signOut() {
        viewModelScope.launch {
            _state.update { it.copy(confirmSignOutDialog = false) }
            profileSecurity.signOut()
            _effects.send(ProfileUiEffect.NavigateToAuth)
        }
    }
}
