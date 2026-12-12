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
)

/** Toggleable agent tool/plugin item. */
data class PluginConfig(
    val id: String,
    val name: String,
    val enabled: Boolean,
)

/** User-scoped prompt customizations, MCP attachments, and plugin toggles. */
data class UserExtensions(
    val systemPrompt: String,
    val defaultMode: String,
    val quizEnabled: Boolean,
    val mcpServers: List<McpServerConfig>,
    val plugins: List<PluginConfig>,
    val updatedAt: String?,
)
