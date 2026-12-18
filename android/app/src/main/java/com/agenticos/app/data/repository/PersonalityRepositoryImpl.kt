package com.agenticos.app.data.repository

import com.agenticos.app.data.local.LocalPersonalityStore
import com.agenticos.app.data.remote.BackendApiClient
import com.agenticos.app.data.remote.EvolutionActionResponseDto
import com.agenticos.app.data.remote.PersonasResponseDto
import com.agenticos.app.data.remote.SinglePersonaResponseDto
import com.agenticos.app.domain.model.AssistantPersonality
import com.agenticos.app.domain.model.EvolutionLogEntry
import com.agenticos.app.domain.model.LocalPersonalityConfig
import com.agenticos.app.domain.model.ResponseStylePreferences
import com.agenticos.app.domain.repository.PersonalityRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PersonalityRepositoryImpl @Inject constructor(
    private val store: LocalPersonalityStore,
    private val apiClient: BackendApiClient,
) : PersonalityRepository {
    override fun observeConfig(): Flow<LocalPersonalityConfig> = store.observeConfig()
    override suspend fun currentConfig(): LocalPersonalityConfig = store.currentConfig()
    override suspend fun selectActive(id: String) = store.selectActivePersonality(id)
    override suspend fun setDefault(id: String) = store.setDefaultPersonality(id)
    override suspend fun applyDefaultForNewChat() = store.applyDefaultForNewChat()
    override suspend fun saveCustom(
        id: String?,
        name: String,
        description: String,
        instructions: String,
        activateImmediately: Boolean,
    ): AssistantPersonality {
        val saved = store.saveCustomPersonality(id, name, description, instructions, activateImmediately)
        runCatching {
            val body = buildJsonObject {
                put("name", saved.name)
                put("instructions", saved.instructions)
                put("ui_accent", saved.uiAccentHex)
                put("temperature_hint", saved.temperatureHint)
            }
            apiClient.putJson(
                "/api/personas/${saved.id}",
                apiClient.json.encodeToString(body),
                SinglePersonaResponseDto.serializer(),
            )
            syncFromRemote()
        }
        return saved
    }

    override suspend fun duplicate(sourceId: String): AssistantPersonality? = store.duplicatePersonality(sourceId)
    override suspend fun renameCustom(id: String, newName: String) = store.renameCustomPersonality(id, newName)
    override suspend fun deleteCustom(id: String) {
        store.deleteCustomPersonality(id)
        runCatching { apiClient.delete("/api/personas/$id") }
    }
    override suspend fun updateStyle(prefs: ResponseStylePreferences) = store.updateStylePreferences(prefs)
    override suspend fun resetStyle() = store.resetStylePreferences()
    override suspend fun exportJson(): String = store.exportConfigJson()
    override suspend fun importJson(rawJson: String): LocalPersonalityConfig = store.importConfigJson(rawJson)

    override suspend fun syncFromRemote() {
        val dto = apiClient.get("/api/personas", PersonasResponseDto.serializer())
        val mapped = dto.personas.map { p ->
            AssistantPersonality(
                id = p.id,
                name = p.name,
                description = p.description,
                instructions = p.compiledInstructions,
                isBuiltIn = p.isBuiltIn,
                uiAccentHex = p.uiAccent,
                temperatureHint = p.temperatureHint,
                sliders = p.sliders,
                rawMarkdown = p.rawMarkdown,
                pendingEvolutions = p.pendingEvolutions,
            )
        }
        val logs = dto.evolutionLog.map { l ->
            EvolutionLogEntry(
                id = l.id,
                personaId = l.personaId,
                sliderKey = l.sliderKey,
                oldVal = l.oldVal,
                newVal = l.newVal,
                reason = l.reason,
                status = l.status,
                createdAt = l.createdAt,
            )
        }
        store.mergeRemotePersonas(mapped, logs)
    }

    override suspend fun resolveEvolution(personaId: String, logId: String, approve: Boolean) {
        val body = buildJsonObject {
            put("log_id", logId)
            put("approve", approve)
        }
        apiClient.postJson(
            "/api/personas/$personaId/evolve/resolve",
            apiClient.json.encodeToString(body),
            EvolutionActionResponseDto.serializer(),
        )
        syncFromRemote()
    }

    override suspend fun rollbackEvolution(personaId: String, logId: String?) {
        val body = buildJsonObject {
            if (!logId.isNullOrBlank()) put("log_id", logId)
        }
        apiClient.postJson(
            "/api/personas/$personaId/rollback",
            apiClient.json.encodeToString(body),
            EvolutionActionResponseDto.serializer(),
        )
        syncFromRemote()
    }
}
