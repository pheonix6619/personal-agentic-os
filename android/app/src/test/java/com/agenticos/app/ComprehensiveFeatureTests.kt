package com.agenticos.app

import com.agenticos.app.domain.model.AccentPreset
import com.agenticos.app.domain.model.AppPreferences
import com.agenticos.app.domain.model.BuiltInPersonalities
import com.agenticos.app.domain.model.LocalPersonalityConfig
import com.agenticos.app.domain.model.PromptComposer
import com.agenticos.app.domain.model.PromptTreeParser
import com.agenticos.app.domain.model.ThemeMode
import com.agenticos.app.domain.model.ToolRun
import com.agenticos.app.domain.model.RequestLifecycleState
import com.agenticos.app.domain.model.ResponseStylePreferences
import com.agenticos.app.domain.model.SurveyFieldType
import com.agenticos.app.domain.usecase.FillBlankDeckState
import com.agenticos.app.domain.usecase.InteractionEngine
import com.agenticos.app.domain.usecase.QuizDeckState
import com.agenticos.app.domain.usecase.SurveyFormState
import com.agenticos.app.ui.components.HtmlSvgSanitizer
import com.agenticos.app.ui.components.MarkdownBlock
import com.agenticos.app.ui.components.MarkdownBlockParser
import com.agenticos.app.ui.components.MathTextFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComprehensiveFeatureTests {

    @Test
    fun ordinaryJsonStaysOrdinaryCodeBlockAndMalformedQuizFallsBackToCode() {
        val raw = """
            ```json
            {"user":"alice","retries":3,"active":true}
            ```

            ```aos-quiz
            {broken_json:
            ```
        """.trimIndent()

        val blocks = MarkdownBlockParser.parse(raw)
        assertEquals(2, blocks.filterIsInstance<MarkdownBlock.Code>().size)
        assertTrue(blocks.none { it is MarkdownBlock.Quiz })
        assertTrue(blocks.none { it is MarkdownBlock.SurveyForm })
    }

    @Test
    fun buffersIncompleteStreamingQuizAndFormWithoutBrokenWidgets() {
        val streaming = """
            ```aos-quiz
            {"id":"q1","question":"Pick one"
            ```
        """.trimIndent().removeSuffix("```")

        val blocks = MarkdownBlockParser.parse(streaming, isStreaming = true)
        assertTrue(blocks.single() is MarkdownBlock.PendingStructuredArtifact)
    }

    @Test
    fun parsesMultiQuestionQuizFillBlankSurveyAndLatexMath() {
        val raw = """
            Inline math: ${'$'}x^2 + y^2 = r^2${'$'} and \( \alpha \le \beta \). Cost is $10 to $20.

            $$
            \int_0^1 x^2\,dx = \frac{1}{3}
            $$

            ```aos-quiz
            {
              "id": "deck1",
              "questions": [
                {"id":"q1","type":"true_false","question":"HTTP 200 means OK?","correct_option_id":"T","explanation":"200 is OK."},
                {"id":"q2","type":"multiple_choice","multi_select":true,"question":"Pick primes","options":[{"id":"A","label":"2"},{"id":"B","label":"4"},{"id":"C","label":"3"}],"correct_option_ids":["A","C"]}
              ]
            }
            ```

            ```aos-blank
            {
              "id":"bdeck",
              "title":"Complexity Check",
              "questions":[
                {"id":"bq1","prompt_template":"Binary search takes [[b1]] steps for [[b2]] elements.",
                 "blanks":[
                   {"id":"b1","label":"Exact","numeric":true,"accepted_answers":["4"]},
                   {"id":"b2","label":"N","numeric":false,"accepted_answers":["sixteen","16"]}
                 ],
                 "hint":"log2(16)",
                 "explanation":"2^4 = 16"}
              ]
            }
            ```

            ```aos-form
            {
              "id":"survey1",
              "title":"Onboarding Intake",
              "fields":[
                {"id":"name","label":"Full Name","type":"short_text","required":true},
                {"id":"bio","label":"Goals","type":"long_text"},
                {"id":"age","label":"Years","type":"numeric","required":true},
                {"id":"role","label":"Role","type":"single_select","options":["Dev","Student"]},
                {"id":"tags","label":"Topics","type":"multi_select","options":["AI","Systems"]},
                {"id":"region","label":"Region","type":"dropdown","options":["EU","US","APAC"]},
                {"id":"consent","label":"Share anonymized stats?","type":"yes_no","required":true},
                {"id":"start","label":"Target Date","type":"date"},
                {"id":"agree","label":"Accept terms","type":"checkbox","required":true}
              ]
            }
            ```
        """.trimIndent()

        val blocks = MarkdownBlockParser.parse(raw)
        val math = blocks.filterIsInstance<MarkdownBlock.MathBlock>().first()
        assertTrue(math.closed)
        assertTrue(math.latex.contains("\\int_0^1"))

        val formattedInline = MathTextFormatter.formatInlineLatex("Inline: \$x^2\$ and \\(\\alpha \\le \\beta\\). Cost $10 to $20.")
        assertTrue(formattedInline.contains("α"))
        assertTrue(formattedInline.contains("$10 to $20"))

        val quiz = blocks.filterIsInstance<MarkdownBlock.Quiz>().first().quiz
        assertEquals(2, quiz.questions.size)
        var quizState = QuizDeckState()
        quizState = InteractionEngine.toggleQuizOption(quizState, quiz.questions[0], "T")
        quizState = InteractionEngine.toggleQuizOption(quizState, quiz.questions[1], "A")
        quizState = InteractionEngine.toggleQuizOption(quizState, quiz.questions[1], "C")
        val graded = InteractionEngine.gradeQuiz(quiz, quizState)
        assertEquals(2, graded.scoreCorrect)
        assertEquals(2, graded.totalGradable)

        val blank = blocks.filterIsInstance<MarkdownBlock.FillBlank>().first().block
        val q0 = blank.questions.first()
        assertEquals(true, InteractionEngine.validateBlankSlot(q0.blanks[0], "4.0"))
        assertEquals(true, InteractionEngine.validateBlankSlot(q0.blanks[1], "Sixteen"))
        assertNull(InteractionEngine.validateBlankSlot(q0.blanks[0].copy(acceptedAnswers = emptyList()), "4"))
        val blankState = FillBlankDeckState(
            inputsByKey = mapOf(
                InteractionEngine.blankKey(q0.id, "b1") to "4",
                InteractionEngine.blankKey(q0.id, "b2") to "16",
            )
        )
        assertEquals(2 to 2, InteractionEngine.validateBlankQuestion(q0, blankState))

        val form = blocks.filterIsInstance<MarkdownBlock.SurveyForm>().first().form
        assertEquals(9, form.fields.size)
        assertEquals(SurveyFieldType.DATE, form.fields[7].type)
        val missingErrs = InteractionEngine.validateSurveyForm(form, SurveyFormState())
        assertTrue(missingErrs.containsKey("name"))
        assertTrue(missingErrs.containsKey("age"))
        assertTrue(missingErrs.containsKey("agree"))

        val validState = SurveyFormState(
            valuesByField = mapOf(
                "name" to listOf("Ada"),
                "age" to listOf("5"),
                "consent" to listOf("Yes"),
                "agree" to listOf("true"),
                "tags" to listOf("AI", "Systems"),
            )
        )
        assertTrue(InteractionEngine.validateSurveyForm(form, validState).isEmpty())
        val outbound = InteractionEngine.formatSurveySubmissionPrompt("Help me configure", form, validState)
        assertTrue(outbound.contains("Help me configure"))
        assertTrue(outbound.contains("Ada"))
        assertTrue(outbound.contains("without executing destructive actions"))
    }

    @Test
    fun sanitizesUntrustedHtmlAndSvgStrippingScriptsAndInlineHandlers() {
        val dirty = """
            <div>
              <script>alert(1)</script>
              <script>unclosed
              <iframe src="https://evil.example"></iframe>
              <svg onclick="steal()"><circle cx="10" cy="10" r="5" onload="bad()"/></svg>
              <a href="javascript:void(0)">click</a>
              <a href="&#x6a;avascript:alert(3)">entity</a>
              <a href="data:text/html,<script>alert(4)</script>">datahtml</a>
            </div>
        """.trimIndent()

        val doc = HtmlSvgSanitizer.wrapSanitizedDocument(dirty)
        assertFalse(doc.contains("<script", ignoreCase = true))
        assertFalse(doc.contains("<iframe", ignoreCase = true))
        assertFalse(doc.contains("onclick=", ignoreCase = true))
        assertFalse(doc.contains("onload=", ignoreCase = true))
        assertFalse(doc.contains("javascript:", ignoreCase = true))
        assertFalse(doc.contains("data:text/html", ignoreCase = true))
        assertTrue(doc.contains("script-src 'none'"))
        assertTrue(doc.contains("<circle"))
    }

    @Test
    fun composesFivePromptLayersWithoutOverwritingProtectedCoreRules() {
        val cfg = LocalPersonalityConfig(
            activePersonalityId = "jarvis",
            personalities = BuiltInPersonalities.all,
            stylePrefs = ResponseStylePreferences(
                tone = "Direct",
                responseLength = "Concise",
                formattingStyle = "Step-by-Step",
                explanationDepth = "Deep Expert",
                customInstructions = "Prefer Kotlin examples.",
            ),
        )
        val layers = PromptComposer.buildRequestLayers(cfg)
        assertEquals("J.A.R.V.I.S.", layers.personalityName)
        assertTrue(layers.customInstructions.contains("Prefer Kotlin examples."))
        val preview = PromptComposer.renderPreview(cfg)
        assertTrue(preview.indexOf("[Layer 1 - Core & Safety (Protected)]") < preview.indexOf("[Layer 2 - Personality (J.A.R.V.I.S.)]"))
        assertTrue(preview.indexOf("[Layer 2 - Personality (J.A.R.V.I.S.)]") < preview.indexOf("[Layer 3 - Custom Behavior Instructions]"))
    }

    @Test
    fun consolidatesMultipleQuizBlocksAndParsesBooleanOrIntModelDtos() {
        val fiveSeparateBlocks = """
            ### Question 1
            ```aos-quiz
            {"id":"q1","question":"Q1 text","multi_select":false,"options":[{"id":"A","label":"1"},{"id":"B","label":"2"}]}
            ```
            ### Question 2
            ```aos-quiz
            {"id":"q2","question":"Q2 text","multi_select":false,"options":[{"id":"A","label":"3"},{"id":"B","label":"4"}]}
            ```
        """.trimIndent()
        val blocks = MarkdownBlockParser.parse(fiveSeparateBlocks)
        val mergedQuizzes = blocks.filterIsInstance<MarkdownBlock.Quiz>()
        assertEquals(1, mergedQuizzes.size)
        assertEquals(2, mergedQuizzes.first().quiz.questions.size)

        val jsonPayload = """{"models":[{"model_id":"m1","display_name":"Test","supports_vision":false,"supports_tool_calling":true}]}"""
        val decoded = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            .decodeFromString(com.agenticos.app.data.remote.ModelListDto.serializer(), jsonPayload)
        assertFalse(decoded.models.first().supportsVision)
        assertTrue(decoded.models.first().supportsToolCalling)
    }

    @Test
    fun parsesAnimatedStepSlidesDeck() {
        val raw = """
            ```aos-slides
            {
              "id": "sync1",
              "title": "Variable-Level Synchronization",
              "slides": [
                {"step":1,"title":"Thread A acquires lock","caption":"Thread A owns mutex.","code_line":"synchronized(lock) { count++; }","nodes":[{"id":"t1","label":"Thread A","state":"active","detail":"Owner"},{"id":"t2","label":"Thread B","state":"waiting","detail":"Blocked"}]},
                {"step":2,"title":"Thread B proceeds","caption":"Lock released and acquired by B.","nodes":[{"id":"t1","label":"Thread A","state":"done","detail":"Released"},{"id":"t2","label":"Thread B","state":"active","detail":"Owner"}]}
              ]
            }
            ```
        """.trimIndent()
        val blocks = MarkdownBlockParser.parse(raw)
        val slides = blocks.filterIsInstance<MarkdownBlock.SlidesVisualizer>().first().block
        assertEquals("Variable-Level Synchronization", slides.title)
        assertEquals(2, slides.slides.size)
        assertEquals("active", slides.slides[0].nodes[0].state)
        assertEquals("waiting", slides.slides[0].nodes[1].state)
    }

    @Test
    fun deserializesUserApiKeyStatusAndArtifactExpiration() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val meJson = """
            {
              "user": {
                "id": "u-1",
                "username": "phoenix",
                "role": "owner",
                "has_api_key": true,
                "api_key_masked": "nvapi-••••9a1f",
                "key_hash_prefix": "ab12cd34ef56",
                "server_fallback_available": true
              },
              "csrf_token": "tok"
            }
        """.trimIndent()
        val me = json.decodeFromString(com.agenticos.app.data.remote.AuthMeDto.serializer(), meJson)
        assertEquals(true, me.user?.hasApiKey)
        assertEquals("nvapi-••••9a1f", me.user?.apiKeyMasked)
        assertEquals("ab12cd34ef56", me.user?.keyHashPrefix)

        val artJson = """
            {
              "artifacts": [
                {
                  "id": "a-1",
                  "filename": "report.pdf",
                  "byte_size": 2048,
                  "download_url": "/api/artifacts/a-1/download",
                  "expires_at_iso": "2026-12-15T10:00:00+00:00"
                }
              ]
            }
        """.trimIndent()
        val arts = json.decodeFromString(com.agenticos.app.data.remote.ArtifactListDto.serializer(), artJson)
        assertEquals("2026-12-15T10:00:00+00:00", arts.artifacts.first().expiresAtIso)

        val otaJson = """
            {
              "available": true,
              "version_code": 5,
              "version_name": "1.3.0",
              "sha256": "deadbeef1234",
              "byte_size": 2700000,
              "release_notes": "Added OTA updater",
              "download_url": "/api/app/download"
            }
        """.trimIndent()
        val ota = json.decodeFromString(com.agenticos.app.data.remote.OtaReleaseDto.serializer(), otaJson)
        assertTrue(ota.available)
        assertEquals(5, ota.versionCode)
        assertEquals("deadbeef1234", ota.sha256)
    }

    @Test
    fun parsesStandaloneAndFencedSvgAndInjectsThemeCssVariables() {
        val rawMarkdown = """
            Here is your chart:

            <svg viewBox="0 0 360 260">
              <circle cx="120" cy="120" r="80" fill="var(--accent)" />
            </svg>
        """.trimIndent()
        val blocks = MarkdownBlockParser.parse(rawMarkdown)
        val viz = blocks.filterIsInstance<MarkdownBlock.Visualizer>().firstOrNull()
        assertTrue(viz != null && viz.closed)
        assertTrue(viz!!.htmlSource.contains("<circle"))

        val wrapped = HtmlSvgSanitizer.wrapSanitizedDocument(viz.htmlSource, darkSurface = true)
        assertTrue(wrapped.contains(":root{--bg:#080807;--surface:#141412"))
        assertTrue(wrapped.contains("--accent:#34D399"))
    }

    @Test
    fun otaEvaluatorPromptsOnlyForNewerUndismissedRelease() {
        val upgrade = com.agenticos.app.domain.model.OtaReleaseInfo(
            available = true,
            versionCode = 6,
            versionName = "1.3.2",
            sha256 = "abc123",
            byteSize = 2700000L,
            releaseNotes = "Launch OTA fetch",
            downloadUrl = "/api/app/download",
            publishedAt = "2026-12-13T11:20:00Z",
        )
        assertTrue(com.agenticos.app.ui.components.OtaUpdateEvaluator.shouldPromptUpgrade(upgrade, 5, null))
        assertFalse(com.agenticos.app.ui.components.OtaUpdateEvaluator.shouldPromptUpgrade(upgrade, 6, null))
        assertFalse(com.agenticos.app.ui.components.OtaUpdateEvaluator.shouldPromptUpgrade(upgrade, 5, 6))
        assertFalse(com.agenticos.app.ui.components.OtaUpdateEvaluator.shouldPromptUpgrade(upgrade.copy(available = false), 5, null))
    }

    @Test
    fun animatedDrawsvgSvgPreservesSmilAndStripsScripts() {
        val drawsvgAnimatedSvg = """
            <svg viewBox="0 0 360 220" onclick="evil()">
              <script>alert(1)</script>
              <circle cx="40" cy="110" r="14" fill="#34d399">
                <animate attributeName="cx" dur="2s" values="40;320;40" repeatCount="indefinite" />
              </circle>
            </svg>
        """.trimIndent()
        val sanitized = HtmlSvgSanitizer.sanitizeBody(drawsvgAnimatedSvg)
        assertTrue(sanitized.contains("<animate"))
        assertFalse(sanitized.contains("<script", ignoreCase = true))
        assertFalse(sanitized.contains("onclick=", ignoreCase = true))
    }

    @Test
    fun personalityHarmonicPaletteAssignsDistinctThinkingAndSignalColors() {
        val starkIds = listOf("jarvis", "friday", "edith", "tony_stark", "ultron", "deadpool")
        assertEquals(starkIds.toSet(), BuiltInPersonalities.all.map { it.id }.toSet())
        val signals = starkIds.map { com.agenticos.app.ui.theme.personalityHarmonicPalette(it, isDark = true).signal }.toSet()
        assertEquals(starkIds.size, signals.size)
        starkIds.forEach { id ->
            val p = com.agenticos.app.ui.theme.personalityHarmonicPalette(id, isDark = true)
            assertTrue("Stark persona $id should have distinct thinking tone", p.signal != p.thinkingTone)
        }
        assertFalse(com.agenticos.app.data.remote.UserDto(id = "u1", username = "u").serverFallbackAvailable)
        assertFalse(com.agenticos.app.data.remote.ApiKeyStatusDto().serverFallbackAvailable)
    }

    @Test
    fun slidesParserHandlesAlternateKeysAndRejectsEmptyShells() {
        val alternateSlides = """
            ```aos-slides
            {"title":"Rate Limiting","steps":[{"heading":"Token Bucket","text":"Refills tokens smoothly."},{"name":"Leaky Bucket","points":["Fixed outflow","Drops overflow"]}]}
            ```
        """.trimIndent()
        val parsed = MarkdownBlockParser.parse(alternateSlides).filterIsInstance<MarkdownBlock.SlidesVisualizer>().firstOrNull()
        assertNotNull(parsed)
        assertEquals("Rate Limiting", parsed!!.block.title)
        assertEquals(2, parsed.block.slides.size)
        assertEquals("Token Bucket", parsed.block.slides[0].title)
        assertEquals("Refills tokens smoothly.", parsed.block.slides[0].caption)
        assertEquals("Leaky Bucket", parsed.block.slides[1].title)
        assertTrue(parsed.block.slides[1].caption.contains("• Fixed outflow"))

        val emptyShell = """
            ```aos-slides
            {"title":"Broken Deck","slides":[{},{},{}]}
            ```
        """.trimIndent()
        val parsedEmpty = MarkdownBlockParser.parse(emptyShell).filterIsInstance<MarkdownBlock.SlidesVisualizer>()
        assertTrue("Empty slide stubs must not render blank Step cards", parsedEmpty.isEmpty())

        val mmdDoc = HtmlSvgSanitizer.wrapMermaidDocument(
            "graph TD\n  A[Test</script><img onerror=alert(1)>] --> B",
            darkSurface = true,
            nonce = "testnonce123",
        )
        assertTrue(mmdDoc.contains("nonce=\"testnonce123\""))
        assertTrue(mmdDoc.contains("securityLevel:'strict'"))
        assertFalse(mmdDoc.contains("A[Test</script>"))
    }

    @Test
    fun requestLifecycleStatesAreMutuallyExclusiveAndTerminateCleanly() {
        val activeStates = listOf(
            RequestLifecycleState.PREPARING,
            RequestLifecycleState.THINKING,
            RequestLifecycleState.TOOL_EXECUTION,
            RequestLifecycleState.RESPONDING,
        )
        val terminalStates = listOf(
            RequestLifecycleState.IDLE,
            RequestLifecycleState.COMPLETED,
            RequestLifecycleState.CANCELLED,
            RequestLifecycleState.FAILED,
        )
        assertTrue(activeStates.all { it.isActive() })
        assertTrue(terminalStates.none { it.isActive() })
        assertEquals(
            setOf("IDLE", "PREPARING", "THINKING", "TOOL_EXECUTION", "RESPONDING", "COMPLETED", "CANCELLED", "FAILED"),
            RequestLifecycleState.entries.map { it.name }.toSet(),
        )
    }

    @Test
    fun promptTreeParserExtractsDomainsDetectsTasksAndSplitsBranches() {
        assertEquals("arxiv.org", PromptTreeParser.extractDomain("https://www.arxiv.org/abs/2401.00001", "arXiv"))
        assertEquals("docs.python.org", PromptTreeParser.extractDomain("http://docs.python.org/3/library/", "Python"))
        assertEquals("FallbackTitle", PromptTreeParser.extractDomain("not-a-url", "FallbackTitle · details"))

        assertTrue(PromptTreeParser.isAutonomousTaskPrompt("Create a PDF summary report of quantum LDPC codes"))
        assertFalse(PromptTreeParser.isAutonomousTaskPrompt("What is the capital of France?"))

        val tree = PromptTreeParser.parse(
            prompt = "Compare Rust and Go; search latest benchmarks and then generate PDF report",
            toolRuns = listOf(ToolRun(stepNo = 1, toolName = "web_search", status = "completed", durationMs = 120, outputPreview = "")),
            thinkingText = "Evaluating memory models and concurrency primitives.",
        )
        assertTrue(tree.branches.size >= 3)
        assertEquals("parallel", tree.executionMode)
        assertTrue(tree.branches.any { it.kind == "document" && it.label.contains("Compare Rust") })
        assertTrue(tree.branches.any { it.kind == "thinking" })
        assertTrue(tree.branches.any { it.kind == "search" && it.label.contains("web_search") })

        val prefs = AppPreferences(
            serverUrl = "https://example.com",
            themeMode = ThemeMode.DARK,
            accentPreset = AccentPreset.SAGE_EMERALD,
            useDynamicColor = false,
            hapticsEnabled = true,
            reducedMotionOverride = false,
        )
        assertTrue(prefs.thinkingEnabled)
        assertTrue(prefs.toolsEnabled)
    }
}
