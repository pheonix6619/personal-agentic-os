package com.agenticos.app.domain.usecase

import android.net.Uri
import com.agenticos.app.domain.model.AppPreferences
import com.agenticos.app.domain.model.DeclarativePluginInstall
import com.agenticos.app.domain.model.DeliverableFile
import com.agenticos.app.domain.model.McpDiscoveryResult
import com.agenticos.app.domain.model.MemoryEntry
import com.agenticos.app.domain.model.ModelEntry
import com.agenticos.app.domain.model.ModelProbeOutcome
import com.agenticos.app.domain.model.OtaReleaseInfo
import com.agenticos.app.domain.model.UserExtensions
import com.agenticos.app.domain.model.VoicePreferences
import com.agenticos.app.domain.repository.MemoryRepository
import com.agenticos.app.domain.repository.ModelRepository
import com.agenticos.app.domain.repository.SettingsRepository
import com.agenticos.app.domain.repository.WorkspaceRepository
import kotlinx.coroutines.flow.Flow
import java.io.File
import javax.inject.Inject

class ModelRouterUseCase @Inject constructor(
    private val modelRepository: ModelRepository,
) {
    suspend fun fetchRankedModels(): List<ModelEntry> = modelRepository.listModels()
    suspend fun probeNext(): ModelProbeOutcome = modelRepository.probeNextStaleModel()
    suspend fun probeAll(): Int = modelRepository.probeAllModels()
}

class MemoryVaultUseCase @Inject constructor(
    private val memoryRepository: MemoryRepository,
) {
    suspend fun search(query: String?, category: String?): List<MemoryEntry> =
        memoryRepository.listMemories(
            query = query?.trim()?.takeIf { it.isNotEmpty() },
            category = category?.takeIf { it != "all" },
        )

    suspend fun save(category: String, key: String, valueText: String, pinned: Boolean): MemoryEntry {
        val cleanKey = key.trim()
        val cleanVal = valueText.trim()
        require(cleanKey.isNotEmpty()) { "Memory key cannot be empty" }
        require(cleanVal.isNotEmpty()) { "Memory value cannot be empty" }
        return memoryRepository.upsertMemory(category, cleanKey, cleanVal, pinned)
    }

    suspend fun togglePin(memoryId: String, pinned: Boolean) =
        memoryRepository.togglePin(memoryId, pinned)

    suspend fun delete(memoryId: String) =
        memoryRepository.deleteMemory(memoryId)
}

class FilesVaultUseCase @Inject constructor(
    private val workspaceRepository: WorkspaceRepository,
) {
    suspend fun loadAllFiles(): Pair<List<DeliverableFile>, List<DeliverableFile>> {
        val deliverables = workspaceRepository.listDeliverables()
        val workspaceFiles = workspaceRepository.listWorkspaceFiles()
        return deliverables to workspaceFiles
    }

    suspend fun saveToDownloads(file: DeliverableFile): Uri =
        workspaceRepository.downloadToDevice(file)

    suspend fun fetchTempShareFile(file: DeliverableFile): File =
        workspaceRepository.fetchRawBytes(file.downloadUrl, file.filename)
}

class PreferencesAndExtensionsUseCase @Inject constructor(
    private val settingsRepository: SettingsRepository,
) {
    fun observePreferences(): Flow<AppPreferences> = settingsRepository.observePreferences()

    suspend fun updatePreferences(transform: (AppPreferences) -> AppPreferences) =
        settingsRepository.updatePreferences(transform)

    fun observeVoicePreferences(): Flow<VoicePreferences> = settingsRepository.observeVoicePreferences()

    suspend fun updateVoicePreferences(transform: (VoicePreferences) -> VoicePreferences) =
        settingsRepository.updateVoicePreferences(transform)

    suspend fun fetchExtensions(): UserExtensions = settingsRepository.fetchExtensions()

    suspend fun saveExtensions(extensions: UserExtensions): UserExtensions =
        settingsRepository.saveExtensions(extensions)

    suspend fun installPlugin(spec: DeclarativePluginInstall): UserExtensions =
        settingsRepository.installPlugin(spec)

    suspend fun uninstallPlugin(pluginId: String): UserExtensions =
        settingsRepository.uninstallPlugin(pluginId)

    suspend fun discoverMcpTools(serverId: String): McpDiscoveryResult =
        settingsRepository.discoverMcpTools(serverId)

    suspend fun exportDiagnosticsSnapshot(): String =
        settingsRepository.exportDiagnosticsSnapshot()

    suspend fun checkForAppUpdate(): OtaReleaseInfo =
        settingsRepository.checkForAppUpdate()

    suspend fun downloadVerifiedUpdateApk(
        release: OtaReleaseInfo,
        onProgress: suspend (progress: Float, downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _, _ -> },
    ): File =
        settingsRepository.downloadVerifiedUpdateApk(release, onProgress)

    suspend fun hasAskedNotificationPermission(): Boolean =
        settingsRepository.hasAskedNotificationPermission()

    suspend fun markNotificationPermissionAsked() {
        settingsRepository.markNotificationPermissionAsked()
    }
}
