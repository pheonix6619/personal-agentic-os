package com.agenticos.app.domain.model

import java.net.URI

data class PromptBranchSibling(
    val id: String,
    val branchIndex: Int,
    val contentText: String,
    val createdAt: String = "",
)

data class PromptTreeBranch(
    val id: String,
    val label: String,
    val intent: String = "general",
    val kind: String = "reason",
    val status: String = "completed",
)

data class PromptTree(
    val root: String,
    val intent: String,
    val executionMode: String,
    val branches: List<PromptTreeBranch>,
)

object PromptTreeParser {
    private val numberedClauseRegex = Regex("(?:^|\\n)\\s*(?:\\d+[.)]|[-*])\\s+([^\\n]+)")
    private val clauseSplitRegex = Regex(
        "\\s*(?:;\\s*|\\b(?:and\\s+then|after\\s+that|then|also|finally)\\b|\\?\\s+(?=[A-Z]))\\s*",
        RegexOption.IGNORE_CASE,
    )
    private val searchCueRegex = Regex("\\b(search|look\\s*up|browse|web|internet|links?)\\b", RegexOption.IGNORE_CASE)
    private val docCueRegex = Regex("\\b(pdf|doc|file|upload|digest|document|compare)\\b", RegexOption.IGNORE_CASE)
    private val computeCueRegex = Regex("\\b(python|code|script|calculate|chart|plot|build|generate)\\b", RegexOption.IGNORE_CASE)
    private val autonomousTaskRegex = Regex(
        "\\b(generate\\s+.*\\b(pdf|xlsx|docx)|create\\s+.*\\b(pdf|xlsx|docx|project|repo)|run_python|run_shell|execute\\s+script|workspace_write|workspace_git|multi[- ]step|autonomous)\\b",
        RegexOption.IGNORE_CASE,
    )

    fun extractDomain(url: String, fallback: String): String {
        val cleanUrl = url.trim()
        if (cleanUrl.startsWith("http", ignoreCase = true)) {
            val host = runCatching { URI(cleanUrl).host }.getOrNull()
                ?.removePrefix("www.")
                ?.takeIf { it.isNotBlank() }
            if (host != null) return host
        }
        val cleaned = fallback.substringBefore(" ·").substringBefore(" —").trim()
        return cleaned.ifBlank { "source" }.take(28)
    }

    fun isAutonomousTaskPrompt(prompt: String): Boolean =
        autonomousTaskRegex.containsMatchIn(prompt)

    fun parse(
        prompt: String,
        toolRuns: List<ToolRun> = emptyList(),
        thinkingText: String = "",
    ): PromptTree {
        val raw = prompt.trim()
        if (raw.isEmpty()) {
            return PromptTree(root = "", intent = "general", executionMode = "direct", branches = emptyList())
        }

        val numbered = numberedClauseRegex.findAll(raw).map { it.groupValues[1].trim() }.filter { it.isNotEmpty() }.toList()
        val clauses = if (numbered.size >= 2) {
            numbered
        } else {
            raw.split(clauseSplitRegex).map { it.trim(' ', ',', '.') }.filter { it.length >= 4 }
        }.ifEmpty { listOf(raw.take(160)) }

        val branches = mutableListOf<PromptTreeBranch>()
        clauses.take(6).forEachIndexed { idx, clause ->
            val kind = when {
                searchCueRegex.containsMatchIn(clause) -> "search"
                docCueRegex.containsMatchIn(clause) -> "document"
                computeCueRegex.containsMatchIn(clause) -> "compute"
                else -> "reason"
            }
            branches += PromptTreeBranch(
                id = "b${idx + 1}",
                label = clause.take(140),
                intent = kind,
                kind = kind,
                status = "completed",
            )
        }

        if (thinkingText.isNotBlank()) {
            branches += PromptTreeBranch(
                id = "b_think",
                label = "Reasoning pass (${thinkingText.length} chars)",
                intent = "thinking",
                kind = "thinking",
                status = "completed",
            )
        }
        toolRuns.forEachIndexed { idx, run ->
            branches += PromptTreeBranch(
                id = "b_tool_${idx + 1}",
                label = if (run.durationMs != null) "${run.toolName} (${run.durationMs} ms)" else run.toolName,
                intent = "tool",
                kind = if (run.toolName.contains("search")) "search" else "tool",
                status = run.status,
            )
        }

        val mode = when {
            clauses.size > 1 && branches.any { it.kind == "search" || it.kind == "document" } -> "parallel"
            clauses.size > 1 || toolRuns.isNotEmpty() -> "sequential"
            else -> "direct"
        }
        return PromptTree(
            root = raw.take(180),
            intent = branches.firstOrNull()?.kind ?: "general",
            executionMode = mode,
            branches = branches,
        )
    }
}
