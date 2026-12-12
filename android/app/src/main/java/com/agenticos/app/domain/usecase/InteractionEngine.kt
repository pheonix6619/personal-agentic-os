package com.agenticos.app.domain.usecase

import com.agenticos.app.domain.model.BlankQuestionItem
import com.agenticos.app.domain.model.BlankSlot
import com.agenticos.app.domain.model.FillBlankBlock
import com.agenticos.app.domain.model.QuizBlock
import com.agenticos.app.domain.model.QuizQuestionItem
import com.agenticos.app.domain.model.SurveyField
import com.agenticos.app.domain.model.SurveyFieldType
import com.agenticos.app.domain.model.SurveyFormBlock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.math.BigDecimal

/** Per-block state for multi-question interactive quizzes. */
data class QuizDeckState(
    val currentQuestionIndex: Int = 0,
    val selectedByQuestion: Map<String, Set<String>> = emptyMap(),
    val submitted: Boolean = false,
    val scoreCorrect: Int = 0,
    val totalGradable: Int = 0,
)

/** Per-block state for fill-in-the-blank exercises. */
data class FillBlankDeckState(
    val currentQuestionIndex: Int = 0,
    val inputsByKey: Map<String, String> = emptyMap(),
    val revealedHints: Set<String> = emptySet(),
    val submitted: Boolean = false,
)

/** Per-block state for AI-generated forms and surveys. */
data class SurveyFormState(
    val valuesByField: Map<String, List<String>> = emptyMap(),
    val errorsByField: Map<String, String> = emptyMap(),
    val isSubmitting: Boolean = false,
    val submitted: Boolean = false,
    val submissionToken: String? = null,
)

object InteractionEngine {

    fun quizQuestions(block: QuizBlock): List<QuizQuestionItem> =
        if (block.questions.isNotEmpty()) {
            block.questions
        } else {
            listOf(
                QuizQuestionItem(
                    id = block.id,
                    prompt = block.question,
                    type = if (block.multiSelect) "multiple_choice" else "single_choice",
                    multiSelect = block.multiSelect,
                    options = block.options,
                )
            )
        }

    fun toggleQuizOption(
        state: QuizDeckState,
        question: QuizQuestionItem,
        optionId: String,
    ): QuizDeckState {
        if (state.submitted) return state
        val currentSet = state.selectedByQuestion[question.id].orEmpty()
        val isMulti = question.multiSelect || question.type == "multiple_choice"
        val updatedSet = if (isMulti) {
            if (optionId in currentSet) currentSet - optionId else currentSet + optionId
        } else {
            if (optionId in currentSet && currentSet.size == 1) emptySet() else setOf(optionId)
        }
        return state.copy(
            selectedByQuestion = state.selectedByQuestion + (question.id to updatedSet),
        )
    }

    fun gradeQuiz(block: QuizBlock, state: QuizDeckState): QuizDeckState {
        val questions = quizQuestions(block)
        var correct = 0
        var gradable = 0
        questions.forEach { q ->
            if (q.correctOptionIds.isNotEmpty()) {
                gradable++
                val chosen = state.selectedByQuestion[q.id].orEmpty()
                if (chosen == q.correctOptionIds.toSet()) {
                    correct++
                }
            }
        }
        return state.copy(
            submitted = true,
            scoreCorrect = correct,
            totalGradable = gradable,
        )
    }

    fun formatQuizSubmissionPrompt(block: QuizBlock, state: QuizDeckState): String {
        val questions = quizQuestions(block)
        return buildString {
            appendLine("Quiz response submitted:")
            questions.forEachIndexed { idx, q ->
                val chosenIds = state.selectedByQuestion[q.id].orEmpty()
                val chosenLabels = q.options.filter { it.id in chosenIds }.joinToString(", ") { "${it.id}. ${it.label}" }
                append("${idx + 1}. ${q.prompt} -> ")
                appendLine(chosenLabels.ifBlank { "(no selection)" })
            }
        }.trim()
    }

    fun blankKey(questionId: String, slotId: String): String = "$questionId::$slotId"

    fun validateBlankSlot(slot: BlankSlot, userInput: String): Boolean? {
        if (slot.acceptedAnswers.isEmpty()) return null // Cannot validate without verified answer key
        val trimmed = userInput.trim()
        if (trimmed.isEmpty()) return false
        if (slot.numeric) {
            val userNum = trimmed.toBigDecimalOrNull() ?: return false
            return slot.acceptedAnswers.any { expected ->
                val expNum = expected.trim().toBigDecimalOrNull()
                expNum != null && userNum.compareTo(expNum) == 0
            }
        }
        return slot.acceptedAnswers.any { it.trim().equals(trimmed, ignoreCase = true) }
    }

    fun validateBlankQuestion(question: BlankQuestionItem, state: FillBlankDeckState): Pair<Int, Int> {
        var correct = 0
        var gradable = 0
        question.blanks.forEach { slot ->
            val input = state.inputsByKey[blankKey(question.id, slot.id)].orEmpty()
            val verdict = validateBlankSlot(slot, input)
            if (verdict != null) {
                gradable++
                if (verdict) correct++
            }
        }
        return correct to gradable
    }

    fun formatFillBlankSubmissionPrompt(block: FillBlankBlock, state: FillBlankDeckState): String {
        return buildString {
            appendLine("Fill-in-the-blank answers (${block.title}):")
            block.questions.forEachIndexed { idx, q ->
                appendLine("${idx + 1}. ${q.promptTemplate}")
                q.blanks.forEach { slot ->
                    val ans = state.inputsByKey[blankKey(q.id, slot.id)].orEmpty().trim()
                    appendLine("   - ${slot.label}: ${ans.ifBlank { "(blank)" }}")
                }
            }
        }.trim()
    }

    fun validateSurveyForm(form: SurveyFormBlock, state: SurveyFormState): Map<String, String> {
        val errors = linkedMapOf<String, String>()
        form.fields.forEach { field ->
            val rawValues = state.valuesByField[field.id].orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
            if (field.required) {
                val missing = when (field.type) {
                    SurveyFieldType.CHECKBOX -> rawValues.firstOrNull() != "true"
                    else -> rawValues.isEmpty()
                }
                if (missing) {
                    errors[field.id] = "${field.label} is required"
                    return@forEach
                }
            }
            if (field.type == SurveyFieldType.NUMERIC && rawValues.isNotEmpty()) {
                val parsed: BigDecimal? = rawValues.first().toBigDecimalOrNull()
                if (parsed == null) {
                    errors[field.id] = "Enter a valid number"
                }
            }
        }
        return errors
    }

    fun formatSurveySubmissionPrompt(
        originalUserPrompt: String?,
        form: SurveyFormBlock,
        state: SurveyFormState,
    ): String {
        val structuredAnswers = buildJsonObject {
            put("form_id", form.id)
            put("form_title", form.title)
            form.fields.forEach { field ->
                val vals = state.valuesByField[field.id].orEmpty()
                if (field.type == SurveyFieldType.MULTI_SELECT) {
                    put(field.id, JsonArray(vals.map { JsonPrimitive(it) }))
                } else {
                    put(field.id, vals.firstOrNull().orEmpty())
                }
            }
        }
        return buildString {
            if (!originalUserPrompt.isNullOrBlank()) {
                appendLine("Original request: ${originalUserPrompt.trim()}")
                appendLine()
            }
            appendLine("Form submission for \"${form.title}\":")
            form.fields.forEach { field ->
                val displayVal = when (field.type) {
                    SurveyFieldType.CHECKBOX -> if (state.valuesByField[field.id]?.firstOrNull() == "true") "Checked" else "Unchecked"
                    else -> state.valuesByField[field.id].orEmpty().joinToString(", ").ifBlank { "(empty)" }
                }
                appendLine("- ${field.label}: $displayVal")
            }
            appendLine()
            append("Structured JSON payload (respond conversationally or render any needed follow-up form without executing destructive actions automatically): ")
            append(structuredAnswers.toString())
        }.trim()
    }
}
