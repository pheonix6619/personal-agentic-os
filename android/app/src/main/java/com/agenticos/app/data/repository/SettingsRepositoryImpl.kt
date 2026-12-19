package com.agenticos.app.data.repository

import com.agenticos.app.BuildConfig
import com.agenticos.app.data.local.AosCacheDao
import com.agenticos.app.data.local.LocalPersonalityStore
import com.agenticos.app.data.local.PreferencesStore
import com.agenticos.app.data.media.DeviceFileSaver
import com.agenticos.app.data.remote.BackendApiClient
import com.agenticos.app.data.remote.ExtensionsDto
import com.agenticos.app.data.remote.InstallPluginRequestDto
import com.agenticos.app.data.remote.InstallPluginResponseDto
import com.agenticos.app.data.remote.McpDiscoverResponseDto
import com.agenticos.app.data.remote.McpServerDto
import com.agenticos.app.data.remote.OtaReleaseDto
import com.agenticos.app.data.remote.PluginToggleDto
import com.agenticos.app.domain.model.AppPreferences
import com.agenticos.app.domain.model.DeclarativePluginInstall
import com.agenticos.app.domain.model.LocalPersonalityConfig
import com.agenticos.app.domain.model.McpDiscoveredTool
import com.agenticos.app.domain.model.McpDiscoveryResult
import com.agenticos.app.domain.model.McpServerConfig
import com.agenticos.app.domain.model.OtaReleaseInfo
import com.agenticos.app.domain.model.PluginConfig
import com.agenticos.app.domain.model.PluginTelemetryStats
import com.agenticos.app.domain.model.UserExtensions
import com.agenticos.app.domain.model.VoicePreferences
import com.agenticos.app.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    private val preferencesStore: PreferencesStore,
    private val personalityStore: LocalPersonalityStore,
    private val cacheDao: AosCacheDao,
    private val deviceFileSaver: DeviceFileSaver,
    private val api: BackendApiClient,
    private val json: Json,
) : SettingsRepository {
    override fun observePreferences(): Flow<AppPreferences> = preferencesStore.observePreferences()

    override suspend fun updatePreferences(transform: (AppPreferences) -> AppPreferences) {
        preferencesStore.updatePreferences(transform)
    }

    override fun observeVoicePreferences(): Flow<VoicePreferences> = preferencesStore.observeVoicePreferences()

    override suspend fun updateVoicePreferences(transform: (VoicePreferences) -> VoicePreferences) {
        preferencesStore.updateVoicePreferences(transform)
    }

    override suspend fun fetchExtensions(): UserExtensions {
        val dto = api.get("/api/extensions", ExtensionsDto.serializer())
        return dto.toDomain()
    }

    override suspend fun saveExtensions(extensions: UserExtensions): UserExtensions {
        val payloadDto = ExtensionsDto(
            systemPrompt = extensions.systemPrompt,
            defaultMode = extensions.defaultMode,
            quizEnabled = extensions.quizEnabled,
            mcpServers = extensions.mcpServers.map {
                McpServerDto(
                    id = it.id,
                    name = it.name,
                    url = it.url,
                    transport = it.transport,
                    enabled = it.enabled,
                    readOnly = it.readOnly,
                    authHeaderName = it.authHeaderName,
                    authToken = it.authToken,
                )
            },
            plugins = extensions.plugins.map {
                PluginToggleDto(
                    id = it.id,
                    name = it.name,
                    enabled = it.enabled,
                    description = it.description,
                    author = it.author,
                    repository = it.repository,
                    license = it.license,
                    version = it.version,
                    category = it.category,
                    requiredPermissions = it.requiredPermissions,
                    dependencies = it.dependencies,
                    resourceRequirements = it.resourceRequirements,
                    supportedModes = it.supportedModes,
                    executionScope = it.executionScope,
                    requiresConfirmation = it.requiresConfirmation,
                )
            },
        )
        val saved = api.putJson(
            "/api/extensions",
            json.encodeToString(ExtensionsDto.serializer(), payloadDto),
            ExtensionsDto.serializer(),
        )
        return saved.toDomain()
    }

    override suspend fun installPlugin(spec: DeclarativePluginInstall): UserExtensions {
        val body = InstallPluginRequestDto(
            id = spec.id,
            name = spec.name,
            description = spec.description,
            author = spec.author,
            repository = spec.repository,
            license = spec.license,
            version = spec.version,
            category = spec.category,
            requiredPermissions = spec.requiredPermissions,
            dependencies = spec.dependencies,
            resourceRequirements = spec.resourceRequirements,
            supportedModes = spec.supportedModes,
            executionScope = spec.executionScope,
            requiresConfirmation = spec.requiresConfirmation,
            mcpUrl = spec.mcpUrl,
            mcpTransport = spec.mcpTransport,
            mcpReadOnly = spec.mcpReadOnly,
        )
        api.postJson(
            "/api/extensions/plugins/install",
            json.encodeToString(InstallPluginRequestDto.serializer(), body),
            InstallPluginResponseDto.serializer(),
        )
        return fetchExtensions()
    }

    override suspend fun uninstallPlugin(pluginId: String): UserExtensions {
        api.delete("/api/extensions/plugins/$pluginId")
        return fetchExtensions()
    }

    override suspend fun discoverMcpTools(serverId: String): McpDiscoveryResult {
        val resp = api.postJson(
            "/api/extensions/mcp/$serverId/discover",
            "{}",
            McpDiscoverResponseDto.serializer(),
        )
        return McpDiscoveryResult(
            serverId = resp.serverId,
            latencyMs = resp.latencyMs,
            tools = resp.tools.map {
                McpDiscoveredTool(
                    namespacedName = it.namespacedName,
                    rawName = it.rawName,
                    description = it.description,
                    readOnly = it.readOnly,
                )
            },
        )
    }

    override suspend fun exportDiagnosticsSnapshot(): String {
        val prefs = preferencesStore.observePreferences().first()
        val personality = personalityStore.currentConfig()
        val conversations = cacheDao.listConversationsSnapshot()
        val messages = cacheDao.listMessagesSnapshot().groupBy { it.conversationId }

        val prettyJson = Json { prettyPrint = true }
        val reportObj = buildJsonObject {
            put("exported_at", Instant.now().toString())
            put("app_version_name", BuildConfig.VERSION_NAME)
            put("app_version_code", BuildConfig.VERSION_CODE)
            putJsonObject("app_config") {
                put("server_url", prefs.serverUrl)
                put("selected_model_id", prefs.selectedModelId)
                put("agent_mode_enabled", prefs.agentModeEnabled)
                put("theme_mode", prefs.themeMode.name)
                put("accent_preset", prefs.accentPreset.name)
                put("use_dynamic_color", prefs.useDynamicColor)
                put("haptics_enabled", prefs.hapticsEnabled)
                put("reduced_motion_override", prefs.reducedMotionOverride)
            }
            put(
                "personality_config",
                json.parseToJsonElement(json.encodeToString(LocalPersonalityConfig.serializer(), personality)),
            )
            put(
                "conversations",
                buildJsonArray {
                    conversations.forEach { conv ->
                        add(
                            buildJsonObject {
                                put("id", conv.id)
                                put("title", conv.title)
                                put("selected_model", conv.selectedModel)
                                put("pinned_model_id", conv.pinnedModelId ?: "")
                                put("updated_at", conv.updatedAt)
                                put(
                                    "messages",
                                    buildJsonArray {
                                        messages[conv.id].orEmpty().forEach { m ->
                                            add(
                                                buildJsonObject {
                                                    put("id", m.id)
                                                    put("role", m.role)
                                                    put("model_id", m.modelId ?: "")
                                                    put("status", m.status)
                                                    put("error_detail", m.errorDetail ?: "")
                                                    put("created_at", m.createdAt)
                                                    put("content_text", m.contentText)
                                                    if (m.thinkingText.isNotBlank()) {
                                                        put("thinking_text", m.thinkingText)
                                                    }
                                                }
                                            )
                                        }
                                    },
                                )
                            }
                        )
                    }
                },
            )
        }
        val formatted = prettyJson.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), reportObj)
        runCatching {
            deviceFileSaver.saveToDownloads(
                filename = "AgenticOS_Diagnostics.json",
                mimeType = "application/json",
                bytes = formatted.toByteArray(Charsets.UTF_8),
            )
        }
        return formatted
    }

    override suspend fun checkForAppUpdate(): OtaReleaseInfo {
        val dto = api.get("/api/app/latest", OtaReleaseDto.serializer())
        return OtaReleaseInfo(
            available = dto.available,
            versionCode = dto.versionCode,
            versionName = dto.versionName,
            sha256 = dto.sha256,
            byteSize = dto.byteSize,
            releaseNotes = dto.releaseNotes,
            downloadUrl = dto.downloadUrl,
            publishedAt = dto.publishedAt,
        )
    }

    override suspend fun downloadVerifiedUpdateApk(
        release: OtaReleaseInfo,
        onProgress: suspend (progress: Float, downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): java.io.File {
        val dest = deviceFileSaver.otaUpdateDestination(release.versionName)
        return api.downloadFileStreaming(
            relativeOrFullUrl = release.downloadUrl,
            destFile = dest,
            expectedSha256 = release.sha256,
            onProgress = onProgress,
        )
    }

    override suspend fun hasAskedNotificationPermission(): Boolean =
        preferencesStore.hasAskedNotificationPermission()

    override suspend fun markNotificationPermissionAsked() {
        preferencesStore.markNotificationPermissionAsked()
    }

    private fun ExtensionsDto.toDomain() = UserExtensions(
        systemPrompt = systemPrompt,
        defaultMode = defaultMode,
        quizEnabled = quizEnabled,
        mcpServers = mcpServers.map {
            McpServerConfig(
                id = it.id,
                name = it.name,
                url = it.url,
                transport = it.transport,
                enabled = it.enabled,
                readOnly = it.readOnly,
                authHeaderName = it.authHeaderName,
                hasAuth = it.hasAuth,
                authHint = it.authHint,
            )
        },
        plugins = plugins.map {
            PluginConfig(
                id = it.id,
                name = it.name,
                enabled = it.enabled,
                description = it.description,
                author = it.author,
                repository = it.repository,
                license = it.license,
                version = it.version,
                category = it.category,
                requiredPermissions = it.requiredPermissions,
                dependencies = it.dependencies,
                resourceRequirements = it.resourceRequirements,
                supportedModes = it.supportedModes,
                executionScope = it.executionScope,
                requiresConfirmation = it.requiresConfirmation,
                isBuiltIn = it.builtIn,
                telemetry = PluginTelemetryStats(
                    runsCount = it.telemetry.runsCount,
                    avgDurationMs = it.telemetry.avgDurationMs,
                    lastStatus = it.telemetry.lastStatus,
                    lastRunAt = it.telemetry.lastRunAt,
                ),
            )
        },
        updatedAt = updatedAt,
        canEditGlobalPrompt = canEditGlobalPrompt,
        canUseStdioMcp = canUseStdioMcp,
    )
}
