package com.agenticos.app.data.repository

import com.agenticos.app.data.local.AosCacheDao
import com.agenticos.app.data.local.PreferencesStore
import com.agenticos.app.data.remote.ApiHttpException
import com.agenticos.app.data.remote.ApiKeyStatusDto
import com.agenticos.app.data.remote.AuthActionResponseDto
import com.agenticos.app.data.remote.AuthMeDto
import com.agenticos.app.data.remote.AuthStatusDto
import com.agenticos.app.data.remote.BackendApiClient
import com.agenticos.app.data.remote.CsrfInterceptor
import com.agenticos.app.data.remote.HealthDto
import com.agenticos.app.data.remote.PersistentSessionCookieJar
import com.agenticos.app.data.remote.RecoveryCodeResponseDto
import com.agenticos.app.data.remote.UserDto
import com.agenticos.app.domain.model.AuthSessionOutcome
import com.agenticos.app.domain.model.AuthStatus
import com.agenticos.app.domain.model.ServerHealth
import com.agenticos.app.domain.model.UserProfile
import com.agenticos.app.domain.repository.AuthRepository
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val api: BackendApiClient,
    private val preferencesStore: PreferencesStore,
    private val csrfInterceptor: CsrfInterceptor,
    private val cookieJar: PersistentSessionCookieJar,
    private val cacheDao: AosCacheDao,
    private val json: Json,
) : AuthRepository {

    override suspend fun fetchHealth(overrideBaseUrl: String?): ServerHealth {
        val dto = api.get("/health", HealthDto.serializer(), overrideBaseUrl)
        return ServerHealth(
            status = dto.status,
            sqlite = dto.sqlite,
            rssMb = dto.rssMb,
            modelsClosed = dto.modelsClosed,
            modelsOpen = dto.modelsOpen,
            nvidiaKeyConfigured = dto.nvidiaKeyConfigured,
        )
    }

    override suspend fun fetchAuthStatus(): AuthStatus {
        val dto = api.get("/api/auth/status", AuthStatusDto.serializer())
        return AuthStatus(dto.initialized, dto.allowRegistration)
    }

    override suspend fun fetchCurrentUser(): UserProfile? {
        return try {
            val dto = api.get("/api/auth/me", AuthMeDto.serializer())
            val csrf = dto.csrfToken.orEmpty()
            if (csrf.isNotBlank()) {
                csrfInterceptor.setToken(csrf)
                preferencesStore.saveCsrfToken(csrf)
            }
            dto.user?.toDomain()?.also { preferencesStore.saveCachedUserProfile(it) }
        } catch (err: ApiHttpException) {
            if (err.code == 401) null else throw err
        }
    }

    override fun hasSavedSessionSync(): Boolean = preferencesStore.hasSavedSessionSync()

    override suspend fun readCachedUserProfile(): UserProfile? = preferencesStore.readCachedUserProfile()

    override suspend fun saveRememberedCredentials(username: String, password: String, remember: Boolean) {
        preferencesStore.saveLoginCredentials(username, password, remember)
    }

    override suspend fun readRememberedCredentials(): Pair<String, String>? =
        preferencesStore.readSavedCredentials()

    override suspend fun isRememberCredentialsEnabled(): Boolean =
        preferencesStore.isRememberCredentialsEnabled()

    override suspend fun trySilentReLogin(): UserProfile? {
        val creds = preferencesStore.readSavedCredentials() ?: return null
        return try {
            login(creds.first, creds.second).user
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun login(username: String, password: String): AuthSessionOutcome {
        val payload = buildJsonObject {
            put("username", username)
            put("password", password)
        }
        val dto = api.postJson(
            "/api/auth/login",
            json.encodeToString(payload),
            AuthActionResponseDto.serializer(),
        )
        persistCsrf(dto.csrfToken)
        val user = dto.user.toDomain()
        preferencesStore.saveCachedUserProfile(user)
        return AuthSessionOutcome(user, dto.csrfToken, dto.recoveryCode)
    }

    override suspend fun register(
        username: String,
        password: String,
        isBootstrap: Boolean,
    ): AuthSessionOutcome {
        val path = if (isBootstrap) "/api/auth/bootstrap" else "/api/auth/register"
        val payload = buildJsonObject {
            put("username", username)
            put("password", password)
        }
        val dto = api.postJson(
            path,
            json.encodeToString(payload),
            AuthActionResponseDto.serializer(),
        )
        persistCsrf(dto.csrfToken)
        val user = dto.user.toDomain()
        preferencesStore.saveCachedUserProfile(user)
        return AuthSessionOutcome(user, dto.csrfToken, dto.recoveryCode)
    }

    override suspend fun resetPassword(
        username: String,
        recoveryCode: String,
        newPassword: String,
    ): String {
        val payload = buildJsonObject {
            put("username", username)
            put("recovery_code", recoveryCode)
            put("new_password", newPassword)
        }
        val dto = api.postJson(
            "/api/auth/reset-password",
            json.encodeToString(payload),
            AuthActionResponseDto.serializer(),
        )
        persistCsrf(dto.csrfToken)
        return dto.recoveryCode.orEmpty()
    }

    override suspend fun changeCredentials(
        currentPassword: String,
        newUsername: String?,
        newPassword: String?,
    ): UserProfile {
        val payload = buildJsonObject {
            put("current_password", currentPassword)
            if (newUsername != null) put("new_username", newUsername)
            if (newPassword != null) put("new_password", newPassword)
        }
        val dto = api.postJson(
            "/api/auth/change-password",
            json.encodeToString(payload),
            AuthActionResponseDto.serializer(),
        )
        val updated = dto.user.toDomain()
        preferencesStore.saveCachedUserProfile(updated)
        if (preferencesStore.isRememberCredentialsEnabled()) {
            val oldCreds = preferencesStore.readSavedCredentials()
            val effectiveUser = newUsername ?: oldCreds?.first ?: updated.username
            val effectivePass = newPassword ?: currentPassword
            if (effectiveUser.isNotBlank() && effectivePass.isNotBlank()) {
                preferencesStore.saveLoginCredentials(effectiveUser, effectivePass, remember = true)
            }
        }
        return updated
    }

    override suspend fun saveNvidiaApiKey(apiKey: String, validateKey: Boolean): UserProfile {
        val payload = buildJsonObject {
            put("api_key", apiKey.trim())
            put("validate_key", validateKey)
        }
        val statusDto = api.putJson(
            "/api/auth/api-key",
            json.encodeToString(payload),
            ApiKeyStatusDto.serializer(),
        )
        return fetchCurrentUser() ?: UserProfile(
            id = "",
            username = "",
            role = "member",
            hasApiKey = statusDto.hasApiKey,
            apiKeyMasked = statusDto.apiKeyMasked,
            keyHashPrefix = statusDto.keyHashPrefix,
            serverFallbackAvailable = statusDto.serverFallbackAvailable,
        )
    }

    override suspend fun deleteNvidiaApiKey(): UserProfile {
        api.delete("/api/auth/api-key")
        return fetchCurrentUser() ?: UserProfile(id = "", username = "", role = "member")
    }

    override suspend fun regenerateRecoveryCode(): String {
        val dto = api.postJson(
            "/api/auth/recovery-code/regenerate",
            "{}",
            RecoveryCodeResponseDto.serializer(),
        )
        return dto.recoveryCode
    }

    override suspend fun logout() {
        runCatching { api.postJson("/api/auth/logout", "{}", kotlinx.serialization.json.JsonObject.serializer()) }
        cookieJar.clearMemoryCache()
        csrfInterceptor.setToken("")
        preferencesStore.clearAuthTokens()
        cacheDao.clearAllMessages()
        cacheDao.clearConversations()
    }

    private suspend fun persistCsrf(token: String) {
        if (token.isNotBlank()) {
            csrfInterceptor.setToken(token)
            preferencesStore.saveCsrfToken(token)
        }
    }

    private fun UserDto.toDomain() = UserProfile(
        id = id,
        username = username,
        role = role,
        hasApiKey = hasApiKey,
        apiKeyMasked = apiKeyMasked,
        keyHashPrefix = keyHashPrefix,
        serverFallbackAvailable = serverFallbackAvailable,
    )
}
