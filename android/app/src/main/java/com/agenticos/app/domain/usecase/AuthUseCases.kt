package com.agenticos.app.domain.usecase

import com.agenticos.app.domain.model.AuthSessionOutcome
import com.agenticos.app.domain.model.AuthStatus
import com.agenticos.app.domain.model.ServerHealth
import com.agenticos.app.domain.model.UserProfile
import com.agenticos.app.domain.repository.AuthRepository
import com.agenticos.app.domain.repository.SettingsRepository
import javax.inject.Inject

class CheckServerHealthUseCase @Inject constructor(
    private val authRepository: AuthRepository,
    private val settingsRepository: SettingsRepository,
) {
    suspend operator fun invoke(rawUrl: String? = null): ServerHealth {
        val cleaned = rawUrl?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }
        if (cleaned != null) {
            require(cleaned.startsWith("http://") || cleaned.startsWith("https://")) {
                "Server URL must start with http:// or https://"
            }
            settingsRepository.updatePreferences { it.copy(serverUrl = cleaned) }
        }
        return authRepository.fetchHealth(cleaned)
    }
}

class GetAuthBootstrapStateUseCase @Inject constructor(
    private val authRepository: AuthRepository,
) {
    fun hasSavedSession(): Boolean = authRepository.hasSavedSessionSync()
    suspend fun readRememberedCredentials(): Pair<String, String>? = authRepository.readRememberedCredentials()
    suspend fun isRememberCredentialsEnabled(): Boolean = authRepository.isRememberCredentialsEnabled()

    suspend operator fun invoke(): Pair<AuthStatus, UserProfile?> {
        val authStatus = authRepository.fetchAuthStatus()
        val currentUser = if (authStatus.initialized) authRepository.fetchCurrentUser() else null
        return authStatus to currentUser
    }
}

class SignInUseCase @Inject constructor(
    private val authRepository: AuthRepository,
) {
    suspend operator fun invoke(
        username: String,
        password: String,
        rememberCredentials: Boolean = true,
    ): AuthSessionOutcome {
        val trimmedUser = username.trim()
        require(trimmedUser.length >= 3) { "Username must be at least 3 characters" }
        require(password.length >= 10) { "Password must be at least 10 characters" }
        val outcome = authRepository.login(trimmedUser, password)
        authRepository.saveRememberedCredentials(trimmedUser, password, rememberCredentials)
        return outcome
    }
}

class RegisterAccountUseCase @Inject constructor(
    private val authRepository: AuthRepository,
) {
    suspend operator fun invoke(
        username: String,
        password: String,
        isBootstrap: Boolean,
        rememberCredentials: Boolean = true,
    ): AuthSessionOutcome {
        val trimmedUser = username.trim()
        require(trimmedUser.length >= 3) { "Username must be at least 3 characters" }
        require(password.length >= 10) { "Password must be at least 10 characters" }
        val outcome = authRepository.register(trimmedUser, password, isBootstrap)
        authRepository.saveRememberedCredentials(trimmedUser, password, rememberCredentials)
        return outcome
    }
}

class ResetPasswordWithCodeUseCase @Inject constructor(
    private val authRepository: AuthRepository,
) {
    suspend operator fun invoke(
        username: String,
        recoveryCode: String,
        newPassword: String,
        rememberCredentials: Boolean = true,
    ): String {
        val trimmedUser = username.trim()
        val trimmedCode = recoveryCode.trim().uppercase()
        require(trimmedUser.length >= 3) { "Username must be at least 3 characters" }
        require(trimmedCode.length >= 8) { "Enter a valid recovery code" }
        require(newPassword.length >= 10) { "New password must be at least 10 characters" }
        val nextCode = authRepository.resetPassword(trimmedUser, trimmedCode, newPassword)
        authRepository.saveRememberedCredentials(trimmedUser, newPassword, rememberCredentials)
        return nextCode
    }
}

class ManageProfileSecurityUseCase @Inject constructor(
    private val authRepository: AuthRepository,
) {
    fun hasSavedSession(): Boolean = authRepository.hasSavedSessionSync()
    suspend fun readCachedUserProfile(): UserProfile? = authRepository.readCachedUserProfile()
    suspend fun trySilentReLogin(): UserProfile? = authRepository.trySilentReLogin()
    suspend fun fetchMe(): UserProfile? = authRepository.fetchCurrentUser()

    suspend fun changeCredentials(
        currentPassword: String,
        newUsername: String,
        newPassword: String,
    ): UserProfile {
        require(currentPassword.isNotBlank()) { "Current password is required" }
        val cleanUser = newUsername.trim().takeIf { it.isNotEmpty() }
        val cleanPass = newPassword.takeIf { it.isNotEmpty() }
        require(cleanUser != null || cleanPass != null) { "Provide a new username or password" }
        if (cleanPass != null) {
            require(cleanPass.length >= 10) { "New password must be at least 10 characters" }
        }
        return authRepository.changeCredentials(currentPassword, cleanUser, cleanPass)
    }

    suspend fun saveNvidiaApiKey(apiKey: String, validateKey: Boolean = true): UserProfile {
        val cleaned = apiKey.trim()
        require(cleaned.length >= 12 && !cleaned.any(Char::isWhitespace)) {
            "Enter a valid NVIDIA NIM API key (no spaces, at least 12 characters)."
        }
        return authRepository.saveNvidiaApiKey(cleaned, validateKey)
    }

    suspend fun deleteNvidiaApiKey(): UserProfile = authRepository.deleteNvidiaApiKey()

    suspend fun regenerateRecoveryCode(): String = authRepository.regenerateRecoveryCode()

    suspend fun signOut() = authRepository.logout()
}
