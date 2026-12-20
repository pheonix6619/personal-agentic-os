package com.agenticos.app.data.local

import android.content.Context
import com.agenticos.app.BuildConfig
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.agenticos.app.domain.model.AccentPreset
import com.agenticos.app.domain.model.AppPreferences
import com.agenticos.app.domain.model.PersonaVoiceProfile
import com.agenticos.app.domain.model.ThemeMode
import com.agenticos.app.domain.model.UserProfile
import com.agenticos.app.domain.model.VoiceEngineType
import com.agenticos.app.domain.model.VoiceLanguage
import com.agenticos.app.domain.model.VoicePreferences
import org.json.JSONObject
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
        val thinkingEnabled = booleanPreferencesKey("thinking_enabled_v18")
        val toolsEnabled = booleanPreferencesKey("tools_enabled_v18")
        val tutorialCompleted = booleanPreferencesKey("tutorial_completed_v13")
        val encryptedSessionCookie = stringPreferencesKey("enc_session_cookie")
        val encryptedCsrfToken = stringPreferencesKey("enc_csrf_token")
        val encryptedSavedUsername = stringPreferencesKey("enc_saved_username")
        val encryptedSavedPassword = stringPreferencesKey("enc_saved_password")
        val rememberCredentials = booleanPreferencesKey("remember_credentials_v1")
        val cachedUserId = stringPreferencesKey("cached_user_id_v1")
        val cachedUsername = stringPreferencesKey("cached_username_v1")
        val cachedUserRole = stringPreferencesKey("cached_user_role_v1")
        val cachedUserHasKey = booleanPreferencesKey("cached_user_has_key_v1")
        val cachedUserKeyMasked = stringPreferencesKey("cached_user_key_masked_v1")
        val cachedUserKeyPrefix = stringPreferencesKey("cached_user_key_prefix_v1")
        val voiceSttEngine = stringPreferencesKey("voice_stt_engine_v210")
        val voiceTtsEngine = stringPreferencesKey("voice_tts_engine_v210")
        val voiceLanguage = stringPreferencesKey("voice_language_v2")
        val voiceSpeed = floatPreferencesKey("voice_speed_v2")
        val voiceAutoSpeak = booleanPreferencesKey("voice_auto_speak_v2")
        val voicePreferOfflineSystemStt = booleanPreferencesKey("voice_prefer_offline_sys_stt_v208")
        val voiceSystemName = stringPreferencesKey("voice_system_name_v2")
        val voiceSttModelId = stringPreferencesKey("voice_stt_model_id_v210")
        val voiceTtsModelId = stringPreferencesKey("voice_tts_model_id_v210")
        val voicePersonaProfilesJson = stringPreferencesKey("voice_persona_profiles_v2")
        val notificationPromptShown = booleanPreferencesKey("notif_prompt_shown_v1")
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
            thinkingEnabled = prefs[Keys.thinkingEnabled] ?: true,
            toolsEnabled = prefs[Keys.toolsEnabled] ?: true,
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
                thinkingEnabled = prefs[Keys.thinkingEnabled] ?: true,
                toolsEnabled = prefs[Keys.toolsEnabled] ?: true,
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
            prefs[Keys.thinkingEnabled] = updated.thinkingEnabled
            prefs[Keys.toolsEnabled] = updated.toolsEnabled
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
            it.remove(Keys.cachedUserId)
            it.remove(Keys.cachedUsername)
            it.remove(Keys.cachedUserRole)
            it.remove(Keys.cachedUserHasKey)
            it.remove(Keys.cachedUserKeyMasked)
            it.remove(Keys.cachedUserKeyPrefix)
        }
    }

    fun hasSavedSessionSync(): Boolean = runBlocking {
        val prefs = context.aosDataStore.data.first()
        val hasCookie = crypto.decrypt(prefs[Keys.encryptedSessionCookie].orEmpty()).isNotBlank()
        if (hasCookie) return@runBlocking true
        val remember = prefs[Keys.rememberCredentials] ?: true
        if (!remember) return@runBlocking false
        val user = crypto.decrypt(prefs[Keys.encryptedSavedUsername].orEmpty())
        val pass = crypto.decrypt(prefs[Keys.encryptedSavedPassword].orEmpty())
        user.isNotBlank() && pass.isNotBlank()
    }

    suspend fun saveLoginCredentials(username: String, password: String, remember: Boolean) {
        context.aosDataStore.edit {
            it[Keys.rememberCredentials] = remember
            if (remember && username.isNotBlank() && password.isNotBlank()) {
                it[Keys.encryptedSavedUsername] = crypto.encrypt(username.trim())
                it[Keys.encryptedSavedPassword] = crypto.encrypt(password)
            } else if (!remember) {
                it.remove(Keys.encryptedSavedUsername)
                it.remove(Keys.encryptedSavedPassword)
            }
        }
    }

    suspend fun readSavedCredentials(): Pair<String, String>? {
        val prefs = context.aosDataStore.data.first()
        val remember = prefs[Keys.rememberCredentials] ?: true
        if (!remember) return null
        val user = crypto.decrypt(prefs[Keys.encryptedSavedUsername].orEmpty())
        val pass = crypto.decrypt(prefs[Keys.encryptedSavedPassword].orEmpty())
        return if (user.isNotBlank() && pass.isNotBlank()) user to pass else null
    }

    suspend fun isRememberCredentialsEnabled(): Boolean =
        context.aosDataStore.data.first()[Keys.rememberCredentials] ?: true

    suspend fun hasAskedNotificationPermission(): Boolean =
        context.aosDataStore.data.first()[Keys.notificationPromptShown] ?: false

    suspend fun markNotificationPermissionAsked() {
        context.aosDataStore.edit { it[Keys.notificationPromptShown] = true }
    }

    suspend fun saveCachedUserProfile(user: UserProfile) {
        if (user.id.isBlank() || user.username.isBlank()) return
        context.aosDataStore.edit {
            it[Keys.cachedUserId] = user.id
            it[Keys.cachedUsername] = user.username
            it[Keys.cachedUserRole] = user.role
            it[Keys.cachedUserHasKey] = user.hasApiKey
            it[Keys.cachedUserKeyMasked] = user.apiKeyMasked.orEmpty()
            it[Keys.cachedUserKeyPrefix] = user.keyHashPrefix.orEmpty()
        }
    }

    suspend fun readCachedUserProfile(): UserProfile? {
        val prefs = context.aosDataStore.data.first()
        val id = prefs[Keys.cachedUserId].orEmpty()
        val username = prefs[Keys.cachedUsername].orEmpty()
        if (id.isBlank() || username.isBlank()) return null
        return UserProfile(
            id = id,
            username = username,
            role = prefs[Keys.cachedUserRole] ?: "member",
            hasApiKey = prefs[Keys.cachedUserHasKey] ?: false,
            apiKeyMasked = prefs[Keys.cachedUserKeyMasked].orEmpty(),
            keyHashPrefix = prefs[Keys.cachedUserKeyPrefix].orEmpty(),
        )
    }

    fun observeVoicePreferences(): Flow<VoicePreferences> = context.aosDataStore.data.map { prefs ->
        parseVoicePreferences(prefs)
    }

    suspend fun updateVoicePreferences(transform: (VoicePreferences) -> VoicePreferences) {
        context.aosDataStore.edit { prefs ->
            val current = parseVoicePreferences(prefs)
            val updated = transform(current)
            prefs[Keys.voiceSttEngine] = updated.sttEngine.name
            prefs[Keys.voiceTtsEngine] = updated.ttsEngine.name
            prefs[Keys.voiceLanguage] = updated.language.name
            prefs[Keys.voiceSpeed] = updated.speechSpeed.coerceIn(0.75f, 1.5f)
            prefs[Keys.voiceAutoSpeak] = updated.autoSpeakReplies
            prefs[Keys.voicePreferOfflineSystemStt] = updated.preferOfflineSystemStt
            prefs[Keys.voiceSystemName] = updated.selectedSystemVoiceName
            prefs[Keys.voiceSttModelId] = updated.activeSttModelId
            prefs[Keys.voiceTtsModelId] = updated.activeTtsModelId
            prefs[Keys.voicePersonaProfilesJson] = encodePersonaVoiceMap(updated.personaVoiceOverrides)
        }
    }

    private fun parseVoicePreferences(prefs: Preferences): VoicePreferences = VoicePreferences(
        sttEngine = runCatching { VoiceEngineType.valueOf(prefs[Keys.voiceSttEngine].orEmpty()) }
            .getOrDefault(VoiceEngineType.SERVER_NIM),
        ttsEngine = runCatching { VoiceEngineType.valueOf(prefs[Keys.voiceTtsEngine].orEmpty()) }
            .getOrDefault(VoiceEngineType.SERVER_NIM),
        language = runCatching { VoiceLanguage.valueOf(prefs[Keys.voiceLanguage].orEmpty()) }
            .getOrDefault(VoiceLanguage.EN_IN),
        speechSpeed = (prefs[Keys.voiceSpeed] ?: 1.02f).coerceIn(0.75f, 1.5f),
        autoSpeakReplies = prefs[Keys.voiceAutoSpeak] ?: false,
        preferOfflineSystemStt = prefs[Keys.voicePreferOfflineSystemStt] ?: true,
        selectedSystemVoiceName = prefs[Keys.voiceSystemName].orEmpty(),
        activeSttModelId = prefs[Keys.voiceSttModelId]?.takeIf { it.isNotBlank() } ?: "zipformer_en_in_int8",
        activeTtsModelId = prefs[Keys.voiceTtsModelId]?.takeIf { it.isNotBlank() } ?: "kokoro_multi_lang_int8",
        personaVoiceOverrides = decodePersonaVoiceMap(prefs[Keys.voicePersonaProfilesJson].orEmpty()),
    )

    private fun encodePersonaVoiceMap(map: Map<String, PersonaVoiceProfile>): String {
        val root = JSONObject()
        map.forEach { (id, prof) ->
            root.put(
                id,
                JSONObject().apply {
                    put("sid", prof.kokoroSpeakerId)
                    put("magpie", prof.magpieVoice)
                    put("speed", prof.baseSpeed.toDouble())
                    put("pitch", prof.basePitch.toDouble())
                    put("pause", prof.pauseMultiplier.toDouble())
                }
            )
        }
        return root.toString()
    }

    private fun decodePersonaVoiceMap(raw: String): Map<String, PersonaVoiceProfile> {
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            val result = mutableMapOf<String, PersonaVoiceProfile>()
            for (key in root.keys()) {
                val obj = root.optJSONObject(key) ?: continue
                result[key] = PersonaVoiceProfile(
                    kokoroSpeakerId = obj.optInt("sid", 26),
                    magpieVoice = obj.optString("magpie", "Magpie-Multilingual.EN-US.Aria")
                        .ifBlank { "Magpie-Multilingual.EN-US.Aria" },
                    baseSpeed = obj.optDouble("speed", 1.02).toFloat().coerceIn(0.6f, 1.6f),
                    basePitch = obj.optDouble("pitch", 1.0).toFloat().coerceIn(0.6f, 1.6f),
                    pauseMultiplier = obj.optDouble("pause", 1.0).toFloat().coerceIn(0.6f, 2.0f),
                )
            }
            result
        }.getOrDefault(emptyMap())
    }
}
