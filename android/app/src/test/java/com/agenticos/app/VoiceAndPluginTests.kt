package com.agenticos.app

import com.agenticos.app.data.voice.OnDeviceVoiceCoordinator
import com.agenticos.app.data.voice.SpeechScriptParser
import com.agenticos.app.domain.model.BuiltInPersonaVoices
import com.agenticos.app.domain.model.DevicePluginId
import com.agenticos.app.domain.model.McpServerConfig
import com.agenticos.app.domain.model.PersonaVoiceProfile
import com.agenticos.app.domain.model.PluginConfig
import com.agenticos.app.domain.model.VoiceEngineType
import com.agenticos.app.domain.model.VoiceLanguage
import com.agenticos.app.domain.model.VoiceModelArch
import com.agenticos.app.domain.model.VoiceModelCatalog
import com.agenticos.app.domain.model.VoiceModelKind
import com.agenticos.app.domain.model.VoicePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceAndPluginTests {

    @Test
    fun voiceModelCatalogIntegrityAndLicenses() {
        val models = VoiceModelCatalog.models
        assertEquals(2, models.size)
        assertEquals(models.size, models.map { it.id }.distinct().size)
        models.forEach { spec ->
            assertTrue("Expected positive sizeMb for ${spec.id}", spec.sizeMb > 0)
            assertTrue("Expected positive ramMb for ${spec.id}", spec.ramMb > 0)
            assertTrue("Expected permissive OSS license for ${spec.id}", spec.license in setOf("MIT", "Apache-2.0"))
            val hasSource = !spec.archiveUrl.isNullOrBlank() || spec.files.isNotEmpty()
            assertTrue("Expected download source for ${spec.id}", hasSource)
            spec.archiveUrl?.let { assertTrue(it.startsWith("https://")) }
            spec.files.forEach { assertTrue(it.url.startsWith("https://")) }
        }
        assertTrue(models.any { it.kind == VoiceModelKind.STT && it.id == "zipformer_en_in_int8" })
        assertTrue(models.any { it.kind == VoiceModelKind.TTS && it.id == "kokoro_multi_lang_int8" && it.arch == VoiceModelArch.KOKORO })
    }

    @Test
    fun speechScriptParserHandlesPausesProsodyAndPersonaVoices() {
        val ultronProfile = BuiltInPersonaVoices.forPersonality("ultron")
        assertTrue(ultronProfile.baseSpeed in 0.95f..1.02f)
        assertEquals(1.0f, ultronProfile.pauseMultiplier, 0.01f)
        assertEquals(17, ultronProfile.kokoroSpeakerId)
        assertEquals("Magpie-Multilingual.EN-US.Jason.Angry", ultronProfile.magpieVoice)

        val chunks = SpeechScriptParser.parse(
            "Well... [slow]elementary pocket math.[/slow] [pause 500ms] [stress]Listen[/stress] [pause] *carefully.*\n\nNew paragraph!",
            ultronProfile,
        )
        assertTrue(chunks.size >= 4)
        assertTrue(chunks.all { it.pauseAfterMs <= 420L || it.pauseAfterMs >= 500L })
        assertTrue(chunks.any { it.rateMultiplier < 0.85f && it.text.contains("elementary") })
        assertTrue(chunks.any { it.pauseAfterMs >= 500L })
        assertTrue(chunks.any { it.pitchMultiplier > 1.0f && it.text.contains("Listen") })

        val batches = SpeechScriptParser.parseForSentenceStreaming(
            "### Title\nFirst crisp sentence. Second sentence [pause 400ms] flows seamlessly! Third very short sentence.",
            maxChunkChars = 55,
        )
        assertTrue(batches.size >= 2)
        assertFalse(batches.joinToString(" ").contains("[pause"))
        assertFalse(batches.joinToString(" ").contains("###"))

        val display = SpeechScriptParser.stripMarkupForDisplay(
            "Wait [pause 400ms] [slow]one second[/slow] and [stress]focus[/stress]."
        )
        assertFalse(display.contains("[pause"))
        assertFalse(display.contains("[slow]"))
        assertFalse(display.contains("[stress]"))
        assertTrue(display.contains("one second"))
        assertTrue(display.contains("focus"))

        val prefs = VoicePreferences()
        assertTrue(prefs.preferOfflineSystemStt)
        assertEquals(26, prefs.effectiveProfileFor("jarvis").kokoroSpeakerId)
        val overridden = prefs.copy(
            personaVoiceOverrides = mapOf("jarvis" to PersonaVoiceProfile(kokoroSpeakerId = 24, baseSpeed = 0.92f))
        )
        assertEquals(24, overridden.effectiveProfileFor("jarvis").kokoroSpeakerId)
    }

    @Test
    fun sanitizeSpeechTextAndDetectTeluguScript() {
        val raw = "### Summary\nUse **fast** `sherpa`:\n```kotlin\nval x = 1\n```\nDone!"
        val cleaned = OnDeviceVoiceCoordinator.sanitizeSpeechText(raw)
        assertFalse(cleaned.contains("```"))
        assertFalse(cleaned.contains("val x = 1"))
        assertTrue(cleaned.contains("code block"))
        assertTrue(cleaned.contains("Summary"))
        assertTrue(cleaned.contains("Done!"))

        assertTrue(OnDeviceVoiceCoordinator.containsTeluguScript("నమస్కారం"))
        assertTrue(OnDeviceVoiceCoordinator.containsTeluguScript("Hello తెలుగు"))
        assertFalse(OnDeviceVoiceCoordinator.containsTeluguScript("Indian English voice input"))
    }

    @Test
    fun devicePluginConfirmationBoundariesAndVoiceDefaults() {
        assertFalse(DevicePluginId.DEVICE_INFO.requiresConfirmation)
        assertFalse(DevicePluginId.CLIPBOARD_SHARE.requiresConfirmation)
        assertTrue(DevicePluginId.APP_LAUNCHER.requiresConfirmation)
        assertTrue(DevicePluginId.LOCAL_NOTIFICATIONS.requiresConfirmation)

        val prefs = VoicePreferences()
        assertEquals(VoiceEngineType.SERVER_NIM, prefs.sttEngine)
        assertEquals(VoiceEngineType.SERVER_NIM, prefs.ttsEngine)
        assertEquals("zipformer_en_in_int8", prefs.activeSttModelId)
        assertEquals("kokoro_multi_lang_int8", prefs.activeTtsModelId)
        assertEquals(VoiceLanguage.EN_IN, prefs.language)
        assertFalse(prefs.autoSpeakReplies)

        val mcp = McpServerConfig("c7", "Context7", "https://mcp.context7.com/mcp", "http", true, readOnly = true)
        val plugin = PluginConfig("context7_docs", "Context7 Docs", true)
        assertTrue(mcp.readOnly)
        assertEquals("server", plugin.executionScope)
    }
}
