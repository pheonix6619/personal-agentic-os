package com.agenticos.app.domain.model

enum class VoiceEngineType(val label: String) {
    SYSTEM_ON_DEVICE("System On-Device"),
    SHERPA_ONNX("Sherpa-ONNX Local"),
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
    VITS_PIPER,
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

data class VoicePreferences(
    val sttEngine: VoiceEngineType = VoiceEngineType.SYSTEM_ON_DEVICE,
    val ttsEngine: VoiceEngineType = VoiceEngineType.SYSTEM_ON_DEVICE,
    val language: VoiceLanguage = VoiceLanguage.EN_IN,
    val speechSpeed: Float = 1.0f,
    val autoSpeakReplies: Boolean = false,
    val selectedSystemVoiceName: String = "",
    val activeSttModelId: String = "zipformer_en_in_int8",
    val activeTtsModelId: String = "piper_en_us_lessac_int8",
)

object VoiceModelCatalog {
    val models: List<VoiceModelSpec> = listOf(
        VoiceModelSpec(
            id = "silero_vad_int8",
            name = "Silero VAD (int8)",
            kind = VoiceModelKind.VAD,
            arch = VoiceModelArch.SILERO_VAD,
            languageLabel = "Universal",
            version = "v4",
            sizeMb = 1,
            ramMb = 8,
            license = "MIT",
            description = "Ultra-light voice activity detector (~213 KB) used to gate silence before STT.",
            files = listOf(
                VoiceModelFileSpec(
                    relativePath = "silero_vad.int8.onnx",
                    url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.int8.onnx",
                    expectedBytes = 212_860L,
                ),
            ),
        ),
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
            description = "Real-time streaming transducer fine-tuned for Indian-accented English.",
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
            id = "moonshine_tiny_en_int8",
            name = "Moonshine Tiny EN (quantized)",
            kind = VoiceModelKind.STT,
            arch = VoiceModelArch.MOONSHINE_TINY,
            languageLabel = "English",
            version = "2026-02-27",
            sizeMb = 29,
            ramMb = 180,
            license = "MIT",
            description = "Smallest practical English ASR bundle (~28.5 MB) optimized for mobile CPUs.",
            archiveUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-moonshine-tiny-en-quantized-2026-02-27.tar.bz2",
        ),
        VoiceModelSpec(
            id = "whisper_tiny_int8",
            name = "Whisper Tiny Multilingual (int8)",
            kind = VoiceModelKind.STT,
            arch = VoiceModelArch.WHISPER_TINY,
            languageLabel = "Multilingual (incl. Telugu)",
            version = "1.0",
            sizeMb = 111,
            ramMb = 280,
            license = "MIT",
            description = "Compact multilingual Whisper bundle supporting English, Telugu, and 90+ languages.",
            archiveUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-tiny.tar.bz2",
        ),
        VoiceModelSpec(
            id = "piper_en_us_lessac_int8",
            name = "Piper VITS English (int8)",
            kind = VoiceModelKind.TTS,
            arch = VoiceModelArch.VITS_PIPER,
            languageLabel = "English",
            version = "1.0",
            sizeMb = 20,
            ramMb = 80,
            license = "MIT",
            description = "Fast offline neural TTS (~20 MB) with embedded espeak-ng-data and streaming PCM playback.",
            archiveUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-lessac-medium-int8.tar.bz2",
        ),
    )

    fun byId(id: String): VoiceModelSpec? = models.firstOrNull { it.id == id }
}
