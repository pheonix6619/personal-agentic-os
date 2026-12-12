package com.agenticos.app

import com.agenticos.app.ui.components.MarkdownBlock
import com.agenticos.app.ui.components.MarkdownBlockParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {

    @Test
    fun parsesQuizVisualizerTableAndCodeBlocks() {
        val sample = """
            # Sorting Notes

            | Algorithm | Worst |
            | --- | --- |
            | Mergesort | O(n log n) |

            ```html
            <title>Sort Visual</title>
            <div>ok</div>
            ```

            ```aos-quiz
            {"id":"q1","question":"Best case?","multi_select":false,"options":[{"id":"A","label":"O(n)"},{"id":"B","label":"O(n^2)"}]}
            ```
        """.trimIndent()

        val blocks = MarkdownBlockParser.parse(sample)
        assertTrue(blocks.any { it is MarkdownBlock.Heading && it.text == "Sorting Notes" })
        assertTrue(blocks.any { it is MarkdownBlock.Table && it.rows.firstOrNull()?.get(0) == "Mergesort" })
        val viz = blocks.filterIsInstance<MarkdownBlock.Visualizer>().first()
        assertEquals("Sort Visual", viz.title)
        assertTrue(viz.closed)
        val quiz = blocks.filterIsInstance<MarkdownBlock.Quiz>().first()
        assertEquals("Best case?", quiz.quiz.question)
        assertEquals(2, quiz.quiz.options.size)
    }

    @Test
    fun keepsUnclosedHtmlFenceAsPendingWhileStreaming() {
        val partial = "```html\n<div>loading"
        val blocks = MarkdownBlockParser.parse(partial)
        val pending = blocks.filterIsInstance<MarkdownBlock.PendingStructuredArtifact>().first()
        assertTrue(pending.kindLabel.contains("visual", ignoreCase = true))
    }
}
