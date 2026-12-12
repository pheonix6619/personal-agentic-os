package com.agenticos.app.data.repository

import com.agenticos.app.data.local.LocalPersonalityStore
import com.agenticos.app.domain.model.AssistantPersonality
import com.agenticos.app.domain.model.LocalPersonalityConfig
import com.agenticos.app.domain.model.ResponseStylePreferences
import com.agenticos.app.domain.repository.PersonalityRepository
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PersonalityRepositoryImpl @Inject constructor(
    private val store: LocalPersonalityStore,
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
    ): AssistantPersonality = store.saveCustomPersonality(id, name, description, instructions, activateImmediately)

    override suspend fun duplicate(sourceId: String): AssistantPersonality? = store.duplicatePersonality(sourceId)
    override suspend fun renameCustom(id: String, newName: String) = store.renameCustomPersonality(id, newName)
    override suspend fun deleteCustom(id: String) = store.deleteCustomPersonality(id)
    override suspend fun updateStyle(prefs: ResponseStylePreferences) = store.updateStylePreferences(prefs)
    override suspend fun resetStyle() = store.resetStylePreferences()
    override suspend fun exportJson(): String = store.exportConfigJson()
    override suspend fun importJson(rawJson: String): LocalPersonalityConfig = store.importConfigJson(rawJson)
}
