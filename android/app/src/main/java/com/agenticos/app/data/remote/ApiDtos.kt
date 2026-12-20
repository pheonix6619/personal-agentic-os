package com.agenticos.app.data.remote

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

object FlexBooleanSerializer : KSerializer<Boolean> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("FlexBoolean", PrimitiveKind.BOOLEAN)
    override fun serialize(encoder: Encoder, value: Boolean) = encoder.encodeBoolean(value)
    override fun deserialize(decoder: Decoder): Boolean {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeBoolean()
        val elem = jsonDecoder.decodeJsonElement() as? JsonPrimitive ?: return false
        return elem.booleanOrNull ?: ((elem.intOrNull ?: 0) != 0)
    }
}

@Serializable
data class HealthDto(
    val status: String = "unknown",
    val sqlite: String = "unknown",
    @SerialName("rss_mb") val rssMb: Double? = null,
    @SerialName("models_closed") val modelsClosed: Int = 0,
    @SerialName("models_open") val modelsOpen: Int = 0,
    @SerialName("nvidia_key_configured") val nvidiaKeyConfigured: Boolean = false,
)

@Serializable
data class AuthStatusDto(
    val initialized: Boolean = true,
    @SerialName("allow_registration") val allowRegistration: Boolean = true,
)

@Serializable
data class UserDto(
    val id: String,
    val username: String,
    val role: String = "member",
    @SerialName("has_api_key") val hasApiKey: Boolean = false,
    @SerialName("api_key_masked") val apiKeyMasked: String? = null,
    @SerialName("key_hash_prefix") val keyHashPrefix: String? = null,
    @SerialName("server_fallback_available") val serverFallbackAvailable: Boolean = false,
)

@Serializable
data class ApiKeyStatusDto(
    val ok: Boolean = true,
    @SerialName("has_api_key") val hasApiKey: Boolean = false,
    @SerialName("api_key_masked") val apiKeyMasked: String? = null,
    @SerialName("key_hash_prefix") val keyHashPrefix: String? = null,
    @SerialName("server_fallback_available") val serverFallbackAvailable: Boolean = false,
)

@Serializable
data class AuthMeDto(
    val user: UserDto? = null,
    @SerialName("csrf_token") val csrfToken: String? = null,
)

@Serializable
data class AuthActionResponseDto(
    val user: UserDto,
    @SerialName("csrf_token") val csrfToken: String = "",
    @SerialName("recovery_code") val recoveryCode: String? = null,
)

@Serializable
data class RecoveryCodeResponseDto(
    @SerialName("recovery_code") val recoveryCode: String,
)

@Serializable
data class ConversationDto(
    val id: String,
    val title: String,
    @SerialName("selected_model") val selectedModel: String = "auto",
    @SerialName("pinned_model_id") val pinnedModelId: String? = null,
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class ConversationListDto(
    val conversations: List<ConversationDto> = emptyList(),
)

@Serializable
data class ConversationSingleDto(
    val conversation: ConversationDto,
)

@Serializable
data class AttachmentDto(
    val id: String,
    val filename: String = "",
    @SerialName("mime_type") val mimeType: String = "image/jpeg",
    @SerialName("byte_size") val byteSize: Long = 0,
    val url: String = "",
)

@Serializable
data class ReferenceDto(
    val type: String = "web",
    val title: String = "",
    val url: String = "",
    val detail: String = "",
)

@Serializable
data class ToolRunDto(
    @SerialName("step_no") val stepNo: Int = 0,
    @SerialName("tool_name") val toolName: String = "",
    val status: String = "completed",
    @SerialName("duration_ms") val durationMs: Int? = null,
    @SerialName("output_preview") val outputPreview: String = "",
)

@Serializable
data class PromptBranchSiblingDto(
    val id: String,
    @SerialName("branch_index") val branchIndex: Int = 0,
    @SerialName("content_text") val contentText: String = "",
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class PromptTreeBranchDto(
    val id: String,
    val label: String,
    val intent: String = "general",
    val kind: String = "reason",
    val status: String = "completed",
)

@Serializable
data class PromptTreeDto(
    val root: String = "",
    val intent: String = "general",
    @SerialName("execution_mode") val executionMode: String = "direct",
    val branches: List<PromptTreeBranchDto> = emptyList(),
)

@Serializable
data class MessageDto(
    val id: String,
    val role: String,
    @SerialName("content_text") val contentText: String = "",
    @SerialName("model_id") val modelId: String? = null,
    val status: String = "completed",
    @SerialName("thinking_text") val thinkingText: String = "",
    @SerialName("error_detail") val errorDetail: String? = null,
    val attachments: List<AttachmentDto> = emptyList(),
    val references: List<ReferenceDto> = emptyList(),
    @SerialName("tool_runs") val toolRuns: List<ToolRunDto> = emptyList(),
    @SerialName("branch_index") val branchIndex: Int = 0,
    @SerialName("sibling_count") val siblingCount: Int = 1,
    val siblings: List<PromptBranchSiblingDto> = emptyList(),
    @SerialName("prompt_tree") val promptTree: PromptTreeDto? = null,
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class ConversationDetailDto(
    val conversation: ConversationDto,
    val messages: List<MessageDto> = emptyList(),
)

@Serializable
data class ModelDto(
    @SerialName("model_id") val modelId: String,
    @SerialName("provider_id") val providerId: String = "nvidia_nim",
    @SerialName("display_name") val displayName: String,
    @Serializable(with = FlexBooleanSerializer::class)
    @SerialName("supports_vision") val supportsVision: Boolean = false,
    @Serializable(with = FlexBooleanSerializer::class)
    @SerialName("supports_tool_calling") val supportsToolCalling: Boolean = false,
    @SerialName("context_window_tokens") val contextWindowTokens: Int = 131072,
    val status: String = "active",
    @SerialName("circuit_state") val circuitState: String = "CLOSED",
    @SerialName("ewma_ttft_ms") val ewmaTtftMs: Double? = null,
    @SerialName("ewma_total_ms") val ewmaTotalMs: Double? = null,
    @SerialName("last_probe_at") val lastProbeAt: Long = 0,
    @SerialName("last_error_code") val lastErrorCode: String? = null,
)

@Serializable
data class ModelListDto(
    val models: List<ModelDto> = emptyList(),
)

@Serializable
data class ProbeResponseDto(
    @SerialName("model_id") val modelId: String = "",
    val status: String = "ok",
    @SerialName("latency_ms") val latencyMs: Int? = null,
    val message: String = "",
)

@Serializable
data class MemoryDto(
    val id: String,
    val category: String = "fact",
    @SerialName("mem_key") val memKey: String,
    @SerialName("value_text") val valueText: String,
    val pinned: Int = 0,
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class MemoryListDto(
    val memories: List<MemoryDto> = emptyList(),
)

@Serializable
data class MemorySingleDto(
    val memory: MemoryDto,
)

@Serializable
data class ArtifactDto(
    val id: String,
    val filename: String,
    @SerialName("rel_path") val relPath: String = "",
    @SerialName("mime_type") val mimeType: String = "application/octet-stream",
    @SerialName("byte_size") val byteSize: Long = 0,
    @SerialName("download_url") val downloadUrl: String = "",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("expires_at_iso") val expiresAtIso: String? = null,
)

@Serializable
data class ArtifactListDto(
    val artifacts: List<ArtifactDto> = emptyList(),
)

@Serializable
data class WorkspaceFileDto(
    val path: String,
    val filename: String,
    @SerialName("byte_size") val byteSize: Long = 0,
    @SerialName("mime_type") val mimeType: String = "application/octet-stream",
    @SerialName("is_image") val isImage: Boolean = false,
    @SerialName("modified_at") val modifiedAt: String = "",
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("download_url") val downloadUrl: String = "",
)

@Serializable
data class WorkspaceFileListDto(
    val files: List<WorkspaceFileDto> = emptyList(),
)

@Serializable
data class McpServerDto(
    val id: String,
    val name: String,
    val url: String,
    val transport: String = "http",
    val enabled: Boolean = true,
    @SerialName("read_only") val readOnly: Boolean = false,
    @SerialName("auth_header_name") val authHeaderName: String = "Authorization",
    @SerialName("auth_token") val authToken: String = "",
    @SerialName("has_auth") val hasAuth: Boolean = false,
    @SerialName("auth_hint") val authHint: String = "",
)

@Serializable
data class PluginTelemetryDto(
    @SerialName("runs_count") val runsCount: Int = 0,
    @SerialName("avg_duration_ms") val avgDurationMs: Int = 0,
    @SerialName("last_status") val lastStatus: String = "",
    @SerialName("last_run_at") val lastRunAt: String = "",
)

@Serializable
data class PluginToggleDto(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val description: String = "",
    val author: String = "",
    val repository: String = "",
    val license: String = "",
    val version: String = "1.0.0",
    val category: String = "productivity",
    @SerialName("required_permissions") val requiredPermissions: List<String> = emptyList(),
    val dependencies: List<String> = emptyList(),
    @SerialName("resource_requirements") val resourceRequirements: String = "",
    @SerialName("supported_modes") val supportedModes: List<String> = listOf("chat", "agent"),
    @SerialName("execution_scope") val executionScope: String = "server",
    @SerialName("requires_confirmation") val requiresConfirmation: Boolean = false,
    @SerialName("built_in") val builtIn: Boolean = true,
    val telemetry: PluginTelemetryDto = PluginTelemetryDto(),
)

@Serializable
data class ExtensionsDto(
    @SerialName("system_prompt") val systemPrompt: String = "",
    @SerialName("default_mode") val defaultMode: String = "agent",
    @SerialName("quiz_enabled") val quizEnabled: Boolean = true,
    @SerialName("mcp_servers") val mcpServers: List<McpServerDto> = emptyList(),
    val plugins: List<PluginToggleDto> = emptyList(),
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("can_edit_global_prompt") val canEditGlobalPrompt: Boolean = false,
    @SerialName("can_use_stdio_mcp") val canUseStdioMcp: Boolean = false,
)

@Serializable
data class InstallPluginRequestDto(
    val id: String,
    val name: String,
    val description: String = "",
    val author: String = "Community",
    val repository: String = "",
    val license: String = "MIT",
    val version: String = "1.0.0",
    val category: String = "productivity",
    @SerialName("required_permissions") val requiredPermissions: List<String> = emptyList(),
    val dependencies: List<String> = emptyList(),
    @SerialName("resource_requirements") val resourceRequirements: String = "Low",
    @SerialName("supported_modes") val supportedModes: List<String> = listOf("chat", "agent"),
    @SerialName("execution_scope") val executionScope: String = "mcp",
    @SerialName("requires_confirmation") val requiresConfirmation: Boolean = true,
    @SerialName("mcp_url") val mcpUrl: String = "",
    @SerialName("mcp_transport") val mcpTransport: String = "http",
    @SerialName("mcp_read_only") val mcpReadOnly: Boolean = false,
)

@Serializable
data class InstallPluginResponseDto(
    val ok: Boolean = false,
    @SerialName("plugin_id") val pluginId: String = "",
)

@Serializable
data class McpDiscoveredToolDto(
    @SerialName("namespaced_name") val namespacedName: String = "",
    @SerialName("raw_name") val rawName: String = "",
    val description: String = "",
    @SerialName("read_only") val readOnly: Boolean = false,
)

@Serializable
data class McpDiscoverResponseDto(
    val ok: Boolean = false,
    @SerialName("server_id") val serverId: String = "",
    @SerialName("latency_ms") val latencyMs: Int = 0,
    @SerialName("tools_count") val toolsCount: Int = 0,
    val tools: List<McpDiscoveredToolDto> = emptyList(),
)

@Serializable
data class OtaReleaseDto(
    val available: Boolean = false,
    @SerialName("version_code") val versionCode: Int = 0,
    @SerialName("version_name") val versionName: String = "",
    val sha256: String = "",
    @SerialName("byte_size") val byteSize: Long = 0,
    @SerialName("release_notes") val releaseNotes: String = "",
    @SerialName("download_url") val downloadUrl: String = "/api/app/download",
    @SerialName("published_at") val publishedAt: String = "",
)

@Serializable
data class PersonaDto(
    val id: String,
    val name: String,
    @SerialName("is_built_in") val isBuiltIn: Boolean = false,
    @SerialName("ui_accent") val uiAccent: String = "#14B8A6",
    @SerialName("temperature_hint") val temperatureHint: Double = 0.45,
    val description: String = "",
    val sliders: Map<String, Float> = emptyMap(),
    @SerialName("compiled_instructions") val compiledInstructions: String = "",
    @SerialName("raw_markdown") val rawMarkdown: String = "",
    @SerialName("pending_evolutions") val pendingEvolutions: Int = 0,
)

@Serializable
data class PersonaEvolutionLogDto(
    val id: String,
    @SerialName("persona_id") val personaId: String,
    @SerialName("slider_key") val sliderKey: String,
    @SerialName("old_val") val oldVal: Float,
    @SerialName("new_val") val newVal: Float,
    val reason: String = "",
    val status: String = "applied",
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class PersonasResponseDto(
    val personas: List<PersonaDto> = emptyList(),
    @SerialName("evolution_log") val evolutionLog: List<PersonaEvolutionLogDto> = emptyList(),
)

@Serializable
data class SinglePersonaResponseDto(
    val persona: PersonaDto,
)

@Serializable
data class EvolutionActionResponseDto(
    val entry: PersonaEvolutionLogDto,
)

@Serializable
data class CancelTurnResponseDto(
    val ok: Boolean = false,
    val cancelled: Boolean = false,
)

@Serializable
data class ServerTtsRequestDto(
    val text: String,
    @SerialName("personality_id") val personalityId: String = "jarvis",
    val voice: String = "",
    val language: String = "en-US",
    @SerialName("sample_rate_hz") val sampleRateHz: Int = 22050,
)

@Serializable
data class ServerSttResponseDto(
    val text: String = "",
    val provider: String = "",
)

@Serializable
data class ServerVoicesResponseDto(
    val voices: List<String> = emptyList(),
    val cached: Boolean = false,
)
