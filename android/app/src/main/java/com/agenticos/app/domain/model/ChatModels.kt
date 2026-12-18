package com.agenticos.app.domain.model

/** Persistent conversation summary item. */
data class Conversation(
    val id: String,
    val title: String,
    val selectedModel: String,
    val pinnedModelId: String?,
    val updatedAt: String,
)

/** Uploaded or message-attached image metadata. */
data class AttachmentItem(
    val id: String,
    val filename: String,
    val mimeType: String,
    val byteSize: Long,
    val url: String,
    val localUri: String? = null,
)

/** Recorded or live agent tool execution step. */
data class ToolRun(
    val stepNo: Int,
    val toolName: String,
    val status: String,
    val durationMs: Int?,
    val outputPreview: String,
)

/** Grounded source attribution attached to an assistant response. */
data class SourceReference(
    val type: String,
    val title: String,
    val url: String,
    val detail: String,
)

/** Recalled memory snippet surfaced during message generation. */
data class RecalledMemoryChip(
    val category: String,
    val memKey: String,
    val valueText: String,
)

/** Downloadable deliverable or workspace file generated on the server. */
data class DeliverableFile(
    val id: String,
    val filename: String,
    val relPath: String,
    val mimeType: String,
    val byteSize: Long,
    val downloadUrl: String,
    val source: String,
    val createdAt: String = "",
    val isImage: Boolean = false,
    val expiresAt: String? = null,
)

/** Explicit mutually-exclusive request execution states to prevent overlapping loaders and mode-switch races. */
enum class RequestLifecycleState {
    IDLE,
    PREPARING,
    THINKING,
    TOOL_EXECUTION,
    RESPONDING,
    COMPLETED,
    CANCELLED,
    FAILED;

    fun isActive(): Boolean =
        this == PREPARING || this == THINKING || this == TOOL_EXECUTION || this == RESPONDING
}

/** Real measured timings returned by backend or measured wall-clock client span. */
data class ResponseTiming(
    val inputMs: Int? = null,
    val inferenceMs: Int? = null,
    val outputMs: Int? = null,
    val totalMs: Int? = null,
    val ttftMs: Int? = null,
    val clientTotalMs: Int? = null,
)

/** Parsed interactive quiz models (single_choice, multi_choice, true_false; legacy & full deck). */
data class QuizOption(
    val id: String,
    val label: String,
)

data class QuizQuestionItem(
    val id: String,
    val prompt: String,
    val type: String = "single_choice", // single_choice | multiple_choice | true_false
    val multiSelect: Boolean = false,
    val options: List<QuizOption>,
    val correctOptionIds: List<String> = emptyList(),
    val explanation: String = "",
)

data class QuizBlock(
    val id: String,
    val question: String,
    val multiSelect: Boolean,
    val options: List<QuizOption>,
    val questions: List<QuizQuestionItem> = emptyList(),
)

/** Fill-in-the-blank interactive exercise models (1+ blanks per question). */
data class BlankSlot(
    val id: String,
    val label: String,
    val numeric: Boolean = false,
    val acceptedAnswers: List<String> = emptyList(),
)

data class BlankQuestionItem(
    val id: String,
    val promptTemplate: String, // e.g. "Binary search runs in [[b1]] time."
    val blanks: List<BlankSlot>,
    val hint: String = "",
    val explanation: String = "",
)

data class FillBlankBlock(
    val id: String,
    val title: String,
    val questions: List<BlankQuestionItem>,
)

/** AI-generated structured form / survey models. */
enum class SurveyFieldType {
    SHORT_TEXT,
    LONG_TEXT,
    NUMERIC,
    SINGLE_SELECT,
    MULTI_SELECT,
    DROPDOWN,
    YES_NO,
    DATE,
    CHECKBOX,
}

data class SurveyField(
    val id: String,
    val label: String,
    val type: SurveyFieldType,
    val required: Boolean = false,
    val placeholder: String = "",
    val options: List<String> = emptyList(),
)

data class SurveyFormBlock(
    val id: String,
    val title: String,
    val description: String = "",
    val submitLabel: String = "Submit Answers",
    val fields: List<SurveyField>,
)

/** Animated step-by-step slide deck visual (```aos-slides). */
data class VisualSlideNode(
    val id: String,
    val label: String,
    val state: String = "idle", // active | waiting | locked | done | idle
    val detail: String = "",
)

data class VisualArrayCell(
    val value: String,
    val index: Int,
    val state: String = "idle", // idle | active | comparing | swapped | done | locked
)

data class VisualArrayPointer(
    val name: String,
    val index: Int,
    val colorRole: String = "signal",
)

data class VisualGridCell(
    val value: String,
    val state: String = "idle",
)

data class VisualGridTrace(
    val rowHeaders: List<String> = emptyList(),
    val colHeaders: List<String> = emptyList(),
    val rows: List<List<VisualGridCell>> = emptyList(),
)

data class VisualSlideEdge(
    val from: String,
    val to: String,
    val label: String = "",
    val active: Boolean = false,
)

data class VisualSlideItem(
    val stepNo: Int,
    val title: String,
    val caption: String,
    val codeLine: String = "",
    val highlightBadge: String = "",
    val nodes: List<VisualSlideNode> = emptyList(),
    val array: List<VisualArrayCell> = emptyList(),
    val pointers: List<VisualArrayPointer> = emptyList(),
    val grid: VisualGridTrace? = null,
    val edges: List<VisualSlideEdge> = emptyList(),
)

data class SlidesVisualizerBlock(
    val id: String,
    val title: String,
    val slides: List<VisualSlideItem>,
)

data class ChartSeries(
    val name: String,
    val values: List<Double>,
)

data class ChartBlock(
    val id: String,
    val type: String, // bar | line | pie | donut
    val title: String,
    val labels: List<String>,
    val series: List<ChartSeries>,
)

/** Pending Tier-3 HITL tool confirmation payload. */
data class PendingApproval(
    val taskId: String,
    val approvalId: String,
    val approvalToken: String,
    val toolName: String,
    val summary: String,
    val argsJson: String,
    val stepNo: Int,
)

/** Single message inside a conversation stream. */
data class ChatMessage(
    val id: String,
    val role: String,
    val contentText: String,
    val modelId: String?,
    val status: String,
    val thinkingText: String,
    val errorDetail: String?,
    val attachments: List<AttachmentItem> = emptyList(),
    val references: List<SourceReference> = emptyList(),
    val toolRuns: List<ToolRun> = emptyList(),
    val recalledMemories: List<RecalledMemoryChip> = emptyList(),
    val artifacts: List<DeliverableFile> = emptyList(),
    val timing: ResponseTiming? = null,
    val requestMode: String? = null,
    val branchIndex: Int = 0,
    val siblingCount: Int = 1,
    val siblings: List<PromptBranchSibling> = emptyList(),
    val promptTree: PromptTree? = null,
    val createdAt: String = "",
)

/** Typed SSE events streamed from /messages/stream, /tasks/stream, or /approve. */
sealed interface SseStreamEvent {
    data class UserSaved(
        val userMessageId: String,
        val conversationTitle: String,
        val recalled: List<RecalledMemoryChip>,
        val promptTree: PromptTree? = null,
    ) : SseStreamEvent

    data class Meta(
        val modelId: String?,
        val providerId: String? = null,
        val ewmaTtftMs: Double? = null,
        val taskId: String?,
        val assistantMessageId: String?,
    ) : SseStreamEvent

    data class ThinkingDelta(val text: String) : SseStreamEvent
    data class TokenDelta(val text: String) : SseStreamEvent
    data class ToolStarted(val stepNo: Int, val toolName: String, val tier: Int) : SseStreamEvent
    data class ToolFinished(val run: ToolRun) : SseStreamEvent
    data class TaskProgress(
        val step: Int,
        val maxSteps: Int,
        val completed: Int,
        val failed: Int,
        val pending: Int,
    ) : SseStreamEvent
    data class ArtifactCreated(val file: DeliverableFile) : SseStreamEvent
    data class ReferencesUpdated(val items: List<SourceReference>) : SseStreamEvent
    data class ApprovalRequired(val approval: PendingApproval) : SseStreamEvent
    data class StreamError(
        val code: String,
        val message: String,
        val retryable: Boolean,
        val requestedModel: String? = null,
        val alternatives: List<ModelAlternative> = emptyList(),
    ) : SseStreamEvent
    data class Completed(
        val messageId: String?,
        val modelId: String?,
        val timing: ResponseTiming? = null,
    ) : SseStreamEvent
}
