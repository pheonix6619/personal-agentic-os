package com.agenticos.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.agenticos.app.domain.model.ThemeMode
import com.agenticos.app.ui.components.AosComposerDock
import com.agenticos.app.ui.theme.AtelierTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AosComposeUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun composerDockExposesThinkToolsClipAndNoClearButton() {
        var thinkingToggled = false
        var toolsToggled = false
        var attachmentsOpened = false
        var prompt by mutableStateOf("Compare algorithms")

        composeRule.setContent {
            AtelierTheme(themeMode = ThemeMode.DARK) {
                AosComposerDock(
                    promptText = prompt,
                    thinkingEnabled = true,
                    toolsEnabled = true,
                    supportsTools = true,
                    pendingImages = emptyList(),
                    quizAttachmentSummary = null,
                    isUploadingImage = false,
                    isStreaming = false,
                    hapticsEnabled = false,
                    onPromptChange = { prompt = it },
                    onToggleThinking = { thinkingToggled = true },
                    onToggleTools = { toolsToggled = true },
                    onOpenAttachments = { attachmentsOpened = true },
                    onRemoveImage = {},
                    onClearQuizAttachment = {},
                    onSend = {},
                    onStop = {},
                )
            }
        }

        composeRule.onNodeWithText("Think").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Tools").assertIsDisplayed().performClick()
        composeRule.onNodeWithContentDescription("Attach files, photos, or camera").assertIsDisplayed().performClick()
        assertTrue(composeRule.onAllNodesWithText("Clear").fetchSemanticsNodes().isEmpty())

        assertTrue(thinkingToggled)
        assertTrue(toolsToggled)
        assertTrue(attachmentsOpened)
    }
}
