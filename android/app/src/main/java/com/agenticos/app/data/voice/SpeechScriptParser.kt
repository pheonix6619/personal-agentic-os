package com.agenticos.app.data.voice

import com.agenticos.app.domain.model.PersonaVoiceProfile
import kotlin.math.roundToLong

data class TtsSpeechChunk(
    val text: String,
    val rateMultiplier: Float = 1.0f,
    val pitchMultiplier: Float = 1.0f,
    val pauseAfterMs: Long = 160L,
)

/**
 * Converts Markdown and optional expressive cues (`...`, `[pause 500ms]`, `[slow]...[/slow]`,
 * `[fast]...[/fast]`, `[low]...[/low]`, `[high]...[/high]`, `*emphasis*`) into timed speech segments.
 */
object SpeechScriptParser {

    private val CODE_BLOCK_RE = Regex("```[\\s\\S]*?```")
    private val EXPLICIT_PAUSE_RE = Regex("\\[pause(?:\\s+(\\d+(?:\\.\\d+)?)(ms|s)?)?\\s*]", RegexOption.IGNORE_CASE)
    private val TAGGED_SPAN_RE = Regex(
        "\\[(slow|fast|low|high|stress)](.*?)\\[/\\1]",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    /**
     * Removes TTS prosody cues (`[pause ...]`, `[slow]...[/slow]`, `[stress]...[/stress]`, etc.)
     * for clean visual rendering in chat bubbles while preserving inner text and `*emphasis*`.
     */
    fun stripMarkupForDisplay(rawText: String): String {
        if (rawText.isBlank()) return rawText
        return rawText
            .replace(EXPLICIT_PAUSE_RE, " ")
            .replace(TAGGED_SPAN_RE) { it.groupValues[2] }
            .replace(Regex("[ \\t]{2,}"), " ")
            .trim()
    }

    /**
     * Groups clean prose into fluent sentence batches (max ~220 chars) for fast pipelined server TTS
     * with natural intonation and zero artificial mid-sentence dead air.
     */
    fun parseForSentenceStreaming(rawText: String, maxChunkChars: Int = 220): List<String> {
        if (rawText.isBlank()) return emptyList()
        val clean = stripMarkupForDisplay(rawText)
            .replace(CODE_BLOCK_RE, "\nCode block.\n")
            .replace(Regex("(?m)^#{1,6}\\s+"), "")
            .replace(Regex("(?m)^[>*\\-+]+\\s+"), "")
            .replace(Regex("[`_*]"), "")
            .replace("...", ",")
            .replace("…", ",")
            .replace("\r\n", "\n")
            .trim()
        if (clean.isBlank()) return emptyList()

        val sentences = Regex("[^.!?\\n]+[.!?]?")
            .findAll(clean)
            .map { it.value.replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotBlank() }
            .toList()
        if (sentences.isEmpty()) return listOf(clean)

        val batches = mutableListOf<String>()
        val buf = StringBuilder()
        for (s in sentences) {
            if (buf.isNotEmpty() && buf.length + 1 + s.length > maxChunkChars) {
                batches += buf.toString().trim()
                buf.clear()
            }
            if (buf.isNotEmpty()) buf.append(' ')
            buf.append(s)
        }
        if (buf.isNotEmpty()) batches += buf.toString().trim()
        return batches
    }

    fun parse(rawText: String, profile: PersonaVoiceProfile = PersonaVoiceProfile()): List<TtsSpeechChunk> {
        if (rawText.isBlank()) return emptyList()
        val normalized = rawText
            .replace(CODE_BLOCK_RE, "\nCode block.\n")
            .replace(Regex("(?m)^#{1,6}\\s+"), "")
            .replace(Regex("(?m)^[>*\\-+]+\\s+"), "")
            .replace(Regex("[`_]"), " ")
            .replace("\r\n", "\n")
            .trim()

        val output = mutableListOf<TtsSpeechChunk>()
        val pauseScale = profile.pauseMultiplier.coerceIn(0.6f, 2.0f)

        // First split on explicit [pause ...] markers
        val chunksWithPauses = splitByExplicitPause(normalized)
        for ((textChunk, explicitPauseMs) in chunksWithPauses) {
            if (textChunk.isBlank()) {
                if (explicitPauseMs > 0 && output.isNotEmpty()) {
                    val last = output.removeAt(output.lastIndex)
                    output += last.copy(pauseAfterMs = (last.pauseAfterMs + explicitPauseMs).coerceAtMost(2500L))
                }
                continue
            }
            // Extract tagged prosody spans ([slow], [fast], [low], [high]) while keeping normal text
            var cursor = 0
            val matches = TAGGED_SPAN_RE.findAll(textChunk).toList()
            if (matches.isEmpty()) {
                appendPunctuationSegments(textChunk, 1.0f, 1.0f, pauseScale, output)
            } else {
                for (m in matches) {
                    if (m.range.first > cursor) {
                        appendPunctuationSegments(
                            textChunk.substring(cursor, m.range.first),
                            1.0f,
                            1.0f,
                            pauseScale,
                            output,
                        )
                    }
                    val tag = m.groupValues[1].lowercase()
                    val inner = m.groupValues[2]
                    val (rateMul, pitchMul) = when (tag) {
                        "slow" -> 0.80f to 0.96f
                        "fast" -> 1.16f to 1.03f
                        "low" -> 0.90f to 0.82f
                        "high" -> 1.04f to 1.14f
                        "stress" -> 0.90f to 1.07f
                        else -> 1.0f to 1.0f
                    }
                    appendPunctuationSegments(inner, rateMul, pitchMul, pauseScale, output)
                    cursor = m.range.last + 1
                }
                if (cursor < textChunk.length) {
                    appendPunctuationSegments(
                        textChunk.substring(cursor),
                        1.0f,
                        1.0f,
                        pauseScale,
                        output,
                    )
                }
            }

            if (explicitPauseMs > 0 && output.isNotEmpty()) {
                val last = output.removeAt(output.lastIndex)
                output += last.copy(pauseAfterMs = (explicitPauseMs * pauseScale).roundToLong().coerceIn(80L, 2500L))
            }
        }
        return output.filter { it.text.isNotBlank() }
    }

    private fun splitByExplicitPause(input: String): List<Pair<String, Long>> {
        val parts = mutableListOf<Pair<String, Long>>()
        var cursor = 0
        for (m in EXPLICIT_PAUSE_RE.findAll(input)) {
            val numStr = m.groupValues.getOrNull(1).orEmpty()
            val num = numStr.toDoubleOrNull() ?: 350.0
            val unit = m.groupValues.getOrNull(2).orEmpty().lowercase()
            val ms = if (unit == "s") (num * 1000.0).roundToLong() else num.roundToLong()
            parts += input.substring(cursor, m.range.first) to ms.coerceIn(60L, 2500L)
            cursor = m.range.last + 1
        }
        if (cursor < input.length) {
            parts += input.substring(cursor) to 0L
        }
        return parts
    }

    private fun appendPunctuationSegments(
        chunk: String,
        rateMul: Float,
        pitchMul: Float,
        pauseScale: Float,
        out: MutableList<TtsSpeechChunk>,
    ) {
        val paragraphs = chunk.split(Regex("\\n{2,}"))
        paragraphs.forEachIndexed { pIdx, para ->
            val cleanPara = para.replace('\n', ' ').trim()
            if (cleanPara.isEmpty()) return@forEachIndexed
            // Split sentences & dramatic breaks while retaining delimiter cues
            val sentenceRegex = Regex("([^.!?;:—…]+(?:\\.\\.\\.|[.!?;:—…])?)")
            val tokens = sentenceRegex.findAll(cleanPara)
                .map { it.value.trim() }
                .filter { it.isNotEmpty() }
                .toList()

            tokens.forEachIndexed { tIdx, rawSeg ->
                val isEmphasis = rawSeg.contains('*')
                val spoken = rawSeg.replace("*", "").replace(Regex("\\s+"), " ").trim()
                if (spoken.isEmpty()) return@forEachIndexed

                val basePause = when {
                    rawSeg.endsWith("...") || rawSeg.endsWith("…") || rawSeg.endsWith("—") -> 180L
                    rawSeg.endsWith(".") || rawSeg.endsWith("!") || rawSeg.endsWith("?") -> 140L
                    rawSeg.endsWith(";") || rawSeg.endsWith(":") -> 100L
                    else -> 50L
                }
                val paraExtra = if (tIdx == tokens.lastIndex && pIdx < paragraphs.lastIndex) 90L else 0L
                val finalPause = ((basePause + paraExtra) * pauseScale).roundToLong().coerceIn(40L, 420L)

                val effectiveRate = if (isEmphasis) (rateMul * 0.92f) else rateMul
                out += TtsSpeechChunk(
                    text = spoken,
                    rateMultiplier = effectiveRate.coerceIn(0.65f, 1.5f),
                    pitchMultiplier = pitchMul.coerceIn(0.65f, 1.5f),
                    pauseAfterMs = finalPause,
                )
            }
        }
    }
}
