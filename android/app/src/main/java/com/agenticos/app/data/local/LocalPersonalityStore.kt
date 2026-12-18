package com.agenticos.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.agenticos.app.domain.model.AssistantPersonality
import com.agenticos.app.domain.model.BuiltInPersonalities
import com.agenticos.app.domain.model.EvolutionLogEntry
import com.agenticos.app.domain.model.LocalPersonalityConfig
import com.agenticos.app.domain.model.ResponseStylePreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private val Context.personalityDataStore: DataStore<Preferences> by preferencesDataStore(name = "aos_personalities")

@Singleton
class LocalPersonalityStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val json: Json,
) {
    private val configKey = stringPreferencesKey("personality_config_v1")

    fun observeConfig(): Flow<LocalPersonalityConfig> = context.personalityDataStore.data.map { prefs ->
        decodeConfig(prefs[configKey])
    }

    suspend fun currentConfig(): LocalPersonalityConfig =
        decodeConfig(context.personalityDataStore.data.first()[configKey])

    suspend fun selectActivePersonality(id: String) {
        updateConfig { cfg ->
            if (cfg.personalities.any { it.id == id }) cfg.copy(activePersonalityId = id) else cfg
        }
    }

    suspend fun setDefaultPersonality(id: String) {
        updateConfig { cfg ->
            if (cfg.personalities.any { it.id == id }) {
                cfg.copy(defaultPersonalityId = id, activePersonalityId = id)
            } else {
                cfg
            }
        }
    }

    /** Preserves user-chosen active persona; only falls back if active ID was deleted. */
    suspend fun applyDefaultForNewChat() {
        updateConfig { cfg ->
            if (cfg.personalities.any { it.id == cfg.activePersonalityId }) {
                cfg
            } else if (cfg.personalities.any { it.id == cfg.defaultPersonalityId }) {
                cfg.copy(activePersonalityId = cfg.defaultPersonalityId)
            } else {
                cfg
            }
        }
    }

    suspend fun saveCustomPersonality(
        id: String?,
        name: String,
        description: String,
        instructions: String,
        activateImmediately: Boolean = true,
    ): AssistantPersonality {
        val trimmedName = name.trim().ifBlank { "Untitled Persona" }
        val now = System.currentTimeMillis()
        val existingCustom = id?.let { target ->
            currentConfig().personalities.firstOrNull { it.id == target && !it.isBuiltIn }
        }
        val item = AssistantPersonality(
            id = existingCustom?.id ?: "custom_${UUID.randomUUID().toString().take(8)}",
            name = trimmedName,
            description = description.trim().ifBlank { "Custom assistant persona" },
            instructions = instructions.trim(),
            isBuiltIn = false,
            updatedAt = now,
        )
        updateConfig { cfg ->
            val without = cfg.personalities.filterNot { it.id == item.id }
            val nextActive = if (activateImmediately) item.id else cfg.activePersonalityId
            cfg.copy(personalities = without + item, activePersonalityId = nextActive)
        }
        return item
    }

    suspend fun duplicatePersonality(sourceId: String): AssistantPersonality? {
        val cfg = currentConfig()
        val src = cfg.personalities.firstOrNull { it.id == sourceId } ?: return null
        val copy = AssistantPersonality(
            id = "custom_${UUID.randomUUID().toString().take(8)}",
            name = "${src.name} Copy",
            description = src.description,
            instructions = src.instructions,
            isBuiltIn = false,
            updatedAt = System.currentTimeMillis(),
        )
        updateConfig { cur ->
            cur.copy(personalities = cur.personalities + copy, activePersonalityId = copy.id)
        }
        return copy
    }

    suspend fun renameCustomPersonality(id: String, newName: String) {
        val cleaned = newName.trim()
        if (cleaned.isBlank()) return
        updateConfig { cfg ->
            cfg.copy(
                personalities = cfg.personalities.map { p ->
                    if (p.id == id && !p.isBuiltIn) {
                        p.copy(name = cleaned, updatedAt = System.currentTimeMillis())
                    } else {
                        p
                    }
                },
            )
        }
    }

    suspend fun deleteCustomPersonality(id: String) {
        updateConfig { cfg ->
            val target = cfg.personalities.firstOrNull { it.id == id }
            if (target == null || target.isBuiltIn) return@updateConfig cfg
            val remaining = cfg.personalities.filterNot { it.id == id }
            val fallbackId = BuiltInPersonalities.all.first().id
            cfg.copy(
                personalities = remaining,
                activePersonalityId = if (cfg.activePersonalityId == id) fallbackId else cfg.activePersonalityId,
                defaultPersonalityId = if (cfg.defaultPersonalityId == id) fallbackId else cfg.defaultPersonalityId,
            )
        }
    }

    suspend fun updateStylePreferences(prefs: ResponseStylePreferences) {
        updateConfig { cfg -> cfg.copy(stylePrefs = prefs) }
    }

    suspend fun resetStylePreferences() {
        updateConfig { cfg -> cfg.copy(stylePrefs = ResponseStylePreferences()) }
    }

    suspend fun exportConfigJson(): String =
        json.encodeToString(LocalPersonalityConfig.serializer(), currentConfig())

    suspend fun importConfigJson(rawJson: String): LocalPersonalityConfig {
        val parsed = json.decodeFromString(LocalPersonalityConfig.serializer(), rawJson.trim())
        val normalized = normalizeConfig(parsed)
        context.personalityDataStore.edit { store ->
            store[configKey] = json.encodeToString(LocalPersonalityConfig.serializer(), normalized)
        }
        return normalized
    }

    suspend fun mergeRemotePersonas(
        remotePersonas: List<AssistantPersonality>,
        remoteLogs: List<EvolutionLogEntry>,
    ) {
        updateConfig { cfg ->
            val remoteById = remotePersonas.associateBy { it.id }
            val mergedBuiltIns = BuiltInPersonalities.all.map { base ->
                remoteById[base.id]?.let { remote ->
                    base.copy(
                        name = remote.name,
                        description = remote.description,
                        instructions = remote.instructions.ifBlank { base.instructions },
                        uiAccentHex = remote.uiAccentHex,
                        temperatureHint = remote.temperatureHint,
                        sliders = remote.sliders,
                        rawMarkdown = remote.rawMarkdown,
                        pendingEvolutions = remote.pendingEvolutions,
                    )
                } ?: base
            }
            val builtInIds = BuiltInPersonalities.all.map { it.id }.toSet()
            val remoteExtras = remotePersonas.filter { it.id !in builtInIds }
            val localExtras = cfg.personalities.filter { !it.isBuiltIn && it.id !in remoteById.keys }
            cfg.copy(
                personalities = mergedBuiltIns + remoteExtras + localExtras,
                evolutionLogs = remoteLogs,
            )
        }
    }

    private suspend fun updateConfig(transform: (LocalPersonalityConfig) -> LocalPersonalityConfig) {
        context.personalityDataStore.edit { store ->
            val current = decodeConfig(store[configKey])
            val next = normalizeConfig(transform(current))
            store[configKey] = json.encodeToString(LocalPersonalityConfig.serializer(), next)
        }
    }

    private fun decodeConfig(raw: String?): LocalPersonalityConfig {
        if (raw.isNullOrBlank()) return LocalPersonalityConfig()
        val parsed = runCatching { json.decodeFromString(LocalPersonalityConfig.serializer(), raw) }.getOrNull()
            ?: return LocalPersonalityConfig()
        return normalizeConfig(parsed)
    }

    private fun normalizeConfig(cfg: LocalPersonalityConfig): LocalPersonalityConfig {
        val existingBuiltIns = cfg.personalities.filter { it.isBuiltIn }.associateBy { it.id }
        val builtIns = BuiltInPersonalities.all.map { base ->
            existingBuiltIns[base.id]?.let { existing ->
                base.copy(
                    instructions = existing.instructions.ifBlank { base.instructions },
                    sliders = existing.sliders.ifEmpty { base.sliders },
                    rawMarkdown = existing.rawMarkdown.ifBlank { base.rawMarkdown },
                    pendingEvolutions = existing.pendingEvolutions,
                )
            } ?: base
        }
        val customOnly = cfg.personalities.filter { !it.isBuiltIn }.distinctBy { it.id }
        val merged = builtIns + customOnly
        val validIds = merged.map { it.id }.toSet()
        val active = if (cfg.activePersonalityId in validIds) cfg.activePersonalityId else BuiltInPersonalities.all.first().id
        val defId = if (cfg.defaultPersonalityId in validIds) cfg.defaultPersonalityId else BuiltInPersonalities.all.first().id
        return cfg.copy(
            activePersonalityId = active,
            defaultPersonalityId = defId,
            personalities = merged,
        )
    }
}
