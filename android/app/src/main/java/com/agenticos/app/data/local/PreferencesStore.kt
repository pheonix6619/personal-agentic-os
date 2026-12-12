package com.agenticos.app.data.local

import android.content.Context
import com.agenticos.app.BuildConfig
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.agenticos.app.domain.model.AccentPreset
import com.agenticos.app.domain.model.AppPreferences
import com.agenticos.app.domain.model.ThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import javax.inject.Inject
import javax.inject.Singleton

private val Context.aosDataStore: DataStore<Preferences> by preferencesDataStore(name = "aos_prefs")

@Singleton
class PreferencesStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val crypto: KeystoreCrypto,
) {
    private object Keys {
        val serverUrl = stringPreferencesKey("server_url")
        val themeMode = stringPreferencesKey("theme_mode")
        val accentPreset = stringPreferencesKey("accent_preset")
        val useDynamicColor = booleanPreferencesKey("use_dynamic_color")
        val hapticsEnabled = booleanPreferencesKey("haptics_enabled")
        val reducedMotionOverride = booleanPreferencesKey("reduced_motion_override")
        val selectedModelId = stringPreferencesKey("selected_model_id")
        val agentModeEnabled = booleanPreferencesKey("agent_mode_default_chat_v1")
        val tutorialCompleted = booleanPreferencesKey("tutorial_completed_v13")
        val encryptedSessionCookie = stringPreferencesKey("enc_session_cookie")
        val encryptedCsrfToken = stringPreferencesKey("enc_csrf_token")
    }

    val defaultServerUrl = BuildConfig.DEFAULT_SERVER_URL

    fun observePreferences(): Flow<AppPreferences> = context.aosDataStore.data.map { prefs ->
        AppPreferences(
            serverUrl = prefs[Keys.serverUrl] ?: defaultServerUrl,
            themeMode = runCatching { ThemeMode.valueOf(prefs[Keys.themeMode] ?: "") }.getOrDefault(ThemeMode.DARK),
            accentPreset = runCatching { AccentPreset.valueOf(prefs[Keys.accentPreset] ?: "") }.getOrDefault(AccentPreset.SAGE_EMERALD),
            useDynamicColor = prefs[Keys.useDynamicColor] ?: false,
            hapticsEnabled = prefs[Keys.hapticsEnabled] ?: true,
            reducedMotionOverride = prefs[Keys.reducedMotionOverride] ?: false,
            selectedModelId = prefs[Keys.selectedModelId] ?: "auto",
            agentModeEnabled = prefs[Keys.agentModeEnabled] ?: false,
            tutorialCompleted = prefs[Keys.tutorialCompleted] ?: false,
        )
    }

    suspend fun updatePreferences(transform: (AppPreferences) -> AppPreferences) {
        context.aosDataStore.edit { prefs ->
            val current = AppPreferences(
                serverUrl = prefs[Keys.serverUrl] ?: defaultServerUrl,
                themeMode = runCatching { ThemeMode.valueOf(prefs[Keys.themeMode] ?: "") }.getOrDefault(ThemeMode.DARK),
                accentPreset = runCatching { AccentPreset.valueOf(prefs[Keys.accentPreset] ?: "") }.getOrDefault(AccentPreset.SAGE_EMERALD),
                useDynamicColor = prefs[Keys.useDynamicColor] ?: false,
                hapticsEnabled = prefs[Keys.hapticsEnabled] ?: true,
                reducedMotionOverride = prefs[Keys.reducedMotionOverride] ?: false,
                selectedModelId = prefs[Keys.selectedModelId] ?: "auto",
                agentModeEnabled = prefs[Keys.agentModeEnabled] ?: false,
                tutorialCompleted = prefs[Keys.tutorialCompleted] ?: false,
            )
            val updated = transform(current)
            prefs[Keys.serverUrl] = updated.serverUrl.trim().trimEnd('/')
            prefs[Keys.themeMode] = updated.themeMode.name
            prefs[Keys.accentPreset] = updated.accentPreset.name
            prefs[Keys.useDynamicColor] = updated.useDynamicColor
            prefs[Keys.hapticsEnabled] = updated.hapticsEnabled
            prefs[Keys.reducedMotionOverride] = updated.reducedMotionOverride
            prefs[Keys.selectedModelId] = updated.selectedModelId.ifBlank { "auto" }
            prefs[Keys.agentModeEnabled] = updated.agentModeEnabled
            prefs[Keys.tutorialCompleted] = updated.tutorialCompleted
        }
    }

    suspend fun currentServerUrl(): String =
        (context.aosDataStore.data.first()[Keys.serverUrl] ?: defaultServerUrl).trim().trimEnd('/')

    fun readSessionCookieSync(): String = runBlocking {
        val enc = context.aosDataStore.data.first()[Keys.encryptedSessionCookie].orEmpty()
        crypto.decrypt(enc)
    }

    fun readCsrfTokenSync(): String = runBlocking {
        val enc = context.aosDataStore.data.first()[Keys.encryptedCsrfToken].orEmpty()
        crypto.decrypt(enc)
    }

    suspend fun saveSessionCookie(cookieHeaderValue: String) {
        val encrypted = crypto.encrypt(cookieHeaderValue)
        context.aosDataStore.edit { it[Keys.encryptedSessionCookie] = encrypted }
    }

    suspend fun saveCsrfToken(csrfToken: String) {
        val encrypted = crypto.encrypt(csrfToken)
        context.aosDataStore.edit { it[Keys.encryptedCsrfToken] = encrypted }
    }

    suspend fun clearAuthTokens() {
        context.aosDataStore.edit {
            it.remove(Keys.encryptedSessionCookie)
            it.remove(Keys.encryptedCsrfToken)
        }
    }
}
