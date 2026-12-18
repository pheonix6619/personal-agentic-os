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
        val blocks = MarkdownBlockParser.parse(partial, isStreaming = true)
        val pending = blocks.filterIsInstance<MarkdownBlock.PendingStructuredArtifact>().first()
        assertTrue(pending.kindLabel.contains("visual", ignoreCase = true))
    }

    @Test
    fun parsesSingleAsteriskStandaloneHeadingAndPreservesMath() {
        val doc = """
            *Key Takeaways*

            Here is inline *bold emphasis* and math 3 * 4 = 12.
        """.trimIndent()
        val blocks = MarkdownBlockParser.parse(doc)
        assertTrue(blocks.any { it is MarkdownBlock.Heading && it.text == "Key Takeaways" })
        assertTrue(blocks.any { it is MarkdownBlock.Paragraph && it.text.contains("3 * 4 = 12") })
    }

    @Test
    fun repairsDirtyAndTruncatedJsonAndSalvagesCompletedStreamBlocks() {
        val dirtySlides = """
            ```aos-slides
            // leading comment
            {
              “title”: “Binary Search Trace”,
              "slides": [
                {
                  "step": 1,
                  "title": "Midpoint",
                  "caption": "Inspect mid index", /* inline comment */
                  "array": [{"value": 2, "index": 0}, {"value": 8, "index": 1, "state": "comparing"}],
                  "pointers": {"mid": 1},
                },
              ]
        """.trimIndent()

        // While actively streaming without closing fence, show PendingStructuredArtifact
        val liveBlocks = MarkdownBlockParser.parse(dirtySlides, isStreaming = true)
        assertTrue(liveBlocks.any { it is MarkdownBlock.PendingStructuredArtifact })

        // Once finished (!isStreaming), repairJson salvages the truncated slides cleanly!
        val finalBlocks = MarkdownBlockParser.parse(dirtySlides, isStreaming = false)
        val deck = finalBlocks.filterIsInstance<MarkdownBlock.SlidesVisualizer>().firstOrNull()
        assertTrue("Expected salvaged slides block", deck != null)
        assertEquals("Binary Search Trace", deck!!.block.title)
        assertEquals(2, deck.block.slides.first().array.size)
        assertEquals("mid", deck.block.slides.first().pointers.first().name)
    }

    @Test
    fun parsesTypedGridEdgesChartMermaidAndFlexibleTables() {
        val rich = """
            Algorithm | Time | Note
            --- | ---: | ---
            Merge | O(n log n) | Uses \| merge step

            ```aos-chart
            {"type":"bar","title":"Model Latency","labels":["M1","M2"],"series":[{"name":"Ping","values":[320,640]}]}
            ```

            ```mermaid
            flowchart LR
              A[Client] --> B[Gateway]
            ```

            ```aos-slides
            {"title":"DP Grid","slides":[{"step":1,"title":"Fill cell","caption":"dp[1][1]","grid":{"rowHeaders":["r0"],"colHeaders":["c0","c1"],"rows":[[{"value":"0"},{"value":"5","state":"active"}]]},"nodes":[{"id":"n1","label":"Start"},{"id":"n2","label":"End"}],"edges":[{"from":"n1","to":"n2","active":true}]}]}
            ```
        """.trimIndent()

        val blocks = MarkdownBlockParser.parse(rich)
        val table = blocks.filterIsInstance<MarkdownBlock.Table>().first()
        assertEquals("Uses | merge step", table.rows.first()[2])
        val chart = blocks.filterIsInstance<MarkdownBlock.Chart>().first()
        assertEquals("bar", chart.block.type)
        assertEquals(2, chart.block.series.first().values.size)
        val mermaid = blocks.filterIsInstance<MarkdownBlock.Mermaid>().first()
        assertTrue(mermaid.diagram.contains("flowchart LR"))
        val slides = blocks.filterIsInstance<MarkdownBlock.SlidesVisualizer>().first()
        assertEquals("5", slides.block.slides.first().grid?.rows?.first()?.get(1)?.value)
        assertEquals(1, slides.block.slides.first().edges.size)
        assertTrue(slides.rawSource.contains("DP Grid"))
    }

    @Test
    fun parsesUnifiedAosVizEnvelopesAndFallsBackSafelyOnMalformed() {
        val sample = """
            ```aos-viz
            {"type":"diagram","format":"mermaid","title":"Auth Flow","content":"flowchart TD\nA[App]-->B[API]","description":"Token validation"}
            ```

            ```aos-viz
            {"type":"diagram","format":"svg","title":"Vector Box","content":"<svg viewBox='0 0 10 10'><rect width='10' height='10'/></svg>"}
            ```

            ```aos-viz
            {"type":"diagram","format":"chart","title":"Latency Chart","content":{"type":"bar","labels":["P50","P99"],"series":[{"name":"ms","values":[120,450]}]}}
            ```

            ```aos-viz
            {"type":"diagram","format":"mermaid","title":"Broken","content":""}
            ```
        """.trimIndent()

        val blocks = MarkdownBlockParser.parse(sample)
        val mmd = blocks.filterIsInstance<MarkdownBlock.Mermaid>().first()
        assertEquals("Auth Flow", mmd.title)
        assertEquals("Token validation", mmd.description)
        assertTrue(mmd.diagram.contains("A[App]-->B[API]"))

        val viz = blocks.filterIsInstance<MarkdownBlock.Visualizer>().first()
        assertEquals("Vector Box", viz.title)
        assertTrue(viz.htmlSource.contains("<svg"))

        val chart = blocks.filterIsInstance<MarkdownBlock.Chart>().first()
        assertEquals("Latency Chart", chart.block.title)
        assertEquals(listOf("P50", "P99"), chart.block.labels)
        assertTrue(chart.rawSource.contains("Latency Chart"))

        val fallback = blocks.filterIsInstance<MarkdownBlock.Code>().first()
        assertEquals("aos-viz", fallback.language)
        assertTrue(fallback.code.contains("Broken"))
    }
}
