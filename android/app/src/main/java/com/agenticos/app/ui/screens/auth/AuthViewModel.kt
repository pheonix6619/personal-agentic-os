package com.agenticos.app.ui.screens.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.agenticos.app.domain.model.ThemeMode
import com.agenticos.app.domain.usecase.CheckServerHealthUseCase
import com.agenticos.app.domain.usecase.GetAuthBootstrapStateUseCase
import com.agenticos.app.domain.usecase.PreferencesAndExtensionsUseCase
import com.agenticos.app.domain.usecase.RegisterAccountUseCase
import com.agenticos.app.domain.usecase.ResetPasswordWithCodeUseCase
import com.agenticos.app.domain.usecase.SignInUseCase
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
class AuthViewModel @Inject constructor(
    private val checkHealth: CheckServerHealthUseCase,
    private val getBootstrapState: GetAuthBootstrapStateUseCase,
    private val signIn: SignInUseCase,
    private val registerAccount: RegisterAccountUseCase,
    private val resetPassword: ResetPasswordWithCodeUseCase,
    private val preferencesUseCase: PreferencesAndExtensionsUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow(AuthUiState())
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    private val _effects = Channel<AuthUiEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    init {
        bootstrap()
    }

    fun onEvent(event: AuthUiEvent) {
        when (event) {
            is AuthUiEvent.SelectTab -> _state.update { it.copy(activeTab = event.tab, errorMessage = null) }
            AuthUiEvent.ToggleServerSection -> _state.update { it.copy(serverExpanded = !it.serverExpanded) }
            is AuthUiEvent.ServerUrlChanged -> _state.update {
                it.copy(serverUrl = event.value, connectionState = ConnectionProbeState.IDLE, errorMessage = null)
            }
            AuthUiEvent.CheckServerConnection -> probeServer()
            is AuthUiEvent.UsernameChanged -> _state.update { it.copy(username = event.value, errorMessage = null) }
            is AuthUiEvent.PasswordChanged -> _state.update { it.copy(password = event.value, errorMessage = null) }
            is AuthUiEvent.RecoveryCodeChanged -> _state.update { it.copy(recoveryCode = event.value, errorMessage = null) }
            AuthUiEvent.TogglePasswordVisibility -> _state.update { it.copy(passwordVisible = !it.passwordVisible) }
            AuthUiEvent.ToggleRememberCredentials -> _state.update { it.copy(rememberCredentials = !it.rememberCredentials) }
            AuthUiEvent.ToggleResetOption -> _state.update {
                val show = !it.showResetOption
                it.copy(
                    showResetOption = show,
                    activeTab = if (show) AuthTab.RESET else AuthTab.SIGN_IN,
                    errorMessage = null,
                )
            }
            AuthUiEvent.CycleThemeMode -> cycleTheme()
            AuthUiEvent.Submit -> submitForm()
            AuthUiEvent.ContinueAfterRecoveryNotice -> {
                _state.update { it.copy(generatedRecoveryCode = null) }
                _effects.trySend(AuthUiEffect.NavigateToWorkspace)
            }
        }
    }

    private fun bootstrap() {
        viewModelScope.launch {
            try {
                val prefs = preferencesUseCase.observePreferences().first()
                _state.update { it.copy(serverUrl = prefs.serverUrl, themeMode = prefs.themeMode) }

                if (getBootstrapState.hasSavedSession()) {
                    _effects.send(AuthUiEffect.NavigateToWorkspace)
                    return@launch
                }

                val savedCreds = getBootstrapState.readRememberedCredentials()
                val rememberEnabled = getBootstrapState.isRememberCredentialsEnabled()
                if (savedCreds != null) {
                    _state.update {
                        it.copy(
                            username = savedCreds.first,
                            password = savedCreds.second,
                            rememberCredentials = rememberEnabled,
                        )
                    }
                } else {
                    _state.update { it.copy(rememberCredentials = rememberEnabled) }
                }

                probeServerInternal(prefs.serverUrl)
                val (status, existingUser) = getBootstrapState()
                if (existingUser != null) {
                    _effects.send(AuthUiEffect.NavigateToWorkspace)
                    return@launch
                }
                _state.update {
                    it.copy(
                        isBootstrapping = false,
                        serverInitialized = status.initialized,
                        allowRegistration = status.allowRegistration,
                        activeTab = if (!status.initialized) AuthTab.SIGN_UP else AuthTab.SIGN_IN,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update {
                    it.copy(
                        isBootstrapping = false,
                        serverExpanded = false,
                        connectionState = ConnectionProbeState.UNAVAILABLE,
                        errorMessage = err.message ?: "Unable to reach server",
                    )
                }
            }
        }
    }

    private fun probeServer() {
        viewModelScope.launch {
            probeServerInternal(_state.value.serverUrl)
        }
    }

    private suspend fun probeServerInternal(rawUrl: String) {
        _state.update { it.copy(connectionState = ConnectionProbeState.CHECKING, connectionDetail = "") }
        try {
            val health = checkHealth(rawUrl)
            val rssPart = health.rssMb?.let { "${it.toInt()} MB RSS" } ?: health.sqlite
            _state.update {
                it.copy(
                    connectionState = ConnectionProbeState.CONNECTED,
                    connectionDetail = "${health.modelsClosed} models ready, $rssPart",
                    errorMessage = null,
                )
            }
            val (status, _) = getBootstrapState()
            _state.update {
                it.copy(
                    serverInitialized = status.initialized,
                    allowRegistration = status.allowRegistration,
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Exception) {
            val safeError = if (err is java.io.IOException) {
                "Server unreachable — check network or server settings"
            } else {
                err.message ?: "Connection failed"
            }
            _state.update {
                it.copy(
                    connectionState = ConnectionProbeState.UNAVAILABLE,
                    connectionDetail = safeError,
                )
            }
        }
    }

    private fun cycleTheme() {
        viewModelScope.launch {
            val next = when (_state.value.themeMode) {
                ThemeMode.DARK -> ThemeMode.LIGHT
                ThemeMode.LIGHT -> ThemeMode.DARK
                ThemeMode.SYSTEM -> ThemeMode.DARK
            }
            preferencesUseCase.updatePreferences { it.copy(themeMode = next) }
            _state.update { it.copy(themeMode = next) }
        }
    }

    private fun submitForm() {
        val current = _state.value
        viewModelScope.launch {
            _state.update { it.copy(isSubmitting = true, errorMessage = null) }
            try {
                checkHealth(current.serverUrl)
                when (current.activeTab) {
                    AuthTab.SIGN_IN -> {
                        signIn(current.username, current.password, current.rememberCredentials)
                        _effects.send(AuthUiEffect.NavigateToWorkspace)
                    }
                    AuthTab.SIGN_UP -> {
                        val outcome = registerAccount(
                            username = current.username,
                            password = current.password,
                            isBootstrap = !current.serverInitialized,
                            rememberCredentials = current.rememberCredentials,
                        )
                        val recovery = outcome.recoveryCode
                        if (!recovery.isNullOrBlank()) {
                            _state.update { it.copy(isSubmitting = false, generatedRecoveryCode = recovery) }
                            return@launch
                        }
                        _effects.send(AuthUiEffect.NavigateToWorkspace)
                    }
                    AuthTab.RESET -> {
                        val nextCode = resetPassword(
                            current.username,
                            current.recoveryCode,
                            current.password,
                            current.rememberCredentials,
                        )
                        _state.update {
                            it.copy(
                                isSubmitting = false,
                                generatedRecoveryCode = nextCode.takeIf { code -> code.isNotBlank() },
                            )
                        }
                        if (nextCode.isBlank()) {
                            _effects.send(AuthUiEffect.NavigateToWorkspace)
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _state.update {
                    it.copy(
                        isSubmitting = false,
                        errorMessage = err.message ?: "Authentication failed",
                    )
                }
            }
        }
    }
}
