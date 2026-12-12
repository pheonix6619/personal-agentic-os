package com.agenticos.app.data.repository

import android.net.Uri
import com.agenticos.app.data.media.DeviceFileSaver
import com.agenticos.app.data.remote.ArtifactListDto
import com.agenticos.app.data.remote.BackendApiClient
import com.agenticos.app.data.remote.MemoryDto
import com.agenticos.app.data.remote.MemoryListDto
import com.agenticos.app.data.remote.MemorySingleDto
import com.agenticos.app.data.remote.ModelListDto
import com.agenticos.app.data.remote.ProbeResponseDto
import com.agenticos.app.data.remote.WorkspaceFileListDto
import com.agenticos.app.domain.model.DeliverableFile
import com.agenticos.app.domain.model.MemoryEntry
import com.agenticos.app.domain.model.ModelEntry
import com.agenticos.app.domain.model.ModelProbeOutcome
import com.agenticos.app.domain.repository.MemoryRepository
import com.agenticos.app.domain.repository.ModelRepository
import com.agenticos.app.domain.repository.WorkspaceRepository
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ModelRepositoryImpl @Inject constructor(
    private val api: BackendApiClient,
) : ModelRepository {
    override suspend fun listModels(): List<ModelEntry> {
        val dto = api.get("/api/models", ModelListDto.serializer())
        return dto.models.map {
            ModelEntry(
                modelId = it.modelId,
                providerId = it.providerId,
                displayName = it.displayName,
                supportsVision = it.supportsVision,
                supportsToolCalling = it.supportsToolCalling,
                contextWindowTokens = it.contextWindowTokens,
                status = it.status,
                circuitState = it.circuitState,
                ewmaTtftMs = it.ewmaTtftMs,
                ewmaTotalMs = it.ewmaTotalMs,
                lastProbeAt = it.lastProbeAt,
                lastErrorCode = it.lastErrorCode,
            )
        }
    }

    override suspend fun probeNextStaleModel(): ModelProbeOutcome {
        val dto = api.postJson("/api/models/probe", "{}", ProbeResponseDto.serializer())
        return ModelProbeOutcome(
            modelId = dto.modelId,
            status = dto.status,
            latencyMs = dto.latencyMs,
            message = dto.message,
        )
    }

    override suspend fun probeAllModels(): Int {
        val obj = api.postJson("/api/models/probe-all", "{}", JsonObject.serializer())
        return obj["models_count"]?.toString()?.toIntOrNull() ?: 0
    }
}

@Singleton
class MemoryRepositoryImpl @Inject constructor(
    private val api: BackendApiClient,
    private val json: Json,
) : MemoryRepository {
    override suspend fun listMemories(query: String?, category: String?): List<MemoryEntry> {
        val params = buildList {
            if (!query.isNullOrBlank()) add("q=${URLEncoder.encode(query, "UTF-8")}")
            if (!category.isNullOrBlank()) add("category=${URLEncoder.encode(category, "UTF-8")}")
        }
        val suffix = if (params.isEmpty()) "" else "?${params.joinToString("&")}"
        val dto = api.get("/api/memory$suffix", MemoryListDto.serializer())
        return dto.memories.map { it.toDomain() }
    }

    override suspend fun upsertMemory(
        category: String,
        key: String,
        valueText: String,
        pinned: Boolean,
    ): MemoryEntry {
        val payload = buildJsonObject {
            put("category", category)
            put("key", key)
            put("value_text", valueText)
            put("pinned", pinned)
        }
        val dto = api.postJson("/api/memory", json.encodeToString(payload), MemorySingleDto.serializer())
        return dto.memory.toDomain()
    }

    override suspend fun togglePin(memoryId: String, pinned: Boolean) {
        val payload = buildJsonObject { put("pinned", pinned) }
        api.patchJson("/api/memory/$memoryId", json.encodeToString(payload), JsonObject.serializer())
    }

    override suspend fun deleteMemory(memoryId: String) {
        api.delete("/api/memory/$memoryId")
    }

    private fun MemoryDto.toDomain() = MemoryEntry(
        id = id,
        category = category,
        memKey = memKey,
        valueText = valueText,
        pinned = pinned == 1,
        updatedAt = updatedAt,
    )
}

@Singleton
class WorkspaceRepositoryImpl @Inject constructor(
    private val api: BackendApiClient,
    private val deviceFileSaver: DeviceFileSaver,
) : WorkspaceRepository {
    override suspend fun listDeliverables(): List<DeliverableFile> {
        val dto = api.get("/api/artifacts", ArtifactListDto.serializer())
        return dto.artifacts.map {
            DeliverableFile(
                id = it.id,
                filename = it.filename,
                relPath = it.relPath,
                mimeType = it.mimeType,
                byteSize = it.byteSize,
                downloadUrl = it.downloadUrl,
                source = "deliverable",
                createdAt = it.createdAt,
                isImage = it.mimeType.startsWith("image/"),
                expiresAt = it.expiresAtIso,
            )
        }
    }

    override suspend fun listWorkspaceFiles(): List<DeliverableFile> {
        val dto = api.get("/api/workspace/files", WorkspaceFileListDto.serializer())
        return dto.files.map {
            DeliverableFile(
                id = "ws:${it.path}",
                filename = it.filename,
                relPath = it.path,
                mimeType = it.mimeType,
                byteSize = it.byteSize,
                downloadUrl = it.downloadUrl,
                source = "workspace",
                createdAt = it.modifiedAt,
                isImage = it.isImage,
                expiresAt = it.expiresAt,
            )
        }
    }

    override suspend fun downloadToDevice(file: DeliverableFile): Uri {
        val (bytes, serverMime) = api.downloadBytes(file.downloadUrl)
        val mime = serverMime?.substringBefore(";")?.takeIf { it.isNotBlank() } ?: file.mimeType
        return deviceFileSaver.saveToDownloads(file.filename, mime, bytes)
    }

    override suspend fun fetchRawBytes(downloadUrl: String, filename: String): File {
        val (bytes, _) = api.downloadBytes(downloadUrl)
        return deviceFileSaver.writeTempShareFile(filename, bytes)
    }
}
