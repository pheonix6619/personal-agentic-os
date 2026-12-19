package com.agenticos.app.data.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import com.agenticos.app.domain.model.SttSessionState
import com.agenticos.app.domain.model.TtsPlaybackState
import com.agenticos.app.domain.model.VoiceEngineType
import com.agenticos.app.domain.model.VoiceLanguage
import com.agenticos.app.domain.model.VoiceModelArch
import com.agenticos.app.domain.model.VoiceModelCatalog
import com.agenticos.app.domain.model.VoicePreferences
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class VoiceRuntimeStatus(
    val sttState: SttSessionState = SttSessionState.IDLE,
    val ttsState: TtsPlaybackState = TtsPlaybackState.IDLE,
    val partialTranscript: String = "",
    val finalTranscript: String = "",
    val speakingMessageId: String? = null,
    val amplitudeLevel: Float = 0f,
    val errorMessage: String? = null,
    val availableSystemVoices: List<String> = emptyList(),
)

@Singleton
class OnDeviceVoiceCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modelManager: VoiceModelManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _status = MutableStateFlow(VoiceRuntimeStatus())
    val status: StateFlow<VoiceRuntimeStatus> = _status.asStateFlow()

    private var systemRecognizer: SpeechRecognizer? = null
    private var systemTts: TextToSpeech? = null
    private var systemTtsReady = false

    private var sherpaOnlineRecognizer: OnlineRecognizer? = null
    private var sherpaOfflineRecognizer: OfflineRecognizer? = null
    private var sherpaLoadedSttId: String? = null
    private var sherpaVad: Vad? = null

    private var sherpaTts: OfflineTts? = null
    private var sherpaLoadedTtsId: String? = null

    private var recordingJob: Job? = null
    private var ttsJob: Job? = null
    private var idleUnloadJob: Job? = null
    @Volatile
    private var activeAudioTrack: AudioTrack? = null
    private val audioBufferChunks = mutableListOf<FloatArray>()

    fun hasRecordPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun startListening(prefs: VoicePreferences, onFinalText: (String) -> Unit) {
        if (!hasRecordPermission()) {
            _status.update { it.copy(sttState = SttSessionState.ERROR, errorMessage = "Microphone permission required.") }
            return
        }
        stopSpeaking()
        idleUnloadJob?.cancel()

        val useSherpa = prefs.sttEngine == VoiceEngineType.SHERPA_ONNX &&
            modelManager.isInstalled(prefs.activeSttModelId)
        if (prefs.sttEngine == VoiceEngineType.SHERPA_ONNX && !useSherpa) {
            _status.update {
                it.copy(
                    sttState = SttSessionState.ERROR,
                    errorMessage = "Selected offline STT model is not downloaded yet. Download it in Settings -> Voice & Speech or switch to System On-Device.",
                )
            }
            return
        }

        _status.update {
            it.copy(
                sttState = SttSessionState.LISTENING,
                partialTranscript = "",
                finalTranscript = "",
                amplitudeLevel = 0f,
                errorMessage = null,
            )
        }
        if (useSherpa) {
            startSherpaListening(prefs, onFinalText)
        } else {
            startSystemListening(prefs, onFinalText)
        }
    }

    fun stopListening(onFinalText: (String) -> Unit) {
        val currentStt = _status.value.sttState
        if (currentStt != SttSessionState.LISTENING) return
        if (recordingJob?.isActive == true) {
            recordingJob?.cancel()
            finalizeSherpaOfflineIfBuffered(onFinalText)
        } else {
            scope.launch(Dispatchers.Main) {
                runCatching { systemRecognizer?.stopListening() }
            }
        }
        scheduleIdleRelease()
    }

    fun cancelListening() {
        recordingJob?.cancel()
        recordingJob = null
        audioBufferChunks.clear()
        scope.launch(Dispatchers.Main) {
            runCatching {
                systemRecognizer?.cancel()
                systemRecognizer?.destroy()
                systemRecognizer = null
            }
        }
        _status.update {
            it.copy(
                sttState = SttSessionState.IDLE,
                partialTranscript = "",
                amplitudeLevel = 0f,
            )
        }
        scheduleIdleRelease()
    }

    fun speak(messageId: String, rawText: String, prefs: VoicePreferences) {
        val cleanText = sanitizeSpeechText(rawText)
        if (cleanText.isBlank()) return
        stopSpeaking()
        idleUnloadJob?.cancel()

        // Telugu TTS uses System Android TextToSpeech cleanly; English can use Sherpa Piper when downloaded.
        val useSherpa = prefs.ttsEngine == VoiceEngineType.SHERPA_ONNX &&
            prefs.language != VoiceLanguage.TE_IN &&
            !containsTeluguScript(cleanText) &&
            modelManager.isInstalled(prefs.activeTtsModelId)

        if (prefs.ttsEngine == VoiceEngineType.SHERPA_ONNX &&
            prefs.language != VoiceLanguage.TE_IN &&
            !containsTeluguScript(cleanText) &&
            !modelManager.isInstalled(prefs.activeTtsModelId)
        ) {
            // Fall back cleanly to System TTS if Piper bundle is not downloaded yet
            speakWithSystemTts(messageId, cleanText, prefs)
            return
        }

        if (useSherpa) {
            speakWithSherpaTts(messageId, cleanText, prefs)
        } else {
            speakWithSystemTts(messageId, cleanText, prefs)
        }
    }

    fun stopSpeaking() {
        ttsJob?.cancel()
        ttsJob = null
        runCatching {
            activeAudioTrack?.pause()
            activeAudioTrack?.flush()
            activeAudioTrack?.release()
        }
        activeAudioTrack = null
        runCatching { systemTts?.stop() }
        _status.update { it.copy(ttsState = TtsPlaybackState.IDLE, speakingMessageId = null) }
        scheduleIdleRelease()
    }

    fun refreshSystemVoices() {
        ensureSystemTts { tts ->
            val names = runCatching {
                tts.voices?.map { it.name }?.sorted()?.take(30) ?: emptyList()
            }.getOrDefault(emptyList())
            _status.update { it.copy(availableSystemVoices = names) }
        }
    }

    fun releaseNativeModelsNow() {
        runCatching { sherpaOnlineRecognizer?.release() }
        runCatching { sherpaOfflineRecognizer?.release() }
        runCatching { sherpaVad?.release() }
        runCatching { sherpaTts?.release() }
        sherpaOnlineRecognizer = null
        sherpaOfflineRecognizer = null
        sherpaVad = null
        sherpaTts = null
        sherpaLoadedSttId = null
        sherpaLoadedTtsId = null
    }

    private fun releaseNativeSttOnly() {
        runCatching { sherpaOnlineRecognizer?.release() }
        runCatching { sherpaOfflineRecognizer?.release() }
        runCatching { sherpaVad?.release() }
        sherpaOnlineRecognizer = null
        sherpaOfflineRecognizer = null
        sherpaVad = null
        sherpaLoadedSttId = null
    }

    private fun releaseNativeTtsOnly() {
        runCatching { sherpaTts?.release() }
        sherpaTts = null
        sherpaLoadedTtsId = null
    }

    private fun scheduleIdleRelease() {
        idleUnloadJob?.cancel()
        idleUnloadJob = scope.launch {
            delay(60_000L)
            if (_status.value.sttState == SttSessionState.IDLE && _status.value.ttsState == TtsPlaybackState.IDLE) {
                releaseNativeModelsNow()
            }
        }
    }

    private fun startSystemListening(prefs: VoicePreferences, onFinalText: (String) -> Unit) {
        scope.launch(Dispatchers.Main) {
            runCatching { systemRecognizer?.destroy() }
            val recognizer = if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else {
                SpeechRecognizer.createSpeechRecognizer(context)
            }
            systemRecognizer = recognizer
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                if (prefs.language != VoiceLanguage.AUTO) {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs.language.tag)
                }
            }
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) {
                    val norm = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    _status.update { it.copy(amplitudeLevel = norm) }
                }
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    _status.update { it.copy(sttState = SttSessionState.PROCESSING, amplitudeLevel = 0f) }
                }
                override fun onError(error: Int) {
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Audio capture error."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission denied."
                        SpeechRecognizer.ERROR_NO_MATCH -> "No speech detected."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "Offline speech pack unavailable on device; download a Sherpa-ONNX model in Settings."
                        else -> "Speech recognition failed (code $error)."
                    }
                    _status.update { it.copy(sttState = SttSessionState.ERROR, amplitudeLevel = 0f, errorMessage = msg) }
                }
                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                    _status.update {
                        it.copy(
                            sttState = SttSessionState.IDLE,
                            partialTranscript = "",
                            finalTranscript = text,
                            amplitudeLevel = 0f,
                        )
                    }
                    if (text.isNotBlank()) onFinalText(text)
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                    if (text.isNotBlank()) {
                        _status.update { it.copy(partialTranscript = text) }
                    }
                }
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            recognizer.startListening(intent)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startSherpaListening(prefs: VoicePreferences, onFinalText: (String) -> Unit) {
        recordingJob?.cancel()
        audioBufferChunks.clear()
        recordingJob = scope.launch(Dispatchers.IO) {
            // Mutual exclusion: never hold TTS and STT ONNX models in RAM simultaneously
            releaseNativeTtsOnly()
            val spec = VoiceModelCatalog.byId(prefs.activeSttModelId)
            if (spec == null) {
                _status.update { it.copy(sttState = SttSessionState.ERROR, errorMessage = "Unknown STT model.") }
                return@launch
            }
            try {
                ensureSherpaSttLoaded(spec.id, spec.arch, prefs.language)
            } catch (err: Exception) {
                _status.update {
                    it.copy(sttState = SttSessionState.ERROR, errorMessage = "Failed to load local STT model: ${err.message}")
                }
                return@launch
            }

            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(3200)
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2,
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                _status.update { it.copy(sttState = SttSessionState.ERROR, errorMessage = "Microphone initialization failed.") }
                return@launch
            }

            val shortBuf = ShortArray(1024)
            val onlineRec = sherpaOnlineRecognizer
            val onlineStream = onlineRec?.createStream("")
            try {
                recorder.startRecording()
                while (isActive && _status.value.sttState == SttSessionState.LISTENING) {
                    val readCount = recorder.read(shortBuf, 0, shortBuf.size)
                    if (readCount <= 0) continue
                    val floats = FloatArray(readCount)
                    var peak = 0f
                    for (i in 0 until readCount) {
                        val f = shortBuf[i] / 32768.0f
                        floats[i] = f
                        val absF = kotlin.math.abs(f)
                        if (absF > peak) peak = absF
                    }
                    _status.update { it.copy(amplitudeLevel = (peak * 2.5f).coerceIn(0f, 1f)) }

                    if (onlineRec != null && onlineStream != null) {
                        onlineStream.acceptWaveform(floats, sampleRate)
                        while (onlineRec.isReady(onlineStream)) {
                            onlineRec.decode(onlineStream)
                        }
                        val partial = onlineRec.getResult(onlineStream).text.trim()
                        if (partial.isNotBlank()) {
                            _status.update { it.copy(partialTranscript = partial) }
                        }
                    } else {
                        synchronized(audioBufferChunks) {
                            // Cap buffer to ~45 seconds in memory to bound RAM
                            if (audioBufferChunks.size < 720) {
                                audioBufferChunks.add(floats)
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                runCatching {
                    recorder.stop()
                    recorder.release()
                }
                if (onlineRec != null && onlineStream != null) {
                    onlineStream.inputFinished()
                    while (onlineRec.isReady(onlineStream)) {
                        onlineRec.decode(onlineStream)
                    }
                    val finalTxt = onlineRec.getResult(onlineStream).text.trim()
                    onlineStream.release()
                    _status.update {
                        it.copy(
                            sttState = SttSessionState.IDLE,
                            partialTranscript = "",
                            finalTranscript = finalTxt,
                            amplitudeLevel = 0f,
                        )
                    }
                    if (finalTxt.isNotBlank()) {
                        withContext(Dispatchers.Main) { onFinalText(finalTxt) }
                    }
                }
            }
        }
    }

    private fun finalizeSherpaOfflineIfBuffered(onFinalText: (String) -> Unit) {
        val offlineRec = sherpaOfflineRecognizer ?: return
        val chunks = synchronized(audioBufferChunks) {
            val copy = audioBufferChunks.toList()
            audioBufferChunks.clear()
            copy
        }
        if (chunks.isEmpty()) {
            _status.update { it.copy(sttState = SttSessionState.IDLE, amplitudeLevel = 0f) }
            return
        }
        _status.update { it.copy(sttState = SttSessionState.PROCESSING, amplitudeLevel = 0f) }
        scope.launch(Dispatchers.IO) {
            val totalLen = chunks.sumOf { it.size }
            val merged = FloatArray(totalLen)
            var offset = 0
            for (c in chunks) {
                System.arraycopy(c, 0, merged, offset, c.size)
                offset += c.size
            }
            val stream = offlineRec.createStream()
            try {
                stream.acceptWaveform(merged, 16000)
                offlineRec.decode(stream)
                val text = offlineRec.getResult(stream).text.trim()
                _status.update {
                    it.copy(
                        sttState = SttSessionState.IDLE,
                        partialTranscript = "",
                        finalTranscript = text,
                    )
                }
                if (text.isNotBlank()) {
                    withContext(Dispatchers.Main) { onFinalText(text) }
                }
            } finally {
                stream.release()
                scheduleIdleRelease()
            }
        }
    }

    private fun ensureSherpaSttLoaded(modelId: String, arch: VoiceModelArch, language: VoiceLanguage) {
        if (sherpaLoadedSttId == modelId && (sherpaOnlineRecognizer != null || sherpaOfflineRecognizer != null)) {
            return
        }
        releaseNativeSttOnly()
        val dir = modelManager.modelDir(modelId)
        val tokensPath = findFile(dir, "tokens.txt")?.absolutePath
            ?: throw IllegalStateException("Missing tokens.txt in $modelId")

        if (modelManager.isInstalled("silero_vad_int8")) {
            val vadFile = findFile(modelManager.modelDir("silero_vad_int8"), ".onnx")
            if (vadFile != null) {
                sherpaVad = Vad(
                    null,
                    VadModelConfig(
                        sileroVadModelConfig = SileroVadModelConfig(model = vadFile.absolutePath),
                        sampleRate = 16000,
                        numThreads = 1,
                        provider = "cpu",
                    ),
                )
            }
        }

        when (arch) {
            VoiceModelArch.STREAMING_ZIPFORMER -> {
                val enc = findFile(dir, "encoder", ".onnx")?.absolutePath ?: error("Missing encoder")
                val dec = findFile(dir, "decoder", ".onnx")?.absolutePath ?: error("Missing decoder")
                val joiner = findFile(dir, "joiner", ".onnx")?.absolutePath ?: error("Missing joiner")
                val cfg = OnlineRecognizerConfig(
                    modelConfig = OnlineModelConfig(
                        transducer = OnlineTransducerModelConfig(encoder = enc, decoder = dec, joiner = joiner),
                        tokens = tokensPath,
                        numThreads = 2,
                        provider = "cpu",
                        debug = false,
                    ),
                    enableEndpoint = true,
                    decodingMethod = "greedy_search",
                )
                sherpaOnlineRecognizer = OnlineRecognizer(null, cfg)
            }
            VoiceModelArch.MOONSHINE_TINY -> {
                val pre = findFile(dir, "preprocess", ".onnx")?.absolutePath ?: error("Missing preprocess")
                val enc = findFile(dir, "encode", ".onnx")?.absolutePath ?: error("Missing encode")
                val uncached = findFile(dir, "uncached_decode", ".onnx")?.absolutePath ?: error("Missing uncached_decode")
                val cached = findFile(dir, "cached_decode", ".onnx")?.absolutePath ?: error("Missing cached_decode")
                val cfg = OfflineRecognizerConfig(
                    modelConfig = OfflineModelConfig(
                        moonshine = OfflineMoonshineModelConfig(
                            preprocessor = pre,
                            encoder = enc,
                            uncachedDecoder = uncached,
                            cachedDecoder = cached,
                        ),
                        tokens = tokensPath,
                        numThreads = 2,
                        provider = "cpu",
                        debug = false,
                    ),
                )
                sherpaOfflineRecognizer = OfflineRecognizer(null, cfg)
            }
            VoiceModelArch.WHISPER_TINY -> {
                val enc = findFile(dir, "encoder", ".onnx")?.absolutePath ?: error("Missing whisper encoder")
                val dec = findFile(dir, "decoder", ".onnx")?.absolutePath ?: error("Missing whisper decoder")
                val langHint = when (language) {
                    VoiceLanguage.TE_IN -> "te"
                    VoiceLanguage.EN_IN, VoiceLanguage.EN_US -> "en"
                    VoiceLanguage.AUTO -> ""
                }
                val cfg = OfflineRecognizerConfig(
                    modelConfig = OfflineModelConfig(
                        whisper = OfflineWhisperModelConfig(
                            encoder = enc,
                            decoder = dec,
                            language = langHint,
                            task = "transcribe",
                        ),
                        tokens = tokensPath,
                        numThreads = 2,
                        provider = "cpu",
                        debug = false,
                    ),
                )
                sherpaOfflineRecognizer = OfflineRecognizer(null, cfg)
            }
            else -> error("Unsupported STT model architecture: $arch")
        }
        sherpaLoadedSttId = modelId
    }

    private fun speakWithSystemTts(messageId: String, text: String, prefs: VoicePreferences) {
        _status.update { it.copy(ttsState = TtsPlaybackState.SPEAKING, speakingMessageId = messageId, errorMessage = null) }
        ensureSystemTts { tts ->
            val locale = when {
                containsTeluguScript(text) || prefs.language == VoiceLanguage.TE_IN -> Locale("te", "IN")
                prefs.language == VoiceLanguage.EN_US -> Locale.US
                else -> Locale("en", "IN")
            }
            tts.language = locale
            tts.setSpeechRate(prefs.speechSpeed.coerceIn(0.6f, 1.8f))
            if (prefs.selectedSystemVoiceName.isNotBlank()) {
                tts.voices?.firstOrNull { it.name == prefs.selectedSystemVoiceName }?.let { tts.voice = it }
            }
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) {
                    _status.update { it.copy(ttsState = TtsPlaybackState.IDLE, speakingMessageId = null) }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    _status.update { it.copy(ttsState = TtsPlaybackState.ERROR, speakingMessageId = null, errorMessage = "TTS playback error.") }
                }
            })
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, messageId)
        }
    }

    private fun speakWithSherpaTts(messageId: String, text: String, prefs: VoicePreferences) {
        ttsJob = scope.launch(Dispatchers.IO) {
            // Mutual exclusion: never hold STT and TTS ONNX models in RAM simultaneously
            releaseNativeSttOnly()
            _status.update { it.copy(ttsState = TtsPlaybackState.SPEAKING, speakingMessageId = messageId, errorMessage = null) }
            try {
                ensureSherpaTtsLoaded(prefs.activeTtsModelId)
                val tts = sherpaTts ?: error("Sherpa TTS unavailable")
                val sampleRate = tts.sampleRate()
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(4096)
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                activeAudioTrack = track
                track.play()

                val speed = prefs.speechSpeed.coerceIn(0.6f, 1.8f)
                tts.generateWithCallback(text, 0, speed) { samples ->
                    if (!isActive || _status.value.ttsState != TtsPlaybackState.SPEAKING) {
                        0
                    } else {
                        val pcm = ShortArray(samples.size) { idx ->
                            (samples[idx].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                        }
                        track.write(pcm, 0, pcm.size)
                        1
                    }
                }
                track.stop()
                track.release()
                activeAudioTrack = null
                _status.update { it.copy(ttsState = TtsPlaybackState.IDLE, speakingMessageId = null) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                _status.update {
                    it.copy(
                        ttsState = TtsPlaybackState.ERROR,
                        speakingMessageId = null,
                        errorMessage = "Local TTS error: ${err.message}",
                    )
                }
            } finally {
                scheduleIdleRelease()
            }
        }
    }

    private fun ensureSherpaTtsLoaded(modelId: String) {
        if (sherpaLoadedTtsId == modelId && sherpaTts != null) return
        releaseNativeTtsOnly()
        val dir = modelManager.modelDir(modelId)
        val onnx = findFile(dir, ".onnx")?.absolutePath ?: error("Missing TTS .onnx in $modelId")
        val tokens = findFile(dir, "tokens.txt")?.absolutePath ?: error("Missing tokens.txt in $modelId")
        val espeakDir = dir.walkTopDown().firstOrNull { it.isDirectory && it.name == "espeak-ng-data" }?.absolutePath.orEmpty()
        val cfg = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = onnx,
                    tokens = tokens,
                    dataDir = espeakDir,
                ),
                numThreads = 2,
                debug = false,
                provider = "cpu",
            ),
        )
        sherpaTts = OfflineTts(null, cfg)
        sherpaLoadedTtsId = modelId
    }

    private fun ensureSystemTts(onReady: (TextToSpeech) -> Unit) {
        val existing = systemTts
        if (existing != null && systemTtsReady) {
            onReady(existing)
            return
        }
        scope.launch(Dispatchers.Main) {
            var instance: TextToSpeech? = null
            instance = TextToSpeech(context) { initStatus ->
                if (initStatus == TextToSpeech.SUCCESS) {
                    systemTtsReady = true
                    instance?.let(onReady)
                } else {
                    _status.update {
                        it.copy(
                            ttsState = TtsPlaybackState.ERROR,
                            speakingMessageId = null,
                            errorMessage = "System TTS engine initialization failed.",
                        )
                    }
                }
            }
            systemTts = instance
        }
    }

    private fun findFile(root: File, prefixOrPart: String, suffix: String = ""): File? =
        root.walkTopDown().firstOrNull { file ->
            file.isFile &&
                file.name.contains(prefixOrPart, ignoreCase = true) &&
                (suffix.isEmpty() || file.name.endsWith(suffix, ignoreCase = true))
        }

    companion object {
        fun sanitizeSpeechText(raw: String): String = raw
            .replace(Regex("```[\\s\\S]*?```"), " code block ")
            .replace(Regex("[#*_`>]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        fun containsTeluguScript(text: String): Boolean =
            text.any { it.code in 0x0C00..0x0C7F }
    }
}
