package com.agenticos.app.domain.model

/** NVIDIA NIM model registry entry with live EWMA latency and circuit status. */
data class ModelEntry(
    val modelId: String,
    val providerId: String = "nvidia_nim",
    val displayName: String,
    val supportsVision: Boolean,
    val supportsToolCalling: Boolean,
    val contextWindowTokens: Int,
    val status: String = "active",
    val circuitState: String,
    val ewmaTtftMs: Double?,
    val ewmaTotalMs: Double? = null,
    val lastProbeAt: Long,
    val lastErrorCode: String? = null,
)

/** Suggested healthy alternative when a manually pinned model is unavailable. */
data class ModelAlternative(
    val modelId: String,
    val displayName: String,
    val providerId: String,
    val ewmaTtftMs: Double?,
)

/** Live model probe output. */
data class ModelProbeOutcome(
    val modelId: String,
    val status: String,
    val latencyMs: Int?,
    val message: String,
)

/** Structured FTS5 memory item. */
data class MemoryEntry(
    val id: String,
    val category: String,
    val memKey: String,
    val valueText: String,
    val pinned: Boolean,
    val updatedAt: String,
)

/** External or local MCP server attachment configuration. */
data class McpServerConfig(
    val id: String,
    val name: String,
    val url: String,
    val transport: String,
    val enabled: Boolean,
    val readOnly: Boolean = false,
    val authHeaderName: String = "Authorization",
    val authToken: String = "",
    val hasAuth: Boolean = false,
    val authHint: String = "",
)

/** Discovered tool returned by probing an MCP server via `tools/list`. */
data class McpDiscoveredTool(
    val namespacedName: String = "",
    val rawName: String = "",
    val description: String = "",
    val readOnly: Boolean = false,
)

/** Probe outcome for an MCP server's live tool discovery check. */
data class McpDiscoveryResult(
    val serverId: String,
    val latencyMs: Int,
    val tools: List<McpDiscoveredTool>,
)

/** Execution telemetry counters persisted per plugin for a user. */
data class PluginTelemetryStats(
    val runsCount: Int = 0,
    val avgDurationMs: Int = 0,
    val lastStatus: String = "",
    val lastRunAt: String = "",
)

/** Toggleable agent tool/plugin item with v2.0.0 catalog metadata. */
data class PluginConfig(
    val id: String,
    val name: String,
    val enabled: Boolean,
    val description: String = "",
    val author: String = "Personal Agentic OS",
    val repository: String = "",
    val license: String = "MIT",
    val version: String = "1.0.0",
    val category: String = "productivity",
    val requiredPermissions: List<String> = emptyList(),
    val dependencies: List<String> = emptyList(),
    val resourceRequirements: String = "Low",
    val supportedModes: List<String> = listOf("chat", "agent"),
    val executionScope: String = "server",
    val requiresConfirmation: Boolean = false,
    val isBuiltIn: Boolean = true,
    val telemetry: PluginTelemetryStats = PluginTelemetryStats(),
)

/** Declarative manifest for installing a community/MCP plugin (no raw code execution). */
data class DeclarativePluginInstall(
    val id: String,
    val name: String,
    val description: String = "",
    val author: String = "Community",
    val repository: String = "",
    val license: String = "MIT",
    val version: String = "1.0.0",
    val category: String = "productivity",
    val requiredPermissions: List<String> = emptyList(),
    val dependencies: List<String> = emptyList(),
    val resourceRequirements: String = "Low",
    val supportedModes: List<String> = listOf("chat", "agent"),
    val executionScope: String = "mcp",
    val requiresConfirmation: Boolean = true,
    val mcpUrl: String = "",
    val mcpTransport: String = "http",
    val mcpReadOnly: Boolean = false,
)

/** User-scoped prompt customizations, MCP attachments, and plugin toggles. */
data class UserExtensions(
    val systemPrompt: String,
    val defaultMode: String,
    val quizEnabled: Boolean,
    val mcpServers: List<McpServerConfig>,
    val plugins: List<PluginConfig>,
    val updatedAt: String?,
    val canEditGlobalPrompt: Boolean = false,
    val canUseStdioMcp: Boolean = false,
)
