package com.agenticos.app.ui.components

import com.agenticos.app.domain.model.BlankQuestionItem
import com.agenticos.app.domain.model.BlankSlot
import com.agenticos.app.domain.model.ChartBlock
import com.agenticos.app.domain.model.ChartSeries
import com.agenticos.app.domain.model.FillBlankBlock
import com.agenticos.app.domain.model.QuizBlock
import com.agenticos.app.domain.model.QuizOption
import com.agenticos.app.domain.model.QuizQuestionItem
import com.agenticos.app.domain.model.SlidesVisualizerBlock
import com.agenticos.app.domain.model.SurveyField
import com.agenticos.app.domain.model.SurveyFieldType
import com.agenticos.app.domain.model.SurveyFormBlock
import com.agenticos.app.domain.model.VisualArrayCell
import com.agenticos.app.domain.model.VisualArrayPointer
import com.agenticos.app.domain.model.VisualGridCell
import com.agenticos.app.domain.model.VisualGridTrace
import com.agenticos.app.domain.model.VisualSlideEdge
import com.agenticos.app.domain.model.VisualSlideItem
import com.agenticos.app.domain.model.VisualSlideNode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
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
    data class Visualizer(
        val title: String,
        val htmlSource: String,
        val closed: Boolean,
        val description: String = "",
    ) : MarkdownBlock
    data class Quiz(val quiz: QuizBlock) : MarkdownBlock
    data class FillBlank(val block: FillBlankBlock) : MarkdownBlock
    data class SurveyForm(val form: SurveyFormBlock) : MarkdownBlock
    data class SlidesVisualizer(
        val block: SlidesVisualizerBlock,
        val rawSource: String = "",
    ) : MarkdownBlock
    data class Chart(
        val block: ChartBlock,
        val rawSource: String = "",
    ) : MarkdownBlock
    data class Mermaid(
        val diagram: String,
        val closed: Boolean,
        val title: String = "Mermaid Diagram",
        val description: String = "",
    ) : MarkdownBlock
    data class PendingStructuredArtifact(val kindLabel: String) : MarkdownBlock
}

object MarkdownBlockParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val headingRegex = Regex("^(#{1,4})\\s+(.+)$")
    private val singleStarHeadingRegex = Regex("^\\*([^\\s*][^*\\n]{0,88}[^\\s*])\\*$")
    private val taskRegex = Regex("^[-*]\\s+\\[([ xX])]\\s+(.+)$")
    private val bulletRegex = Regex("^(?:[-*]|\\d+\\.)\\s+(.+)$")
    private val titleTagRegex = Regex("<title>([^<]{1,64})</title>", RegexOption.IGNORE_CASE)

    fun parse(raw: String, isStreaming: Boolean = false): List<MarkdownBlock> {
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
                idx = parseFencedBlock(lines, idx, blocks, isStreaming)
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

            if (trimmed.contains("|") && idx + 1 < lines.size && isTableSeparator(lines[idx + 1])) {
                val headers = splitTableRow(trimmed)
                idx += 2
                val tableRows = mutableListOf<List<String>>()
                while (idx < lines.size && lines[idx].contains("|") && !lines[idx].trim().startsWith("```")) {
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

            singleStarHeadingRegex.matchEntire(trimmed)?.let { match ->
                blocks.add(MarkdownBlock.Heading(level = 3, text = match.groupValues[1].trim()))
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
                    singleStarHeadingRegex.matches(cur) ||
                    taskRegex.matches(cur) ||
                    bulletRegex.matches(cur) ||
                    (cur.contains("|") && idx + 1 < lines.size && isTableSeparator(lines[idx + 1]))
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
        isStreaming: Boolean,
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
                if (!closed && isStreaming) {
                    blocks.add(MarkdownBlock.PendingStructuredArtifact("Preparing visual artifact…"))
                } else {
                    val title = titleTagRegex.find(codeText)?.groupValues?.get(1)?.trim()
                        ?: if (lang == "svg") "SVG Diagram" else "HTML/CSS Visualization"
                    blocks.add(MarkdownBlock.Visualizer(title, codeText, closed = true))
                }
            }
            "math", "latex", "tex" -> {
                blocks.add(MarkdownBlock.MathBlock(codeText.trim(), closed || !isStreaming))
            }
            "aos-quiz", "quiz" -> {
                if (!closed && isStreaming) {
                    blocks.add(MarkdownBlock.PendingStructuredArtifact("Building interactive quiz…"))
                } else {
                    val parsed = parseQuizJson(codeText)
                    if (parsed != null) blocks.add(MarkdownBlock.Quiz(parsed))
                    else blocks.add(MarkdownBlock.Code(lang, codeText, closed = true))
                }
            }
            "aos-blank", "aos-fill-blank", "fill-in-the-blank" -> {
                if (!closed && isStreaming) {
                    blocks.add(MarkdownBlock.PendingStructuredArtifact("Building fill-in-the-blank exercise…"))
                } else {
                    val parsed = parseFillBlankJson(codeText)
                    if (parsed != null) blocks.add(MarkdownBlock.FillBlank(parsed))
                    else blocks.add(MarkdownBlock.Code(lang, codeText, closed = true))
                }
            }
            "aos-form", "aos-survey", "survey", "form" -> {
                if (!closed && isStreaming) {
                    blocks.add(MarkdownBlock.PendingStructuredArtifact("Building interactive form…"))
                } else {
                    val parsed = parseSurveyFormJson(codeText)
                    if (parsed != null) blocks.add(MarkdownBlock.SurveyForm(parsed))
                    else blocks.add(MarkdownBlock.Code(lang, codeText, closed = true))
                }
            }
            "aos-slides", "slides" -> {
                if (!closed && isStreaming) {
                    blocks.add(MarkdownBlock.PendingStructuredArtifact("Building animated step slides…"))
                } else {
                    val parsed = parseSlidesJson(codeText)
                    if (parsed != null) blocks.add(MarkdownBlock.SlidesVisualizer(parsed, rawSource = codeText))
                    else blocks.add(MarkdownBlock.Code(lang, codeText, closed = true))
                }
            }
            "aos-chart", "chart" -> {
                if (!closed && isStreaming) {
                    blocks.add(MarkdownBlock.PendingStructuredArtifact("Rendering chart visual…"))
                } else {
                    val parsed = parseChartJson(codeText)
                    if (parsed != null) blocks.add(MarkdownBlock.Chart(parsed, rawSource = codeText))
                    else blocks.add(MarkdownBlock.Code(lang, codeText, closed = true))
                }
            }
            "aos-viz", "viz", "diagram" -> {
                if (!closed && isStreaming) {
                    blocks.add(MarkdownBlock.PendingStructuredArtifact("Rendering visualization…"))
                } else {
                    val parsed = parseUnifiedVizEnvelope(codeText)
                    blocks.add(parsed ?: MarkdownBlock.Code(lang, codeText, closed = true))
                }
            }
            "mermaid" -> {
                if (!closed && isStreaming) {
                    blocks.add(MarkdownBlock.PendingStructuredArtifact("Rendering Mermaid diagram…"))
                } else if (codeText.isNotBlank()) {
                    blocks.add(MarkdownBlock.Mermaid(codeText.trim(), closed = true))
                } else {
                    blocks.add(MarkdownBlock.Code(lang, codeText, closed = true))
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
            trimmed.contains("\"format\"") ||
            trimmed.contains("\"quiz\"") ||
            trimmed.contains("\"fill_in_the_blank\"") ||
            trimmed.contains("\"survey\"") ||
            trimmed.contains("\"fields\"") ||
            trimmed.contains("\"slides\"") ||
            trimmed.contains("\"blanks\"")
    }

    internal fun repairJson(raw: String): String {
        var text = raw.trim()
            .replace("```json", "", ignoreCase = true)
            .replace("```", "")
            .replace('\u201C', '"')
            .replace('\u201D', '"')
            .replace('\u2018', '\'')
            .replace('\u2019', '\'')
            .trim()
        val firstObj = text.indexOf('{')
        val firstArr = text.indexOf('[')
        val start = when {
            firstObj >= 0 && firstArr >= 0 -> minOf(firstObj, firstArr)
            firstObj >= 0 -> firstObj
            firstArr >= 0 -> firstArr
            else -> return text
        }
        text = text.substring(start)

        // Strip // and /* */ comments outside string literals
        val noComments = StringBuilder(text.length)
        var i = 0
        var inStr = false
        var esc = false
        while (i < text.length) {
            val ch = text[i]
            if (inStr) {
                noComments.append(ch)
                if (esc) esc = false
                else if (ch == '\\') esc = true
                else if (ch == '"') inStr = false
                i++
                continue
            }
            if (ch == '"') {
                inStr = true
                noComments.append(ch)
                i++
            } else if (ch == '/' && i + 1 < text.length && text[i + 1] == '/') {
                i += 2
                while (i < text.length && text[i] != '\n') i++
            } else if (ch == '/' && i + 1 < text.length && text[i + 1] == '*') {
                i += 2
                while (i + 1 < text.length && !(text[i] == '*' && text[i + 1] == '/')) i++
                i = (i + 2).coerceAtMost(text.length)
            } else {
                noComments.append(ch)
                i++
            }
        }

        // Remove trailing commas before } or ] and track unclosed delimiters
        val src = noComments.toString()
        val out = StringBuilder(src.length + 8)
        val stack = ArrayDeque<Char>()
        inStr = false
        esc = false
        var idx = 0
        while (idx < src.length) {
            val c = src[idx]
            if (inStr) {
                out.append(c)
                if (esc) esc = false
                else if (c == '\\') esc = true
                else if (c == '"') inStr = false
                idx++
                continue
            }
            when (c) {
                '"' -> {
                    inStr = true
                    out.append(c)
                }
                '{', '[' -> {
                    stack.addLast(c)
                    out.append(c)
                }
                '}', ']' -> {
                    // Trim trailing comma before closing bracket/brace
                    while (out.isNotEmpty() && out.last().isWhitespace()) {
                        out.deleteCharAt(out.length - 1)
                    }
                    if (out.isNotEmpty() && out.last() == ',') {
                        out.deleteCharAt(out.length - 1)
                    }
                    if (stack.isNotEmpty()) stack.removeLast()
                    out.append(c)
                    if (stack.isEmpty()) break
                }
                else -> out.append(c)
            }
            idx++
        }

        if (inStr) out.append('"')
        while (out.isNotEmpty() && out.last().isWhitespace()) {
            out.deleteCharAt(out.length - 1)
        }
        if (out.isNotEmpty() && out.last() == ':') {
            out.append("null")
        } else if (out.isNotEmpty() && out.last() == ',') {
            out.deleteCharAt(out.length - 1)
        }
        while (stack.isNotEmpty()) {
            out.append(if (stack.removeLast() == '{') '}' else ']')
        }
        return out.toString()
    }

    private fun tryParseExplicitInteractiveBlock(raw: String): MarkdownBlock? {
        val repaired = repairJson(raw)
        if (!repaired.startsWith("{") || !repaired.endsWith("}")) return null
        val obj = runCatching { json.parseToJsonElement(repaired).jsonObject }.getOrNull() ?: return null
        val explicitType = obj["aos_type"]?.jsonPrimitive?.content?.lowercase()
            ?: obj["type"]?.jsonPrimitive?.content?.lowercase()
        if (explicitType in setOf("diagram", "visualization", "viz", "mermaid", "svg") || obj["format"] != null) {
            parseUnifiedVizEnvelope(raw)?.let { return it }
        }
        return when {
            explicitType in setOf("slides", "aos-slides") || obj["slides"] != null ->
                parseSlidesJson(repaired)?.let { MarkdownBlock.SlidesVisualizer(it, rawSource = raw) }
            explicitType in setOf("chart", "aos-chart") || (obj["labels"] != null && obj["series"] != null) ->
                parseChartJson(repaired)?.let { MarkdownBlock.Chart(it, rawSource = raw) }
            explicitType in setOf("quiz", "aos-quiz") ||
                (obj["question"] != null && obj["options"] != null) ||
                (obj["questions"] != null && obj.toString().contains("\"options\"")) ->
                parseQuizJson(repaired)?.let { MarkdownBlock.Quiz(it) }
            explicitType in setOf("fill_blank", "fill_in_the_blank", "aos-blank") ||
                (obj["blanks"] != null && obj["prompt_template"] != null) ||
                (obj["questions"] != null && obj.toString().contains("\"blanks\"")) ->
                parseFillBlankJson(repaired)?.let { MarkdownBlock.FillBlank(it) }
            explicitType in setOf("form", "survey", "aos-form", "aos-survey") ||
                (obj["fields"] != null && (obj["title"] != null || obj["submit_label"] != null)) ->
                parseSurveyFormJson(repaired)?.let { MarkdownBlock.SurveyForm(it) }
            else -> null
        }
    }

    private fun parseUnifiedVizEnvelope(raw: String): MarkdownBlock? {
        val repaired = repairJson(raw)
        if (!repaired.startsWith("{") || !repaired.endsWith("}")) return null
        val obj = runCatching { json.parseToJsonElement(repaired).jsonObject }.getOrNull() ?: return null
        val rawFormat = obj.firstStr("format", "viz_format", "kind")?.lowercase().orEmpty()
        val rawType = obj.firstStr("type", "aos_type")?.lowercase().orEmpty()
        val format = when {
            rawFormat in setOf("mermaid", "svg", "html", "chart", "slides") -> rawFormat
            rawType in setOf("mermaid", "svg", "html", "chart", "slides") -> rawType
            else -> return null
        }
        val title = obj.firstStr("title", "heading") ?: when (format) {
            "mermaid" -> "Mermaid Diagram"
            "svg" -> "SVG Diagram"
            "chart" -> "Data Chart"
            "slides" -> "Step Visualization"
            else -> "Visualization"
        }
        val description = obj.firstStr("description", "summary", "caption").orEmpty()
        val contentEl = obj["content"]

        return when (format) {
            "mermaid" -> {
                val src = (contentEl as? JsonPrimitive)?.content?.trim().orEmpty()
                if (src.isBlank()) null
                else MarkdownBlock.Mermaid(diagram = src, closed = true, title = title, description = description)
            }
            "svg", "html" -> {
                val src = (contentEl as? JsonPrimitive)?.content?.trim().orEmpty()
                if (src.isBlank()) null
                else MarkdownBlock.Visualizer(title = title, htmlSource = src, closed = true, description = description)
            }
            "chart" -> {
                val chartPayload = when (contentEl) {
                    is JsonObject -> contentEl.toString()
                    is JsonPrimitive -> contentEl.content
                    else -> repaired
                }
                parseChartJson(chartPayload)?.let {
                    MarkdownBlock.Chart(
                        block = if (it.title == "Chart" && title != "Data Chart") it.copy(title = title) else it,
                        rawSource = raw,
                    )
                }
            }
            "slides" -> {
                val slidesPayload = when (contentEl) {
                    is JsonObject -> contentEl.toString()
                    is JsonPrimitive -> contentEl.content
                    else -> repaired
                }
                parseSlidesJson(slidesPayload)?.let {
                    MarkdownBlock.SlidesVisualizer(block = it, rawSource = raw)
                }
            }
            else -> null
        }
    }

    private fun isTableSeparator(line: String): Boolean {
        val trimmed = line.trim()
        return trimmed.contains("|") && Regex("^\\|?\\s*:?-{2,}:?\\s*(?:\\|\\s*:?-{2,}:?\\s*)+\\|?$").matches(trimmed)
    }

    private fun splitTableRow(line: String): List<String> =
        line.trim().trim('|').split(Regex("(?<!\\\\)\\|")).map { it.trim().replace("\\|", "|") }

    private fun parseChartJson(rawJson: String): ChartBlock? = runCatching {
        val obj = json.parseToJsonElement(repairJson(rawJson)).jsonObject
        val id = obj.firstStr("id") ?: "chart-${rawJson.hashCode()}"
        val kind = (obj.firstStr("type", "chart_type") ?: "bar").lowercase()
        val title = obj.firstStr("title", "heading") ?: "Chart"
        val labels = (obj["labels"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content?.trim() }.orEmpty()
        val seriesArr = (obj["series"] as? JsonArray) ?: return null
        val series = seriesArr.mapIndexedNotNull { idx, el ->
            val s = el as? JsonObject ?: return@mapIndexedNotNull null
            val vals = (s["values"] as? JsonArray ?: s["data"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }.orEmpty()
            if (vals.isEmpty()) return@mapIndexedNotNull null
            ChartSeries(
                name = s.firstStr("name", "label") ?: "Series ${idx + 1}",
                values = vals,
            )
        }
        if (series.isEmpty()) null else ChartBlock(id = id, type = kind, title = title, labels = labels, series = series)
    }.getOrNull()

    private fun parseQuizJson(rawJson: String): QuizBlock? = runCatching {
        val obj = json.parseToJsonElement(repairJson(rawJson)).jsonObject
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
        val obj = json.parseToJsonElement(repairJson(rawJson)).jsonObject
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
        val obj = json.parseToJsonElement(repairJson(rawJson)).jsonObject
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
        val obj = json.parseToJsonElement(repairJson(rawJson)).jsonObject
        val id = obj.firstStr("id") ?: "slides-${rawJson.hashCode()}"
        val title = obj.firstStr("title", "heading", "topic", "name") ?: "Step-by-Step Visualization"
        val slidesArr = (obj["slides"] ?: obj["steps"] ?: obj["cards"] ?: obj["items"])?.jsonArray ?: return null
        val slides = slidesArr.mapIndexedNotNull { idx, el ->
            parseSingleSlide(el, idx)
        }
        val hasContent = slides.any {
            it.caption.isNotBlank() || it.nodes.isNotEmpty() || it.array.isNotEmpty() ||
                it.grid != null || it.edges.isNotEmpty() || it.codeLine.isNotBlank() ||
                it.highlightBadge.isNotBlank() || it.title != "Step ${it.stepNo}"
        }
        if (slides.isEmpty() || !hasContent) null else SlidesVisualizerBlock(id = id, title = title, slides = slides)
    }.getOrNull()

    private fun parseSingleSlide(el: kotlinx.serialization.json.JsonElement, idx: Int): VisualSlideItem? = runCatching {
        val stepNoDefault = idx + 1
        if (el is JsonPrimitive) {
            val text = el.content.trim().takeIf { it.isNotBlank() && it != "null" } ?: return null
            return VisualSlideItem(
                stepNo = stepNoDefault,
                title = "Step $stepNoDefault",
                caption = text,
            )
        }
        val s = el.jsonObject
        val stepNo = s["step"]?.jsonPrimitive?.intOrNull ?: s["index"]?.jsonPrimitive?.intOrNull ?: stepNoDefault
        val explicitTitle = s.firstStr("title", "heading", "label", "name", "topic", "header", "subject", "point")
        val nodes = parseSlideNodes(s)
        val arrayCells = parseSlideArray(s)
        val pointers = parseSlidePointers(s)
        val grid = parseSlideGrid(s)
        val edges = parseSlideEdges(s)
        val codeLine = s.firstStr("code_line", "code", "snippet", "example", "formula").orEmpty()
        val highlightBadge = s.firstStr("highlight_badge", "badge", "tag", "status").orEmpty()
        val hasStructured = nodes.isNotEmpty() || arrayCells.isNotEmpty() || grid != null || edges.isNotEmpty() || codeLine.isNotBlank()
        val caption = extractSlideCaption(s, !hasStructured)
        VisualSlideItem(
            stepNo = stepNo,
            title = explicitTitle ?: "Step $stepNo",
            caption = caption,
            codeLine = codeLine,
            highlightBadge = highlightBadge,
            nodes = nodes,
            array = arrayCells,
            pointers = pointers,
            grid = grid,
            edges = edges,
        )
    }.getOrNull()

    private fun parseSlideArray(s: JsonObject): List<VisualArrayCell> {
        val arr = (s["array"] as? JsonArray) ?: return emptyList()
        return arr.mapIndexedNotNull { idx, el ->
            when (el) {
                is JsonPrimitive -> VisualArrayCell(value = el.content, index = idx)
                is JsonObject -> {
                    val v = el.firstStr("value", "val", "label", "text") ?: return@mapIndexedNotNull null
                    VisualArrayCell(
                        value = v,
                        index = el["index"]?.jsonPrimitive?.intOrNull ?: idx,
                        state = (el.firstStr("state", "status") ?: "idle").lowercase(),
                    )
                }
                else -> null
            }
        }
    }

    private fun parseSlidePointers(s: JsonObject): List<VisualArrayPointer> {
        val raw = s["pointers"] ?: return emptyList()
        return when (raw) {
            is JsonArray -> raw.mapIndexedNotNull { idx, el ->
                val p = el as? JsonObject ?: return@mapIndexedNotNull null
                val name = p.firstStr("name", "label", "id") ?: "p$idx"
                val index = p["index"]?.jsonPrimitive?.intOrNull ?: p["idx"]?.jsonPrimitive?.intOrNull ?: return@mapIndexedNotNull null
                VisualArrayPointer(
                    name = name,
                    index = index,
                    colorRole = p.firstStr("colorRole", "color_role", "role") ?: "signal",
                )
            }
            is JsonObject -> raw.entries.mapNotNull { (k, v) ->
                val index = (v as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
                VisualArrayPointer(name = k, index = index)
            }
            else -> emptyList()
        }
    }

    private fun parseSlideGrid(s: JsonObject): VisualGridTrace? {
        val raw = s["grid"] ?: s["matrix"] ?: return null
        if (raw is JsonArray) {
            val rows = raw.mapNotNull { rowEl ->
                (rowEl as? JsonArray)?.map { cellEl ->
                    when (cellEl) {
                        is JsonPrimitive -> VisualGridCell(value = cellEl.content)
                        is JsonObject -> VisualGridCell(
                            value = cellEl.firstStr("value", "val", "label").orEmpty(),
                            state = (cellEl.firstStr("state", "status") ?: "idle").lowercase(),
                        )
                        else -> VisualGridCell("")
                    }
                }
            }
            return if (rows.isEmpty()) null else VisualGridTrace(rows = rows)
        }
        val g = raw as? JsonObject ?: return null
        val rowHeaders = (g["rowHeaders"] as? JsonArray ?: g["row_headers"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()
        val colHeaders = (g["colHeaders"] as? JsonArray ?: g["col_headers"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()
        val rowsArr = (g["rows"] as? JsonArray) ?: return null
        val rows = rowsArr.mapNotNull { rowEl ->
            (rowEl as? JsonArray)?.map { cellEl ->
                when (cellEl) {
                    is JsonPrimitive -> VisualGridCell(value = cellEl.content)
                    is JsonObject -> VisualGridCell(
                        value = cellEl.firstStr("value", "val", "label").orEmpty(),
                        state = (cellEl.firstStr("state", "status") ?: "idle").lowercase(),
                    )
                    else -> VisualGridCell("")
                }
            }
        }
        return if (rows.isEmpty()) null else VisualGridTrace(rowHeaders = rowHeaders, colHeaders = colHeaders, rows = rows)
    }

    private fun parseSlideEdges(s: JsonObject): List<VisualSlideEdge> {
        val arr = (s["edges"] as? JsonArray) ?: return emptyList()
        return arr.mapNotNull { el ->
            val e = el as? JsonObject ?: return@mapNotNull null
            val from = e.firstStr("from", "source", "src") ?: return@mapNotNull null
            val to = e.firstStr("to", "target", "dst") ?: return@mapNotNull null
            VisualSlideEdge(
                from = from,
                to = to,
                label = e.firstStr("label", "weight").orEmpty(),
                active = e["active"]?.jsonPrimitive?.booleanOrNull == true ||
                    e.firstStr("state")?.equals("active", ignoreCase = true) == true,
            )
        }
    }

    private fun parseSlideNodes(s: JsonObject): List<VisualSlideNode> {
        val arr = (s["nodes"] ?: s["states"] ?: s["components"])?.jsonArray ?: return emptyList()
        return arr.mapIndexedNotNull { nIdx, nEl ->
            runCatching {
                val n = nEl.jsonObject
                VisualSlideNode(
                    id = n.firstStr("id") ?: "n_$nIdx",
                    label = n.firstStr("label", "name", "title") ?: "Node ${nIdx + 1}",
                    state = (n.firstStr("state", "status") ?: "idle").lowercase(),
                    detail = n.firstStr("detail", "description", "value").orEmpty(),
                )
            }.getOrNull()
        }
    }

    private fun extractSlideCaption(s: JsonObject, allowFallbackKeys: Boolean): String {
        s.firstStr("caption", "description", "summary", "content", "text", "body", "explanation", "detail", "details", "meaning", "note")
            ?.let { return it }
        for (key in listOf("points", "bullets", "items", "highlights", "key_points")) {
            val arr = (s[key] as? JsonArray) ?: continue
            val lines = arr.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf { c -> c.isNotBlank() && c != "null" } }
            if (lines.isNotEmpty()) return lines.joinToString("\n") { "• $it" }
        }
        if (!allowFallbackKeys) return ""
        val ignored = setOf(
            "id", "step", "index", "title", "heading", "label", "name", "topic", "header", "subject", "point",
            "code_line", "code", "snippet", "example", "formula", "highlight_badge", "badge", "tag", "status",
            "nodes", "states", "components", "array", "pointers", "grid", "matrix", "edges",
        )
        return s.entries.mapNotNull { (k, v) ->
            if (k in ignored) return@mapNotNull null
            when (v) {
                is JsonPrimitive -> v.content.trim().takeIf { it.isNotBlank() && it != "null" }?.let { "$k: $it" }
                is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf { c -> c.isNotBlank() && c != "null" } }
                    .takeIf { it.isNotEmpty() }?.joinToString("; ")
                else -> null
            }
        }.joinToString("\n")
    }

    private fun JsonObject.firstStr(vararg keys: String): String? {
        for (k in keys) {
            strOrNull(k)?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    private fun JsonObject.strOrNull(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.content }.getOrNull()?.takeIf { it != "null" }
}
