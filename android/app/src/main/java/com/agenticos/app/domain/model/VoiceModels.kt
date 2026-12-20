package com.agenticos.app.domain.model

enum class VoiceEngineType(val label: String) {
    SERVER_NIM("Server (NIM)"),
    SHERPA_ONNX("Offline Local"),
    SYSTEM_ON_DEVICE("System"),
}

enum class VoiceLanguage(val tag: String, val label: String) {
    EN_IN("en-IN", "English (India)"),
    EN_US("en-US", "English (US)"),
    TE_IN("te-IN", "Telugu"),
    AUTO("auto", "Auto"),
}

enum class VoiceModelKind {
    VAD,
    STT,
    TTS,
}

enum class VoiceModelArch {
    SILERO_VAD,
    STREAMING_ZIPFORMER,
    MOONSHINE_TINY,
    WHISPER_TINY,
    WHISPER_BASE_EN,
    VITS_PIPER,
    KOKORO,
}

enum class VoiceModelInstallState {
    NOT_INSTALLED,
    DOWNLOADING,
    INSTALLED,
    UPDATE_AVAILABLE,
    ERROR,
}

enum class SttSessionState {
    IDLE,
    LISTENING,
    PROCESSING,
    ERROR,
}

enum class TtsPlaybackState {
    IDLE,
    SPEAKING,
    PAUSED,
    ERROR,
}

data class VoiceModelFileSpec(
    val relativePath: String,
    val url: String,
    val expectedBytes: Long = 0L,
)

data class VoiceModelSpec(
    val id: String,
    val name: String,
    val kind: VoiceModelKind,
    val arch: VoiceModelArch,
    val languageLabel: String,
    val version: String,
    val sizeMb: Int,
    val ramMb: Int,
    val license: String,
    val description: String,
    val archiveUrl: String? = null,
    val files: List<VoiceModelFileSpec> = emptyList(),
)

data class VoiceModelItem(
    val spec: VoiceModelSpec,
    val installState: VoiceModelInstallState = VoiceModelInstallState.NOT_INSTALLED,
    val progress: Float = 0f,
    val installedBytes: Long = 0L,
    val errorMessage: String? = null,
)

data class PersonaVoiceProfile(
    val kokoroSpeakerId: Int = 26,
    val magpieVoice: String = "Magpie-Multilingual.EN-US.Aria",
    val baseSpeed: Float = 1.02f,
    val basePitch: Float = 1.0f,
    val pauseMultiplier: Float = 1.0f,
)

object BuiltInPersonaVoices {
    val magpieVoices: List<Pair<String, String>> = listOf(
        "Magpie-Multilingual.EN-US.Jason.Angry" to "Jason · Commanding (M)",
        "Magpie-Multilingual.EN-US.Jason" to "Jason · Balanced (M)",
        "Magpie-Multilingual.EN-US.Leo.Calm" to "Leo · Calm (M)",
        "Magpie-Multilingual.EN-US.Ray" to "Ray · Crisp (M)",
        "Magpie-Multilingual.EN-US.Aria" to "Aria · Clear (F)",
        "Magpie-Multilingual.EN-US.Sofia" to "Sofia · Warm (F)",
        "Magpie-Multilingual.EN-US.Jason.Happy" to "Jason · Lively (M)",
        "Magpie-Multilingual.EN-US.Mia" to "Mia · Soft (F)",
    )

    val kokoroSpeakers: List<Pair<Int, String>> = listOf(
        26 to "George (British M)",
        24 to "Daniel (British M)",
        17 to "Onyx (Deep M)",
        14 to "Fenrir (Bold M)",
        16 to "Michael (Calm M)",
        18 to "Puck (Lively M)",
        21 to "Emma (British F)",
        23 to "Lily (British F)",
        3 to "Heart (Warm F)",
        7 to "Nova (Clear F)",
        10 to "Sky (Soft F)",
        0 to "Alloy (Neutral F)",
    )

    fun forPersonality(personalityId: String): PersonaVoiceProfile = when (personalityId.lowercase()) {
        "ultron" -> PersonaVoiceProfile(
            kokoroSpeakerId = 17,
            magpieVoice = "Magpie-Multilingual.EN-US.Jason.Angry",
            baseSpeed = 0.98f,
            basePitch = 0.88f,
            pauseMultiplier = 1.0f,
        )
        "jarvis" -> PersonaVoiceProfile(
            kokoroSpeakerId = 26,
            magpieVoice = "Magpie-Multilingual.EN-US.Leo.Calm",
            baseSpeed = 1.02f,
            basePitch = 0.96f,
            pauseMultiplier = 1.0f,
        )
        "friday" -> PersonaVoiceProfile(
            kokoroSpeakerId = 21,
            magpieVoice = "Magpie-Multilingual.EN-US.Aria",
            baseSpeed = 1.04f,
            basePitch = 1.02f,
            pauseMultiplier = 0.95f,
        )
        "edith" -> PersonaVoiceProfile(
            kokoroSpeakerId = 23,
            magpieVoice = "Magpie-Multilingual.EN-US.Sofia",
            baseSpeed = 1.02f,
            basePitch = 1.02f,
            pauseMultiplier = 0.95f,
        )
        "tony_stark" -> PersonaVoiceProfile(
            kokoroSpeakerId = 16,
            magpieVoice = "Magpie-Multilingual.EN-US.Ray",
            baseSpeed = 1.06f,
            basePitch = 0.98f,
            pauseMultiplier = 0.92f,
        )
        "deadpool" -> PersonaVoiceProfile(
            kokoroSpeakerId = 18,
            magpieVoice = "Magpie-Multilingual.EN-US.Jason.Happy",
            baseSpeed = 1.08f,
            basePitch = 1.04f,
            pauseMultiplier = 0.90f,
        )
        else -> PersonaVoiceProfile()
    }
}

data class VoicePreferences(
    val sttEngine: VoiceEngineType = VoiceEngineType.SERVER_NIM,
    val ttsEngine: VoiceEngineType = VoiceEngineType.SERVER_NIM,
    val language: VoiceLanguage = VoiceLanguage.EN_IN,
    val speechSpeed: Float = 1.02f,
    val autoSpeakReplies: Boolean = false,
    val preferOfflineSystemStt: Boolean = true,
    val selectedSystemVoiceName: String = "",
    val activeSttModelId: String = "zipformer_en_in_int8",
    val activeTtsModelId: String = "kokoro_multi_lang_int8",
    val personaVoiceOverrides: Map<String, PersonaVoiceProfile> = emptyMap(),
) {
    fun effectiveProfileFor(personalityId: String): PersonaVoiceProfile =
        personaVoiceOverrides[personalityId] ?: BuiltInPersonaVoices.forPersonality(personalityId)
}

object VoiceModelCatalog {
    val models: List<VoiceModelSpec> = listOf(
        VoiceModelSpec(
            id = "zipformer_en_in_int8",
            name = "Streaming Zipformer Indian-EN (int8)",
            kind = VoiceModelKind.STT,
            arch = VoiceModelArch.STREAMING_ZIPFORMER,
            languageLabel = "English (India)",
            version = "1.0",
            sizeMb = 68,
            ramMb = 220,
            license = "Apache-2.0",
            description = "Best lightweight offline streaming STT tuned for real-time word-by-word Indian English.",
            files = listOf(
                VoiceModelFileSpec(
                    relativePath = "encoder.int8.onnx",
                    url = "https://huggingface.co/Akshatkasera007/STT-streaming-zipformer-indian-en/resolve/main/encoder-epoch-10-avg-5-chunk-64-left-256.int8.onnx",
                    expectedBytes = 70_097_963L,
                ),
                VoiceModelFileSpec(
                    relativePath = "decoder.int8.onnx",
                    url = "https://huggingface.co/Akshatkasera007/STT-streaming-zipformer-indian-en/resolve/main/decoder-epoch-10-avg-5-chunk-64-left-256.int8.onnx",
                    expectedBytes = 540_688L,
                ),
                VoiceModelFileSpec(
                    relativePath = "joiner.int8.onnx",
                    url = "https://huggingface.co/Akshatkasera007/STT-streaming-zipformer-indian-en/resolve/main/joiner-epoch-10-avg-5-chunk-64-left-256.int8.onnx",
                    expectedBytes = 259_416L,
                ),
                VoiceModelFileSpec(
                    relativePath = "tokens.txt",
                    url = "https://huggingface.co/Akshatkasera007/STT-streaming-zipformer-indian-en/resolve/main/tokens.txt",
                    expectedBytes = 5_048L,
                ),
            ),
        ),
        VoiceModelSpec(
            id = "kokoro_multi_lang_int8",
            name = "Kokoro v1.0 Multi-Voice (int8)",
            kind = VoiceModelKind.TTS,
            arch = VoiceModelArch.KOKORO,
            languageLabel = "English + Multi (54 Voices)",
            version = "1.0",
            sizeMb = 126,
            ramMb = 240,
            license = "Apache-2.0",
            description = "Best offline neural TTS with 54 distinct voices mapped per personality.",
            archiveUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-int8-multi-lang-v1_0.tar.bz2",
        ),
    )

    fun byId(id: String): VoiceModelSpec? = models.firstOrNull { it.id == id }
}
