package com.agenticos.app.ui.components

import com.agenticos.app.domain.model.BlankQuestionItem
import com.agenticos.app.domain.model.BlankSlot
import com.agenticos.app.domain.model.FillBlankBlock
import com.agenticos.app.domain.model.QuizBlock
import com.agenticos.app.domain.model.QuizOption
import com.agenticos.app.domain.model.QuizQuestionItem
import com.agenticos.app.domain.model.SlidesVisualizerBlock
import com.agenticos.app.domain.model.SurveyField
import com.agenticos.app.domain.model.SurveyFieldType
import com.agenticos.app.domain.model.SurveyFormBlock
import com.agenticos.app.domain.model.VisualSlideItem
import com.agenticos.app.domain.model.VisualSlideNode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class MathBlock(val latex: String, val closed: Boolean) : MarkdownBlock
    data class Quote(val text: String) : MarkdownBlock
    data class TaskItem(val checked: Boolean, val text: String) : MarkdownBlock
    data class BulletItem(val text: String) : MarkdownBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MarkdownBlock
    data class Code(val language: String, val code: String, val closed: Boolean) : MarkdownBlock
    data class Visualizer(val title: String, val htmlSource: String, val closed: Boolean) : MarkdownBlock
    data class Quiz(val quiz: QuizBlock) : MarkdownBlock
    data class FillBlank(val block: FillBlankBlock) : MarkdownBlock
    data class SurveyForm(val form: SurveyFormBlock) : MarkdownBlock
    data class SlidesVisualizer(val block: SlidesVisualizerBlock) : MarkdownBlock
    data class PendingStructuredArtifact(val kindLabel: String) : MarkdownBlock
}

object MarkdownBlockParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val headingRegex = Regex("^(#{1,4})\\s+(.+)$")
    private val taskRegex = Regex("^[-*]\\s+\\[([ xX])]\\s+(.+)$")
    private val bulletRegex = Regex("^(?:[-*]|\\d+\\.)\\s+(.+)$")
    private val titleTagRegex = Regex("<title>([^<]{1,64})</title>", RegexOption.IGNORE_CASE)

    fun parse(raw: String): List<MarkdownBlock> {
        if (raw.isBlank()) return emptyList()
        val lines = raw.lines()
        val blocks = mutableListOf<MarkdownBlock>()
        var idx = 0

        while (idx < lines.size) {
            val trimmed = lines[idx].trim()
            if (trimmed.isEmpty()) {
                idx++
                continue
            }

            if (trimmed.startsWith("```")) {
                idx = parseFencedBlock(lines, idx, blocks)
                continue
            }

            if (trimmed.startsWith("$$") || trimmed == "\\[") {
                idx = parseBlockMath(lines, idx, blocks)
                continue
            }

            if (trimmed.startsWith("<svg", ignoreCase = true)) {
                val svgLines = mutableListOf<String>()
                var svgClosed = false
                while (idx < lines.size) {
                    val curLine = lines[idx]
                    svgLines.add(curLine)
                    idx++
                    if (curLine.contains("</svg>", ignoreCase = true)) {
                        svgClosed = true
                        break
                    }
                }
                if (svgClosed) {
                    val svgText = svgLines.joinToString("\n").trim()
                    val title = titleTagRegex.find(svgText)?.groupValues?.get(1)?.trim() ?: "SVG Diagram"
                    blocks.add(MarkdownBlock.Visualizer(title, svgText, closed = true))
                } else {
                    blocks.add(MarkdownBlock.PendingStructuredArtifact("Preparing SVG visual…"))
                }
                continue
            }

            if (trimmed.startsWith("|") && idx + 1 < lines.size && isTableSeparator(lines[idx + 1])) {
                val headers = splitTableRow(trimmed)
                idx += 2
                val tableRows = mutableListOf<List<String>>()
                while (idx < lines.size && lines[idx].trim().startsWith("|")) {
                    tableRows.add(splitTableRow(lines[idx]))
                    idx++
                }
                blocks.add(MarkdownBlock.Table(headers, tableRows))
                continue
            }

            headingRegex.matchEntire(trimmed)?.let { match ->
                blocks.add(MarkdownBlock.Heading(match.groupValues[1].length, match.groupValues[2].trim()))
                idx++
                continue
            }

            taskRegex.matchEntire(trimmed)?.let { match ->
                val checked = match.groupValues[1].equals("x", ignoreCase = true)
                blocks.add(MarkdownBlock.TaskItem(checked, match.groupValues[2].trim()))
                idx++
                continue
            }

            if (trimmed.startsWith(">")) {
                val quoteLines = mutableListOf<String>()
                while (idx < lines.size && lines[idx].trim().startsWith(">")) {
                    quoteLines.add(lines[idx].trim().removePrefix(">").trim())
                    idx++
                }
                blocks.add(MarkdownBlock.Quote(quoteLines.joinToString("\n")))
                continue
            }

            bulletRegex.matchEntire(trimmed)?.let { match ->
                blocks.add(MarkdownBlock.BulletItem(match.groupValues[1].trim()))
                idx++
                continue
            }

            val paraLines = mutableListOf<String>()
            while (idx < lines.size) {
                val cur = lines[idx].trim()
                if (cur.isEmpty() ||
                    cur.startsWith("```") ||
                    cur.startsWith("$$") ||
                    cur == "\\[" ||
                    cur.startsWith(">") ||
                    headingRegex.matches(cur) ||
                    taskRegex.matches(cur) ||
                    bulletRegex.matches(cur) ||
                    (cur.startsWith("|") && idx + 1 < lines.size && isTableSeparator(lines[idx + 1]))
                ) {
                    break
                }
                paraLines.add(lines[idx].trimEnd())
                idx++
            }
            val joined = paraLines.joinToString("\n")
            // Check explicit unfenced interactive artifact ONLY if strictly shaped complete JSON
            val explicitInteractive = tryParseExplicitInteractiveBlock(joined)
            if (explicitInteractive != null) {
                blocks.add(explicitInteractive)
            } else {
                blocks.add(MarkdownBlock.Paragraph(joined))
            }
        }
        return consolidateQuizBlocks(blocks)
    }

    /**
     * If a message contains multiple ```aos-quiz blocks (e.g. Question 1..5), merge them into
     * a single unified Quiz deck so all questions share ONE formatting container and ONE Submit button.
     */
    private fun consolidateQuizBlocks(blocks: List<MarkdownBlock>): List<MarkdownBlock> {
        val quizBlocks = blocks.filterIsInstance<MarkdownBlock.Quiz>()
        if (quizBlocks.size <= 1) return blocks

        val mergedQuestions = quizBlocks.flatMap { kb ->
            val q = kb.quiz
            if (q.questions.isNotEmpty()) q.questions
            else listOf(
                QuizQuestionItem(
                    id = q.id,
                    prompt = q.question,
                    type = if (q.multiSelect) "multiple_choice" else "single_choice",
                    multiSelect = q.multiSelect,
                    options = q.options,
                )
            )
        }.mapIndexed { idx, item ->
            if (item.id.isBlank()) item.copy(id = "q_${idx + 1}") else item
        }

        val firstQuiz = quizBlocks.first().quiz
        val consolidated = MarkdownBlock.Quiz(
            QuizBlock(
                id = "merged_${firstQuiz.id}",
                question = firstQuiz.question,
                multiSelect = false,
                options = mergedQuestions.first().options,
                questions = mergedQuestions,
            )
        )

        val questionHeadingRegex = Regex("^question\\s*\\d+[:.\\s]*$", RegexOption.IGNORE_CASE)
        val firstQuizIndex = blocks.indexOfFirst { it is MarkdownBlock.Quiz }
        val result = mutableListOf<MarkdownBlock>()
        var insertedConsolidated = false

        blocks.forEachIndexed { idx, block ->
            when {
                block is MarkdownBlock.Quiz -> {
                    if (!insertedConsolidated) {
                        result.add(consolidated)
                        insertedConsolidated = true
                    }
                }
                block is MarkdownBlock.Heading &&
                    idx >= firstQuizIndex - 1 &&
                    questionHeadingRegex.matches(block.text.trim()) -> Unit
                else -> result.add(block)
            }
        }
        return result
    }

    private fun parseFencedBlock(
        lines: List<String>,
        startIdx: Int,
        blocks: MutableList<MarkdownBlock>,
    ): Int {
        val lang = lines[startIdx].trim().removePrefix("```").trim().lowercase()
        var idx = startIdx + 1
        val bodyLines = mutableListOf<String>()
        var closed = false
        while (idx < lines.size) {
            if (lines[idx].trim().startsWith("```")) {
                closed = true
                idx++
                break
            }
            bodyLines.add(lines[idx])
            idx++
        }
        val codeText = bodyLines.joinToString("\n")

        when (lang) {
            "html", "htm", "svg" -> {
                if (!closed) {
                    blocks.add(MarkdownBlock.PendingStructuredArtifact("Preparing visual artifact…"))
                } else {
                    val title = titleTagRegex.find(codeText)?.groupValues?.get(1)?.trim()
                        ?: if (lang == "svg") "SVG Diagram" else "HTML/CSS Visualization"
                    blocks.add(MarkdownBlock.Visualizer(title, codeText, closed = true))
                }
            }
            "math", "latex", "tex" -> {
                blocks.add(MarkdownBlock.MathBlock(codeText.trim(), closed))
            }
            "aos-quiz", "quiz" -> {
                if (!closed) {
                    blocks.add(MarkdownBlock.PendingStructuredArtifact("Building interactive quiz…"))
                } else {
                    val parsed = parseQuizJson(codeText)
                    if (parsed != null) blocks.add(MarkdownBlock.Quiz(parsed))
                    else blocks.add(MarkdownBlock.Code(lang, codeText, closed = true))
                }
            }
            "aos-blank", "aos-fill-blank", "fill-in-the-blank" -> {
                if (!closed) {
                    blocks.add(MarkdownBlock.PendingStructuredArtifact("Building fill-in-the-blank exercise…"))
                } else {
                    val parsed = parseFillBlankJson(codeText)
                    if (parsed != null) blocks.add(MarkdownBlock.FillBlank(parsed))
                    else blocks.add(MarkdownBlock.Code(lang, codeText, closed = true))
                }
            }
            "aos-form", "aos-survey", "survey", "form" -> {
                if (!closed) {
                    blocks.add(MarkdownBlock.PendingStructuredArtifact("Building interactive form…"))
                } else {
                    val parsed = parseSurveyFormJson(codeText)
                    if (parsed != null) blocks.add(MarkdownBlock.SurveyForm(parsed))
                    else blocks.add(MarkdownBlock.Code(lang, codeText, closed = true))
                }
            }
            "aos-slides", "slides" -> {
                if (!closed) {
                    blocks.add(MarkdownBlock.PendingStructuredArtifact("Building animated step slides…"))
                } else {
                    val parsed = parseSlidesJson(codeText)
                    if (parsed != null) blocks.add(MarkdownBlock.SlidesVisualizer(parsed))
                    else blocks.add(MarkdownBlock.Code(lang, codeText, closed = true))
                }
            }
            "json" -> {
                if (!closed && looksLikeInteractiveJsonEnvelope(codeText)) {
                    blocks.add(MarkdownBlock.PendingStructuredArtifact("Parsing structured response…"))
                } else {
                    val interactive = if (closed) tryParseExplicitInteractiveBlock(codeText) else null
                    blocks.add(interactive ?: MarkdownBlock.Code(lang, codeText, closed))
                }
            }
            else -> blocks.add(MarkdownBlock.Code(lang, codeText, closed))
        }
        return idx
    }

    private fun parseBlockMath(
        lines: List<String>,
        startIdx: Int,
        blocks: MutableList<MarkdownBlock>,
    ): Int {
        val first = lines[startIdx].trim()
        val endDelimiter = if (first.startsWith("$$")) "$$" else "\\]"
        if (first.startsWith("$$") && first.length > 4 && first.endsWith("$$")) {
            val expr = first.removePrefix("$$").removeSuffix("$$").trim()
            blocks.add(MarkdownBlock.MathBlock(expr, closed = true))
            return startIdx + 1
        }
        if (first.startsWith("\\[") && first.length > 4 && first.endsWith("\\]")) {
            val expr = first.removePrefix("\\[").removeSuffix("\\]").trim()
            blocks.add(MarkdownBlock.MathBlock(expr, closed = true))
            return startIdx + 1
        }

        var idx = startIdx + 1
        val mathLines = mutableListOf<String>()
        val remainder = first.removePrefix(if (endDelimiter == "$$") "$$" else "\\[").trim()
        if (remainder.isNotEmpty()) mathLines.add(remainder)
        var closed = false
        while (idx < lines.size) {
            val cur = lines[idx].trim()
            if (cur.endsWith(endDelimiter)) {
                val tail = cur.removeSuffix(endDelimiter).trim()
                if (tail.isNotEmpty()) mathLines.add(tail)
                closed = true
                idx++
                break
            }
            mathLines.add(lines[idx])
            idx++
        }
        blocks.add(MarkdownBlock.MathBlock(mathLines.joinToString("\n").trim(), closed))
        return idx
    }

    private fun looksLikeInteractiveJsonEnvelope(text: String): Boolean {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{")) return false
        return trimmed.contains("\"aos_type\"") ||
            trimmed.contains("\"quiz\"") ||
            trimmed.contains("\"fill_in_the_blank\"") ||
            trimmed.contains("\"survey\"") ||
            trimmed.contains("\"fields\"") ||
            trimmed.contains("\"slides\"") ||
            trimmed.contains("\"blanks\"")
    }

    private fun tryParseExplicitInteractiveBlock(raw: String): MarkdownBlock? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return null
        val obj = runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull() ?: return null
        val explicitType = obj["aos_type"]?.jsonPrimitive?.content?.lowercase()
            ?: obj["type"]?.jsonPrimitive?.content?.lowercase()
        return when {
            explicitType in setOf("slides", "aos-slides") || obj["slides"] != null ->
                parseSlidesJson(trimmed)?.let { MarkdownBlock.SlidesVisualizer(it) }
            explicitType in setOf("quiz", "aos-quiz") ||
                (obj["question"] != null && obj["options"] != null) ||
                (obj["questions"] != null && obj.toString().contains("\"options\"")) ->
                parseQuizJson(trimmed)?.let { MarkdownBlock.Quiz(it) }
            explicitType in setOf("fill_blank", "fill_in_the_blank", "aos-blank") ||
                (obj["blanks"] != null && obj["prompt_template"] != null) ||
                (obj["questions"] != null && obj.toString().contains("\"blanks\"")) ->
                parseFillBlankJson(trimmed)?.let { MarkdownBlock.FillBlank(it) }
            explicitType in setOf("form", "survey", "aos-form", "aos-survey") ||
                (obj["fields"] != null && (obj["title"] != null || obj["submit_label"] != null)) ->
                parseSurveyFormJson(trimmed)?.let { MarkdownBlock.SurveyForm(it) }
            else -> null
        }
    }

    private fun isTableSeparator(line: String): Boolean {
        val trimmed = line.trim()
        return trimmed.startsWith("|") && trimmed.contains("---")
    }

    private fun splitTableRow(line: String): List<String> =
        line.trim().trim('|').split('|').map { it.trim() }

    private fun parseQuizJson(rawJson: String): QuizBlock? = runCatching {
        val obj = json.parseToJsonElement(rawJson.trim()).jsonObject
        val deckId = obj.strOrNull("id") ?: "quiz-${rawJson.hashCode()}"
        val questionsArray = obj["questions"]?.jsonArray
        if (questionsArray != null && questionsArray.isNotEmpty()) {
            val items = questionsArray.mapIndexedNotNull { index, el ->
                parseQuizQuestion(el.jsonObject, "${deckId}_q$index")
            }
            if (items.isEmpty()) return null
            QuizBlock(
                id = deckId,
                question = items.first().prompt,
                multiSelect = items.first().multiSelect,
                options = items.first().options,
                questions = items,
            )
        } else {
            val single = parseQuizQuestion(obj, deckId) ?: return null
            QuizBlock(
                id = single.id,
                question = single.prompt,
                multiSelect = single.multiSelect,
                options = single.options,
                questions = listOf(single),
            )
        }
    }.getOrNull()

    private fun parseQuizQuestion(obj: JsonObject, fallbackId: String): QuizQuestionItem? {
        val prompt = (obj.strOrNull("question") ?: obj.strOrNull("prompt"))?.takeIf { it.isNotBlank() } ?: return null
        val qType = obj.strOrNull("type")?.lowercase() ?: "single_choice"
        val options = obj["options"]?.jsonArray?.mapIndexedNotNull { idx, item ->
            runCatching {
                val o = item.jsonObject
                val oid = o.strOrNull("id") ?: ('A' + idx).toString()
                val label = o.strOrNull("label") ?: o.strOrNull("text") ?: return@runCatching null
                QuizOption(oid, label)
            }.getOrNull()
        }.orEmpty().ifEmpty {
            if (qType == "true_false") listOf(QuizOption("T", "True"), QuizOption("F", "False")) else emptyList()
        }
        if (options.isEmpty()) return null
        val correctIds = buildList {
            obj["correct_option_ids"]?.jsonArray?.forEach { add(it.jsonPrimitive.content) }
            obj.strOrNull("correct_option_id")?.let { add(it) }
            obj.strOrNull("answer")?.let { add(it) }
        }.distinct()
        return QuizQuestionItem(
            id = obj.strOrNull("id") ?: fallbackId,
            prompt = prompt,
            type = qType,
            multiSelect = obj["multi_select"]?.jsonPrimitive?.booleanOrNull == true || qType == "multiple_choice",
            options = options,
            correctOptionIds = correctIds,
            explanation = obj.strOrNull("explanation").orEmpty(),
        )
    }

    private fun parseFillBlankJson(rawJson: String): FillBlankBlock? = runCatching {
        val obj = json.parseToJsonElement(rawJson.trim()).jsonObject
        val id = obj.strOrNull("id") ?: "blank-${rawJson.hashCode()}"
        val title = obj.strOrNull("title") ?: "Fill in the Blanks"
        val qArr = obj["questions"]?.jsonArray
        val questions = if (qArr != null) {
            qArr.mapIndexedNotNull { idx, el -> parseBlankQuestion(el.jsonObject, "${id}_$idx") }
        } else {
            listOfNotNull(parseBlankQuestion(obj, id))
        }
        if (questions.isEmpty()) null else FillBlankBlock(id = id, title = title, questions = questions)
    }.getOrNull()

    private fun parseBlankQuestion(obj: JsonObject, fallbackId: String): BlankQuestionItem? {
        val template = obj.strOrNull("prompt_template") ?: obj.strOrNull("prompt") ?: return null
        val blanks = obj["blanks"]?.jsonArray?.mapIndexedNotNull { idx, el ->
            runCatching {
                val b = el.jsonObject
                val bid = b.strOrNull("id") ?: "b${idx + 1}"
                val label = b.strOrNull("label") ?: "Blank ${idx + 1}"
                val numeric = b["numeric"]?.jsonPrimitive?.booleanOrNull == true ||
                    b.strOrNull("type")?.equals("numeric", ignoreCase = true) == true
                val accepted = buildList {
                    b["accepted_answers"]?.jsonArray?.forEach { add(it.jsonPrimitive.content) }
                    b.strOrNull("answer")?.let { add(it) }
                }.filter { it.isNotBlank() }
                BlankSlot(id = bid, label = label, numeric = numeric, acceptedAnswers = accepted)
            }.getOrNull()
        }.orEmpty()
        if (blanks.isEmpty()) return null
        return BlankQuestionItem(
            id = obj.strOrNull("id") ?: fallbackId,
            promptTemplate = template,
            blanks = blanks,
            hint = obj.strOrNull("hint").orEmpty(),
            explanation = obj.strOrNull("explanation").orEmpty(),
        )
    }

    private fun parseSurveyFormJson(rawJson: String): SurveyFormBlock? = runCatching {
        val obj = json.parseToJsonElement(rawJson.trim()).jsonObject
        val id = obj.strOrNull("id") ?: "form-${rawJson.hashCode()}"
        val title = obj.strOrNull("title") ?: "Questionnaire"
        val fields = obj["fields"]?.jsonArray?.mapIndexedNotNull { idx, el ->
            runCatching {
                val f = el.jsonObject
                val fid = f.strOrNull("id") ?: "f_$idx"
                val label = f.strOrNull("label") ?: f.strOrNull("title") ?: return@runCatching null
                val rawType = f.strOrNull("type")?.lowercase() ?: "short_text"
                val type = when (rawType) {
                    "long_text", "textarea", "paragraph" -> SurveyFieldType.LONG_TEXT
                    "numeric", "number", "int", "float" -> SurveyFieldType.NUMERIC
                    "single_select", "radio", "select_one" -> SurveyFieldType.SINGLE_SELECT
                    "multi_select", "checkbox_group" -> SurveyFieldType.MULTI_SELECT
                    "dropdown", "select" -> SurveyFieldType.DROPDOWN
                    "yes_no", "boolean_choice" -> SurveyFieldType.YES_NO
                    "date" -> SurveyFieldType.DATE
                    "checkbox", "confirm" -> SurveyFieldType.CHECKBOX
                    else -> SurveyFieldType.SHORT_TEXT
                }
                val opts = f["options"]?.jsonArray?.mapNotNull { opt ->
                    runCatching {
                        if (opt is JsonObject) opt.strOrNull("label") ?: opt.strOrNull("id")
                        else opt.jsonPrimitive.content
                    }.getOrNull()
                }.orEmpty()
                SurveyField(
                    id = fid,
                    label = label,
                    type = type,
                    required = f["required"]?.jsonPrimitive?.booleanOrNull == true,
                    placeholder = f.strOrNull("placeholder").orEmpty(),
                    options = opts,
                )
            }.getOrNull()
        }.orEmpty()
        if (fields.isEmpty()) null
        else SurveyFormBlock(
            id = id,
            title = title,
            description = obj.strOrNull("description").orEmpty(),
            submitLabel = obj.strOrNull("submit_label") ?: "Submit",
            fields = fields,
        )
    }.getOrNull()

    private fun parseSlidesJson(rawJson: String): SlidesVisualizerBlock? = runCatching {
        val obj = json.parseToJsonElement(rawJson.trim()).jsonObject
        val id = obj.strOrNull("id") ?: "slides-${rawJson.hashCode()}"
        val title = obj.strOrNull("title") ?: "Step-by-Step Visualization"
        val slidesArr = obj["slides"]?.jsonArray ?: return null
        val slides = slidesArr.mapIndexedNotNull { idx, el ->
            runCatching {
                val s = el.jsonObject
                val sTitle = s.strOrNull("title") ?: "Step ${idx + 1}"
                val caption = s.strOrNull("caption") ?: s.strOrNull("description").orEmpty()
                val nodes = s["nodes"]?.jsonArray?.mapIndexedNotNull { nIdx, nEl ->
                    runCatching {
                        val n = nEl.jsonObject
                        VisualSlideNode(
                            id = n.strOrNull("id") ?: "n_$nIdx",
                            label = n.strOrNull("label") ?: "Node ${nIdx + 1}",
                            state = (n.strOrNull("state") ?: "idle").lowercase(),
                            detail = n.strOrNull("detail").orEmpty(),
                        )
                    }.getOrNull()
                }.orEmpty()
                VisualSlideItem(
                    stepNo = s["step"]?.jsonPrimitive?.intOrNull ?: (idx + 1),
                    title = sTitle,
                    caption = caption,
                    codeLine = s.strOrNull("code_line").orEmpty(),
                    highlightBadge = s.strOrNull("highlight_badge").orEmpty(),
                    nodes = nodes,
                )
            }.getOrNull()
        }
        if (slides.isEmpty()) null else SlidesVisualizerBlock(id = id, title = title, slides = slides)
    }.getOrNull()

    private fun JsonObject.strOrNull(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.content }.getOrNull()?.takeIf { it != "null" }
}
