package com.agenticos.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.agenticos.app.domain.model.FillBlankBlock
import com.agenticos.app.domain.model.QuizBlock
import com.agenticos.app.domain.model.SurveyField
import com.agenticos.app.domain.model.SurveyFieldType
import com.agenticos.app.domain.model.SurveyFormBlock
import com.agenticos.app.domain.usecase.FillBlankDeckState
import com.agenticos.app.domain.usecase.InteractionEngine
import com.agenticos.app.domain.usecase.QuizDeckState
import com.agenticos.app.domain.usecase.SurveyFormState
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle

@Composable
fun InteractiveQuizCard(
    quiz: QuizBlock,
    hapticsEnabled: Boolean,
    onSendStructuredSubmission: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalAtelierColors.current
    val view = LocalView.current
    val questions = remember(quiz) { InteractionEngine.quizQuestions(quiz) }
    var deckState by remember(quiz.id) { mutableStateOf(QuizDeckState()) }
    val answeredCount = questions.count { q -> deckState.selectedByQuestion[q.id].orEmpty().isNotEmpty() }
    val hasAnswerKey = remember(questions) { questions.any { it.correctOptionIds.isNotEmpty() } }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (questions.size > 1) "Quiz (${questions.size} Questions)" else "Quiz",
                    style = MaterialTheme.typography.titleSmall,
                    color = semantic.signal,
                )
                if (deckState.submitted && deckState.totalGradable > 0) {
                    Text(
                        text = "Score: ${deckState.scoreCorrect}/${deckState.totalGradable}",
                        style = MonoTelemetryStyle,
                        color = semantic.signal,
                    )
                } else if (questions.size > 1) {
                    Text(
                        text = "$answeredCount/${questions.size} answered",
                        style = MonoTelemetryStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (questions.size > 1) {
                LinearProgressIndicator(
                    progress = { answeredCount.toFloat() / questions.size.toFloat() },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            questions.forEachIndexed { qIdx, q ->
                val chosenIds = deckState.selectedByQuestion[q.id].orEmpty()
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(12.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = "Q${qIdx + 1}",
                            style = MonoTelemetryStyle,
                            color = semantic.signal,
                        )
                        Text(
                            text = MathTextFormatter.formatInlineLatex(q.prompt),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    q.options.forEach { opt ->
                        val isSelected = opt.id in chosenIds
                        val isCorrectOption = deckState.submitted && opt.id in q.correctOptionIds
                        val isWrongChoice = deckState.submitted && isSelected && q.correctOptionIds.isNotEmpty() && !isCorrectOption
                        val containerColor = when {
                            isCorrectOption -> semantic.quizSelectedSurface
                            isWrongChoice -> MaterialTheme.colorScheme.errorContainer
                            isSelected -> semantic.quizSelectedSurface
                            else -> MaterialTheme.colorScheme.surface
                        }
                        val borderColor = when {
                            isCorrectOption -> semantic.signal
                            isWrongChoice -> semantic.errorCoral
                            isSelected -> semantic.signal
                            else -> MaterialTheme.colorScheme.outlineVariant
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(containerColor)
                                .border(1.dp, borderColor, RoundedCornerShape(10.dp))
                                .clickable(enabled = !deckState.submitted) {
                                    view.triggerAosHaptic(hapticsEnabled)
                                    deckState = InteractionEngine.toggleQuizOption(deckState, q, opt.id)
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(opt.id, style = MonoTelemetryStyle, color = semantic.signal)
                            Text(
                                text = MathTextFormatter.formatInlineLatex(opt.label),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            if (isSelected || isCorrectOption) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = if (isWrongChoice) semantic.errorCoral else semantic.signal,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    if (deckState.submitted && q.explanation.isNotBlank()) {
                        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(8.dp)) {
                            Text(
                                text = q.explanation,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                }
            }

            if (!deckState.submitted) {
                Button(
                    onClick = {
                        view.triggerAosHaptic(hapticsEnabled)
                        val graded = InteractionEngine.gradeQuiz(quiz, deckState)
                        deckState = graded
                        if (graded.totalGradable == 0) {
                            onSendStructuredSubmission(InteractionEngine.formatQuizSubmissionPrompt(quiz, graded))
                        }
                    },
                    enabled = answeredCount > 0,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        when {
                            hasAnswerKey && questions.size > 1 -> "Check All ${questions.size} Answers"
                            hasAnswerKey -> "Check Quiz"
                            questions.size > 1 -> "Submit All ${questions.size} Answers ($answeredCount/${questions.size})"
                            else -> "Submit Answer"
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun InteractiveFillBlankCard(
    block: FillBlankBlock,
    hapticsEnabled: Boolean,
    onSendStructuredSubmission: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalAtelierColors.current
    val view = LocalView.current
    var deckState by remember(block.id) { mutableStateOf(FillBlankDeckState()) }
    val curIdx = deckState.currentQuestionIndex.coerceIn(0, (block.questions.size - 1).coerceAtLeast(0))
    val currentQ = block.questions[curIdx]

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(block.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                if (block.questions.size > 1) {
                    Text("${curIdx + 1}/${block.questions.size}", style = MonoTelemetryStyle, color = semantic.signal)
                }
            }

            Text(
                text = MathTextFormatter.formatInlineLatex(currentQ.promptTemplate),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )

            currentQ.blanks.forEach { slot ->
                val key = InteractionEngine.blankKey(currentQ.id, slot.id)
                val value = deckState.inputsByKey[key].orEmpty()
                val verdict = if (deckState.submitted) InteractionEngine.validateBlankSlot(slot, value) else null
                OutlinedTextField(
                    value = value,
                    onValueChange = { txt ->
                        if (!deckState.submitted) {
                            deckState = deckState.copy(inputsByKey = deckState.inputsByKey + (key to txt))
                        }
                    },
                    label = { Text(slot.label) },
                    singleLine = true,
                    readOnly = deckState.submitted,
                    isError = verdict == false,
                    keyboardOptions = if (slot.numeric) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
                    supportingText = if (deckState.submitted && slot.acceptedAnswers.isNotEmpty()) {
                        {
                            val msg = if (verdict == true) "Correct" else "Accepted: ${slot.acceptedAnswers.first()}"
                            Text(msg, color = if (verdict == true) semantic.signal else semantic.errorCoral)
                        }
                    } else null,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (currentQ.hint.isNotBlank()) {
                val hintVisible = currentQ.id in deckState.revealedHints
                TextButton(
                    onClick = {
                        val nextHints = if (hintVisible) deckState.revealedHints - currentQ.id else deckState.revealedHints + currentQ.id
                        deckState = deckState.copy(revealedHints = nextHints)
                    },
                ) {
                    Icon(Icons.Outlined.HelpOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(if (hintVisible) " Hide Hint" else " Show Hint")
                }
                if (hintVisible) {
                    Text(currentQ.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (deckState.submitted && currentQ.explanation.isNotBlank()) {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(10.dp)) {
                    Text(currentQ.explanation, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (curIdx > 0) {
                        OutlinedButton(onClick = { deckState = deckState.copy(currentQuestionIndex = curIdx - 1) }) { Text("Prev") }
                    }
                    if (curIdx < block.questions.lastIndex) {
                        OutlinedButton(onClick = { deckState = deckState.copy(currentQuestionIndex = curIdx + 1) }) { Text("Next") }
                    }
                }
                if (!deckState.submitted) {
                    val hasAnswerKey = block.questions.any { q -> q.blanks.any { it.acceptedAnswers.isNotEmpty() } }
                    Button(
                        onClick = {
                            view.triggerAosHaptic(hapticsEnabled)
                            deckState = deckState.copy(submitted = true)
                            if (!hasAnswerKey) {
                                onSendStructuredSubmission(InteractionEngine.formatFillBlankSubmissionPrompt(block, deckState))
                            }
                        },
                    ) {
                        Text(if (hasAnswerKey) "Verify Answers" else "Send Answers")
                    }
                }
            }
        }
    }
}

@Composable
fun InteractiveSurveyFormCard(
    form: SurveyFormBlock,
    originalUserPrompt: String?,
    isBusyStreaming: Boolean,
    hapticsEnabled: Boolean,
    onSubmitForm: (formattedPrompt: String, onError: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalAtelierColors.current
    val view = LocalView.current
    var formState by remember(form.id) { mutableStateOf(SurveyFormState()) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(form.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            if (form.description.isNotBlank()) {
                Text(form.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            form.fields.forEach { field ->
                val values = formState.valuesByField[field.id].orEmpty()
                val err = formState.errorsByField[field.id]
                SurveyFieldInput(
                    field = field,
                    values = values,
                    errorText = err,
                    enabled = !formState.submitted && !formState.isSubmitting,
                    onChange = { nextVals ->
                        formState = formState.copy(
                            valuesByField = formState.valuesByField + (field.id to nextVals),
                            errorsByField = formState.errorsByField - field.id,
                        )
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (formState.submitted) "Submitted" else "Review before sending",
                    style = MonoTelemetryStyle,
                    color = if (formState.submitted) semantic.signal else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    enabled = !formState.submitted && !formState.isSubmitting && !isBusyStreaming,
                    onClick = {
                        view.triggerAosHaptic(hapticsEnabled)
                        val errors = InteractionEngine.validateSurveyForm(form, formState)
                        if (errors.isNotEmpty()) {
                            formState = formState.copy(errorsByField = errors)
                            return@Button
                        }
                        formState = formState.copy(isSubmitting = true, errorsByField = emptyMap())
                        val prompt = InteractionEngine.formatSurveySubmissionPrompt(originalUserPrompt, form, formState)
                        formState = formState.copy(isSubmitting = false, submitted = true)
                        onSubmitForm(prompt) {
                            // Preserve all entered values if request/network failed
                            formState = formState.copy(isSubmitting = false, submitted = false)
                        }
                    },
                ) {
                    Text(if (formState.submitted) "Submitted" else form.submitLabel)
                }
            }
        }
    }
}

@Composable
private fun SurveyFieldInput(
    field: SurveyField,
    values: List<String>,
    errorText: String?,
    enabled: Boolean,
    onChange: (List<String>) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val label = if (field.required) "${field.label} *" else field.label
        when (field.type) {
            SurveyFieldType.SHORT_TEXT, SurveyFieldType.LONG_TEXT, SurveyFieldType.NUMERIC, SurveyFieldType.DATE -> {
                OutlinedTextField(
                    value = values.firstOrNull().orEmpty(),
                    onValueChange = { onChange(listOf(it)) },
                    label = { Text(label) },
                    placeholder = {
                        val ph = field.placeholder.ifBlank { if (field.type == SurveyFieldType.DATE) "YYYY-MM-DD" else "" }
                        if (ph.isNotEmpty()) Text(ph)
                    },
                    enabled = enabled,
                    isError = errorText != null,
                    singleLine = field.type != SurveyFieldType.LONG_TEXT,
                    minLines = if (field.type == SurveyFieldType.LONG_TEXT) 3 else 1,
                    keyboardOptions = if (field.type == SurveyFieldType.NUMERIC) {
                        KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    } else {
                        KeyboardOptions.Default
                    },
                    supportingText = errorText?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            SurveyFieldType.YES_NO -> {
                Text(label, style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Yes", "No").forEach { opt ->
                        FilterChip(
                            selected = values.firstOrNull() == opt,
                            enabled = enabled,
                            onClick = { onChange(listOf(opt)) },
                            label = { Text(opt) },
                        )
                    }
                }
                errorText?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
            SurveyFieldType.SINGLE_SELECT, SurveyFieldType.MULTI_SELECT -> {
                Text(label, style = MaterialTheme.typography.labelLarge)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    field.options.forEach { opt ->
                        val picked = opt in values
                        FilterChip(
                            selected = picked,
                            enabled = enabled,
                            onClick = {
                                if (field.type == SurveyFieldType.SINGLE_SELECT) onChange(listOf(opt))
                                else onChange(if (picked) values - opt else values + opt)
                            },
                            label = { Text(opt) },
                        )
                    }
                }
                errorText?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
            SurveyFieldType.DROPDOWN -> {
                var expanded by remember { mutableStateOf(false) }
                Box {
                    OutlinedTextField(
                        value = values.firstOrNull().orEmpty(),
                        onValueChange = {},
                        readOnly = true,
                        enabled = enabled,
                        label = { Text(label) },
                        isError = errorText != null,
                        supportingText = errorText?.let { { Text(it) } },
                        trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, contentDescription = null) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = enabled) { expanded = true },
                    )
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        field.options.forEach { opt ->
                            DropdownMenuItem(
                                text = { Text(opt) },
                                onClick = {
                                    onChange(listOf(opt))
                                    expanded = false
                                },
                            )
                        }
                    }
                }
            }
            SurveyFieldType.CHECKBOX -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = enabled) {
                            val checked = values.firstOrNull() == "true"
                            onChange(listOf((!checked).toString()))
                        },
                ) {
                    Checkbox(
                        checked = values.firstOrNull() == "true",
                        enabled = enabled,
                        onCheckedChange = { onChange(listOf(it.toString())) },
                    )
                    Text(label, style = MaterialTheme.typography.bodyMedium)
                }
                errorText?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
