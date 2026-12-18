package com.agenticos.app.domain.usecase

import com.agenticos.app.domain.model.AssistantPersonality
import com.agenticos.app.domain.model.ComposedPromptLayers
import com.agenticos.app.domain.model.LocalPersonalityConfig
import com.agenticos.app.domain.model.PromptComposer
import com.agenticos.app.domain.model.ResponseStylePreferences
import com.agenticos.app.domain.repository.PersonalityRepository
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class PersonalityManagerUseCase @Inject constructor(
    private val repo: PersonalityRepository,
) {
    fun observeConfig(): Flow<LocalPersonalityConfig> = repo.observeConfig()
    suspend fun currentConfig(): LocalPersonalityConfig = repo.currentConfig()
    suspend fun composeActiveLayers(): ComposedPromptLayers = PromptComposer.buildRequestLayers(repo.currentConfig())
    suspend fun selectActive(id: String) = repo.selectActive(id)
    suspend fun setDefault(id: String) = repo.setDefault(id)
    suspend fun applyDefaultForNewChat() = repo.applyDefaultForNewChat()
    suspend fun saveCustom(
        id: String?,
        name: String,
        description: String,
        instructions: String,
        activateImmediately: Boolean = true,
    ): AssistantPersonality = repo.saveCustom(id, name, description, instructions, activateImmediately)

    suspend fun duplicate(sourceId: String): AssistantPersonality? = repo.duplicate(sourceId)
    suspend fun renameCustom(id: String, newName: String) = repo.renameCustom(id, newName)
    suspend fun deleteCustom(id: String) = repo.deleteCustom(id)
    suspend fun updateStyle(prefs: ResponseStylePreferences) = repo.updateStyle(prefs)
    suspend fun resetStyle() = repo.resetStyle()
    suspend fun exportJson(): String = repo.exportJson()
    suspend fun importJson(rawJson: String): LocalPersonalityConfig = repo.importJson(rawJson)
    suspend fun syncFromRemote() = repo.syncFromRemote()
    suspend fun resolveEvolution(personaId: String, logId: String, approve: Boolean) =
        repo.resolveEvolution(personaId, logId, approve)

    suspend fun rollbackEvolution(personaId: String, logId: String? = null) =
        repo.rollbackEvolution(personaId, logId)
}
