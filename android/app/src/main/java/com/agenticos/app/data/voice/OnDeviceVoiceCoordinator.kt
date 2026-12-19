package com.agenticos.app.data.voice

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import com.agenticos.app.domain.model.PersonaVoiceProfile
import com.agenticos.app.domain.model.SttSessionState
import com.agenticos.app.domain.model.TtsPlaybackState
import com.agenticos.app.domain.model.VoiceEngineType
import com.agenticos.app.domain.model.VoiceLanguage
import com.agenticos.app.domain.model.VoiceModelArch
import com.agenticos.app.domain.model.VoiceModelCatalog
import com.agenticos.app.domain.model.VoicePreferences
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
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
    @Volatile
    private var systemRecognizerReady = false
    private var systemTts: TextToSpeech? = null
    private var systemTtsReady = false

    private val nativeModelLock = Any()
    private var sherpaOnlineRecognizer: OnlineRecognizer? = null
    private var sherpaOfflineRecognizer: OfflineRecognizer? = null
    private var sherpaLoadedSttId: String? = null
    private var sherpaVad: Vad? = null

    private var sherpaTts: OfflineTts? = null
    private var sherpaLoadedTtsId: String? = null
    private var sherpaLoadedTtsArch: VoiceModelArch? = null

    private var recordingJob: Job? = null
    private var ttsJob: Job? = null
    private var idleUnloadJob: Job? = null
    @Volatile
    private var activeAudioTrack: AudioTrack? = null
    private val vadSpeechSegments = mutableListOf<FloatArray>()
    private val rawFallbackChunks = mutableListOf<FloatArray>()

    fun onTrimMemory(level: Int) {
        @Suppress("DEPRECATION")
        val shouldTrim = level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        if (shouldTrim && _status.value.sttState == SttSessionState.IDLE && _status.value.ttsState == TtsPlaybackState.IDLE) {
            releaseNativeModelsNow()
        }
    }

    private fun hasMemoryHeadroomForModel(requiredRamMb: Int): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return true
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        if (info.lowMemory) return false
        val availMb = info.availMem / (1024L * 1024L)
        return availMb >= (requiredRamMb.toLong() + 96L)
    }

    fun hasRecordPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun startListening(prefs: VoicePreferences, extraHotwords: List<String> = emptyList(), onFinalText: (String) -> Unit) {
        if (!hasRecordPermission()) {
            _status.update { it.copy(sttState = SttSessionState.ERROR, errorMessage = "Microphone permission required.") }
            return
        }
        stopSpeaking()
        idleUnloadJob?.cancel()

        val sherpaStreamingId = findInstalledStreamingSttId(prefs.activeSttModelId)
        val sherpaSelectedInstalled = modelManager.isInstalled(prefs.activeSttModelId)
        val useSherpa = (prefs.sttEngine == VoiceEngineType.SHERPA_ONNX && sherpaSelectedInstalled) ||
            (prefs.sttEngine == VoiceEngineType.SYSTEM_ON_DEVICE && !SpeechRecognizer.isRecognitionAvailable(context) && sherpaStreamingId != null)
        if (prefs.sttEngine == VoiceEngineType.SHERPA_ONNX && !sherpaSelectedInstalled) {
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
            val targetId = if (prefs.sttEngine == VoiceEngineType.SHERPA_ONNX) prefs.activeSttModelId else (sherpaStreamingId ?: prefs.activeSttModelId)
            startSherpaListening(prefs.copy(activeSttModelId = targetId), extraHotwords, onFinalText)
        } else {
            startSystemListening(prefs, extraHotwords, allowRetry = true, flipRecognizerMode = false, onFinalText = onFinalText)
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
                if (systemRecognizerReady) {
                    runCatching { systemRecognizer?.stopListening() }
                } else {
                    cancelListening()
                }
            }
        }
        scheduleIdleRelease()
    }

    fun cancelListening() {
        recordingJob?.cancel()
        recordingJob = null
        synchronized(vadSpeechSegments) { vadSpeechSegments.clear() }
        synchronized(rawFallbackChunks) { rawFallbackChunks.clear() }
        sherpaVad?.reset()
        scope.launch(Dispatchers.Main) {
            systemRecognizerReady = false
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

    fun speak(messageId: String, rawText: String, prefs: VoicePreferences, personalityId: String = "jarvis") {
        val profile = prefs.effectiveProfileFor(personalityId)
        val segments = SpeechScriptParser.parse(rawText, profile)
        if (segments.isEmpty()) return
        stopSpeaking()
        idleUnloadJob?.cancel()

        val hasTelugu = prefs.language == VoiceLanguage.TE_IN || segments.any { containsTeluguScript(it.text) }
        val installedTtsSpec = findInstalledTtsSpec(prefs.activeTtsModelId)
        val useSherpa = prefs.ttsEngine == VoiceEngineType.SHERPA_ONNX &&
            !hasTelugu &&
            installedTtsSpec != null &&
            hasMemoryHeadroomForModel(installedTtsSpec.ramMb)

        if (useSherpa) {
            speakWithSherpaTts(
                messageId,
                segments,
                prefs.copy(activeTtsModelId = installedTtsSpec!!.id),
                profile,
                installedTtsSpec.arch,
            )
        } else {
            speakWithSystemTts(messageId, segments, prefs, profile)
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
        ensureSystemTts(onError = {}) { tts ->
            val names = runCatching {
                tts.voices?.map { it.name }?.sorted()?.take(40) ?: emptyList()
            }.getOrDefault(emptyList())
            _status.update { it.copy(availableSystemVoices = names) }
        }
    }

    fun releaseNativeModelsNow() {
        synchronized(nativeModelLock) {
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
            sherpaLoadedTtsArch = null
        }
    }

    private fun findInstalledStreamingSttId(preferredId: String): String? {
        val preferred = VoiceModelCatalog.byId(preferredId)
        if (preferred?.arch == VoiceModelArch.STREAMING_ZIPFORMER && modelManager.isInstalled(preferred.id)) {
            return preferred.id
        }
        return VoiceModelCatalog.models.firstOrNull {
            it.arch == VoiceModelArch.STREAMING_ZIPFORMER && modelManager.isInstalled(it.id)
        }?.id
    }

    private fun releaseNativeSttOnly() {
        synchronized(nativeModelLock) {
            runCatching { sherpaOnlineRecognizer?.release() }
            runCatching { sherpaOfflineRecognizer?.release() }
            runCatching { sherpaVad?.release() }
            sherpaOnlineRecognizer = null
            sherpaOfflineRecognizer = null
            sherpaVad = null
            sherpaLoadedSttId = null
        }
    }

    private fun releaseNativeTtsOnly() {
        synchronized(nativeModelLock) {
            runCatching { sherpaTts?.release() }
            sherpaTts = null
            sherpaLoadedTtsId = null
            sherpaLoadedTtsArch = null
        }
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

    private fun startSystemListening(
        prefs: VoicePreferences,
        extraHotwords: List<String>,
        allowRetry: Boolean,
        flipRecognizerMode: Boolean,
        onFinalText: (String) -> Unit,
    ) {
        scope.launch(Dispatchers.Main) {
            systemRecognizerReady = false
            runCatching {
                systemRecognizer?.destroy()
                systemRecognizer = null
            }
            if (_status.value.sttState != SttSessionState.LISTENING) return@launch

            val wantOfflineApi = if (flipRecognizerMode) !prefs.preferOfflineSystemStt else prefs.preferOfflineSystemStt
            val useOfflineApi = wantOfflineApi &&
                Build.VERSION.SDK_INT >= 31 &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

            val recognizer = runCatching {
                if (useOfflineApi) {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                } else {
                    SpeechRecognizer.createSpeechRecognizer(context)
                }
            }.getOrNull()

            if (recognizer == null) {
                val streamingId = findInstalledStreamingSttId(prefs.activeSttModelId)
                if (streamingId != null) {
                    startSherpaListening(prefs.copy(activeSttModelId = streamingId), extraHotwords, onFinalText)
                } else {
                    _status.update {
                        it.copy(
                            sttState = SttSessionState.ERROR,
                            amplitudeLevel = 0f,
                            errorMessage = "System speech service unavailable. Download Streaming Zipformer Indian-EN in Settings -> Voice & Speech.",
                        )
                    }
                }
                return@launch
            }
            systemRecognizer = recognizer

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 4500L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 6000L)
                if (wantOfflineApi) {
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                }
                if (prefs.language != VoiceLanguage.AUTO) {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs.language.tag)
                }
            }
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    systemRecognizerReady = true
                }
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) {
                    val norm = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    _status.update { it.copy(amplitudeLevel = norm) }
                }
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    systemRecognizerReady = false
                    _status.update { it.copy(sttState = SttSessionState.PROCESSING, amplitudeLevel = 0f) }
                }
                override fun onError(error: Int) {
                    systemRecognizerReady = false
                    runCatching { recognizer.destroy() }
                    if (systemRecognizer === recognizer) systemRecognizer = null

                    if (allowRetry && (error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY)) {
                        startSystemListening(prefs, extraHotwords, allowRetry = false, flipRecognizerMode = true, onFinalText = onFinalText)
                        return
                    }
                    if ((error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_NETWORK)) {
                        val streamingId = findInstalledStreamingSttId(prefs.activeSttModelId)
                        if (streamingId != null) {
                            _status.update { it.copy(sttState = SttSessionState.LISTENING, partialTranscript = "", errorMessage = null) }
                            startSherpaListening(prefs.copy(activeSttModelId = streamingId), extraHotwords, onFinalText)
                            return
                        }
                    }
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Audio capture error."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission denied."
                        SpeechRecognizer.ERROR_NO_MATCH -> "No speech detected."
                        SpeechRecognizer.ERROR_CLIENT ->
                            "Android mic client rejected request (code 5). Ensure Google Speech Services is enabled or download Streaming Zipformer EN in Settings."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer busy; tap Mic again."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "Network speech recognizer unavailable; enable Offline mode or download a Sherpa-ONNX model in Settings."
                        else -> "Speech recognition failed (code $error)."
                    }
                    _status.update { it.copy(sttState = SttSessionState.ERROR, amplitudeLevel = 0f, errorMessage = msg) }
                }
                override fun onResults(results: Bundle?) {
                    systemRecognizerReady = false
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                    runCatching { recognizer.destroy() }
                    if (systemRecognizer === recognizer) systemRecognizer = null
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
            runCatching { recognizer.startListening(intent) }.onFailure { err ->
                runCatching { recognizer.destroy() }
                if (systemRecognizer === recognizer) systemRecognizer = null
                _status.update {
                    it.copy(
                        sttState = SttSessionState.ERROR,
                        amplitudeLevel = 0f,
                        errorMessage = err.message ?: "Unable to start microphone.",
                    )
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startSherpaListening(
        prefs: VoicePreferences,
        extraHotwords: List<String>,
        onFinalText: (String) -> Unit,
    ) {
        recordingJob?.cancel()
        synchronized(vadSpeechSegments) { vadSpeechSegments.clear() }
        synchronized(rawFallbackChunks) { rawFallbackChunks.clear() }
        recordingJob = scope.launch(Dispatchers.IO) {
            releaseNativeTtsOnly()
            val spec = VoiceModelCatalog.byId(prefs.activeSttModelId)
            if (spec == null) {
                _status.update { it.copy(sttState = SttSessionState.ERROR, errorMessage = "Unknown STT model.") }
                return@launch
            }
            try {
                val specRam = spec.ramMb
                if (!hasMemoryHeadroomForModel(specRam)) {
                    releaseNativeModelsNow()
                    if (!hasMemoryHeadroomForModel(specRam)) {
                        error("Low device memory (< $specRam MB available). Free RAM or switch to System STT.")
                    }
                }
                ensureSherpaSttLoaded(spec.id, spec.arch, prefs.language, extraHotwords)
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

            val noiseSuppressor = runCatching {
                if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true } else null
            }.getOrNull()
            val agc = runCatching {
                if (AutomaticGainControl.isAvailable()) AutomaticGainControl.create(recorder.audioSessionId)?.apply { enabled = true } else null
            }.getOrNull()

            val shortBuf = ShortArray(512)
            val onlineRec = sherpaOnlineRecognizer
            val onlineStream = onlineRec?.createStream("")
            val vad = sherpaVad?.apply { reset() }
            var speechHangover = 0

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

                    if (vad != null && floats.size == 512) {
                        vad.acceptWaveform(floats)
                        while (!vad.empty()) {
                            val segSamples = vad.front().samples
                            vad.pop()
                            if (segSamples.isNotEmpty()) {
                                synchronized(vadSpeechSegments) {
                                    if (vadSpeechSegments.size < 96) {
                                        vadSpeechSegments.add(segSamples.copyOf())
                                    }
                                }
                            }
                        }
                        if (vad.isSpeechDetected()) {
                            speechHangover = 18
                        } else if (speechHangover > 0) {
                            speechHangover -= 1
                        }
                    }

                    if (onlineRec != null && onlineStream != null) {
                        onlineStream.acceptWaveform(floats, sampleRate)
                        while (onlineRec.isReady(onlineStream)) {
                            onlineRec.decode(onlineStream)
                        }
                        val partial = onlineRec.getResult(onlineStream).text.trim()
                        if (partial.isNotBlank()) {
                            _status.update { it.copy(partialTranscript = partial) }
                            if (onlineRec.isEndpoint(onlineStream)) {
                                break
                            }
                        }
                    } else if (vad == null || speechHangover > 0 || peak > 0.04f) {
                        synchronized(rawFallbackChunks) {
                            // Bound fallback audio buffer (~45s max)
                            if (rawFallbackChunks.size < 1400) {
                                rawFallbackChunks.add(floats)
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                runCatching { noiseSuppressor?.release() }
                runCatching { agc?.release() }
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
        sherpaVad?.let { vad ->
            runCatching {
                vad.flush()
                while (!vad.empty()) {
                    val seg = vad.front().samples
                    vad.pop()
                    if (seg.isNotEmpty()) {
                        synchronized(vadSpeechSegments) { vadSpeechSegments.add(seg.copyOf()) }
                    }
                }
            }
        }

        val vadSegments = synchronized(vadSpeechSegments) {
            val copy = vadSpeechSegments.toList()
            vadSpeechSegments.clear()
            copy
        }
        val rawFallback = synchronized(rawFallbackChunks) {
            val copy = rawFallbackChunks.toList()
            rawFallbackChunks.clear()
            copy
        }

        val segmentsToDecode: List<FloatArray> = when {
            vadSegments.isNotEmpty() -> vadSegments
            rawFallback.isNotEmpty() -> {
                val totalLen = rawFallback.sumOf { it.size }
                val merged = FloatArray(totalLen)
                var offset = 0
                for (c in rawFallback) {
                    System.arraycopy(c, 0, merged, offset, c.size)
                    offset += c.size
                }
                listOf(merged)
            }
            else -> emptyList()
        }

        if (segmentsToDecode.isEmpty()) {
            _status.update { it.copy(sttState = SttSessionState.IDLE, amplitudeLevel = 0f) }
            return
        }

        _status.update { it.copy(sttState = SttSessionState.PROCESSING, amplitudeLevel = 0f) }
        scope.launch(Dispatchers.IO) {
            val transcriptParts = mutableListOf<String>()
            try {
                for (audioSamples in segmentsToDecode) {
                    val stream = offlineRec.createStream()
                    try {
                        stream.acceptWaveform(audioSamples, 16000)
                        offlineRec.decode(stream)
                        val piece = offlineRec.getResult(stream).text.trim()
                        if (piece.isNotBlank()) transcriptParts += piece
                    } finally {
                        stream.release()
                    }
                }
                val finalTxt = transcriptParts.joinToString(" ").replace(Regex("\\s+"), " ").trim()
                _status.update {
                    it.copy(
                        sttState = SttSessionState.IDLE,
                        partialTranscript = "",
                        finalTranscript = finalTxt,
                    )
                }
                if (finalTxt.isNotBlank()) {
                    withContext(Dispatchers.Main) { onFinalText(finalTxt) }
                }
            } finally {
                scheduleIdleRelease()
            }
        }
    }

    private fun ensureSherpaSttLoaded(
        modelId: String,
        arch: VoiceModelArch,
        language: VoiceLanguage,
        extraHotwords: List<String>,
    ) {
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
                        sileroVadModelConfig = SileroVadModelConfig(
                            model = vadFile.absolutePath,
                            threshold = 0.45f,
                            minSilenceDuration = 0.25f,
                            minSpeechDuration = 0.12f,
                            windowSize = 512,
                            maxSpeechDuration = 20.0f,
                        ),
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
                val onlineModelCfg = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(encoder = enc, decoder = dec, joiner = joiner),
                    tokens = tokensPath,
                    numThreads = 2,
                    provider = "cpu",
                    debug = false,
                )
                val endpointCfg = EndpointConfig(
                    rule1 = EndpointRule(false, 6.0f, 0.0f),
                    rule2 = EndpointRule(true, 3.8f, 0.0f),
                    rule3 = EndpointRule(false, 0.0f, 45.0f),
                )
                val hotwordsPath = prepareBpeHotwordsFile(File(tokensPath), extraHotwords)
                sherpaOnlineRecognizer = if (hotwordsPath != null) {
                    runCatching {
                        OnlineRecognizer(
                            null,
                            OnlineRecognizerConfig(
                                modelConfig = onlineModelCfg,
                                endpointConfig = endpointCfg,
                                enableEndpoint = true,
                                decodingMethod = "modified_beam_search",
                                maxActivePaths = 4,
                                hotwordsFile = hotwordsPath,
                                hotwordsScore = 1.6f,
                            ),
                        )
                    }.getOrElse {
                        OnlineRecognizer(
                            null,
                            OnlineRecognizerConfig(
                                modelConfig = onlineModelCfg,
                                endpointConfig = endpointCfg,
                                enableEndpoint = true,
                                decodingMethod = "modified_beam_search",
                                maxActivePaths = 4,
                            ),
                        )
                    }
                } else {
                    OnlineRecognizer(
                        null,
                        OnlineRecognizerConfig(
                            modelConfig = onlineModelCfg,
                            endpointConfig = endpointCfg,
                            enableEndpoint = true,
                            decodingMethod = "modified_beam_search",
                            maxActivePaths = 4,
                        ),
                    )
                }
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
            VoiceModelArch.WHISPER_TINY, VoiceModelArch.WHISPER_BASE_EN -> {
                val enc = findFile(dir, "encoder", ".onnx")?.absolutePath ?: error("Missing whisper encoder")
                val dec = findFile(dir, "decoder", ".onnx")?.absolutePath ?: error("Missing whisper decoder")
                val langHint = if (arch == VoiceModelArch.WHISPER_BASE_EN) {
                    "en"
                } else {
                    when (language) {
                        VoiceLanguage.TE_IN -> "te"
                        VoiceLanguage.EN_IN, VoiceLanguage.EN_US -> "en"
                        VoiceLanguage.AUTO -> ""
                    }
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

    private fun prepareBpeHotwordsFile(tokensFile: File, extraWords: List<String>): String? = runCatching {
        val vocab = tokensFile.readLines()
            .mapNotNull { line -> line.substringBefore(' ').takeIf { it.isNotBlank() } }
            .toHashSet()
        val candidates = (DEFAULT_HOTWORDS + extraWords)
            .map { it.trim().uppercase(Locale.US) }
            .filter { it.length >= 3 && it.all { ch -> ch in 'A'..'Z' } }
            .distinct()
        val lines = candidates.mapNotNull { word ->
            val direct = when {
                vocab.contains("\u2581$word") -> "\u2581$word"
                vocab.contains(word) -> word
                else -> null
            }
            direct ?: greedyBpeTokenize(word, vocab)
        }
        if (lines.isEmpty()) return null
        val out = File(modelManager.modelDir("silero_vad_int8").parentFile, "hotwords_active.txt")
        out.writeText(lines.joinToString("\n"))
        out.absolutePath
    }.getOrNull()

    private fun greedyBpeTokenize(word: String, vocab: Set<String>): String? {
        val target = "\u2581$word"
        val pieces = mutableListOf<String>()
        var idx = 0
        while (idx < target.length) {
            var matched: String? = null
            var end = target.length
            while (end > idx) {
                val sub = target.substring(idx, end)
                if (vocab.contains(sub)) {
                    matched = sub
                    break
                }
                end--
            }
            if (matched == null) return null
            pieces += matched
            idx += matched.length
        }
        return pieces.joinToString(" ")
    }

    private fun speakWithSystemTts(
        messageId: String,
        segments: List<TtsSpeechChunk>,
        prefs: VoicePreferences,
        profile: PersonaVoiceProfile,
    ) {
        _status.update { it.copy(ttsState = TtsPlaybackState.SPEAKING, speakingMessageId = messageId, errorMessage = null) }
        ensureSystemTts(
            onError = {
                val hasTelugu = prefs.language == VoiceLanguage.TE_IN || segments.any { containsTeluguScript(it.text) }
                val fallbackSpec = if (!hasTelugu) findInstalledTtsSpec(prefs.activeTtsModelId) else null
                if (fallbackSpec != null && hasMemoryHeadroomForModel(fallbackSpec.ramMb)) {
                    speakWithSherpaTts(
                        messageId,
                        segments,
                        prefs.copy(activeTtsModelId = fallbackSpec.id),
                        profile,
                        fallbackSpec.arch,
                    )
                } else {
                    _status.update {
                        it.copy(
                            ttsState = TtsPlaybackState.ERROR,
                            speakingMessageId = null,
                            errorMessage = "System TTS unavailable. Download Kokoro or Piper in Settings -> Voice & Speech.",
                        )
                    }
                }
            },
        ) { tts ->
            val hasTelugu = prefs.language == VoiceLanguage.TE_IN || segments.any { containsTeluguScript(it.text) }
            val locale = when {
                hasTelugu -> Locale.forLanguageTag("te-IN")
                prefs.language == VoiceLanguage.EN_US -> Locale.US
                else -> Locale.forLanguageTag("en-IN")
            }
            tts.language = locale
            if (prefs.selectedSystemVoiceName.isNotBlank()) {
                tts.voices?.firstOrNull { it.name == prefs.selectedSystemVoiceName }?.let { tts.voice = it }
            }
            val finalUttId = "$messageId-${segments.lastIndex}"
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == finalUttId) {
                        _status.update { it.copy(ttsState = TtsPlaybackState.IDLE, speakingMessageId = null) }
                        scheduleIdleRelease()
                    }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    _status.update { it.copy(ttsState = TtsPlaybackState.ERROR, speakingMessageId = null, errorMessage = "TTS playback error.") }
                    scheduleIdleRelease()
                }
            })

            segments.forEachIndexed { idx, seg ->
                val rate = (prefs.speechSpeed * profile.baseSpeed * seg.rateMultiplier).coerceIn(0.6f, 1.8f)
                val pitch = (profile.basePitch * seg.pitchMultiplier).coerceIn(0.65f, 1.45f)
                tts.setSpeechRate(rate)
                tts.setPitch(pitch)
                val queueMode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                tts.speak(seg.text, queueMode, null, "$messageId-$idx")
                if (idx < segments.lastIndex && seg.pauseAfterMs > 40L) {
                    tts.playSilentUtterance(seg.pauseAfterMs, TextToSpeech.QUEUE_ADD, "$messageId-pause-$idx")
                }
            }
        }
    }

    private fun speakWithSherpaTts(
        messageId: String,
        segments: List<TtsSpeechChunk>,
        prefs: VoicePreferences,
        profile: PersonaVoiceProfile,
        arch: VoiceModelArch,
    ) {
        ttsJob = scope.launch(Dispatchers.IO) {
            releaseNativeSttOnly()
            _status.update { it.copy(ttsState = TtsPlaybackState.SPEAKING, speakingMessageId = messageId, errorMessage = null) }
            try {
                ensureSherpaTtsLoaded(prefs.activeTtsModelId, arch)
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

                val numSpeakers = runCatching { tts.numSpeakers() }.getOrDefault(1).coerceAtLeast(1)
                val sid = if (arch == VoiceModelArch.KOKORO) {
                    profile.kokoroSpeakerId.coerceIn(0, numSpeakers - 1)
                } else {
                    0
                }

                for ((idx, seg) in segments.withIndex()) {
                    if (!isActive || _status.value.ttsState != TtsPlaybackState.SPEAKING) break
                    val speed = (prefs.speechSpeed * profile.baseSpeed * seg.rateMultiplier).coerceIn(0.65f, 1.55f)
                    tts.generateWithCallback(seg.text, sid, speed) { samples ->
                        if (!isActive || _status.value.ttsState != TtsPlaybackState.SPEAKING) {
                            0
                        } else {
                            val pcm = ShortArray(samples.size) { i ->
                                (samples[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                            }
                            track.write(pcm, 0, pcm.size)
                            1
                        }
                    }
                    if (idx < segments.lastIndex && seg.pauseAfterMs > 0 && isActive && _status.value.ttsState == TtsPlaybackState.SPEAKING) {
                        val silenceCount = ((sampleRate * seg.pauseAfterMs) / 1000L).toInt().coerceIn(0, sampleRate * 3)
                        if (silenceCount > 0) {
                            track.write(ShortArray(silenceCount), 0, silenceCount)
                        }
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

    private fun ensureSherpaTtsLoaded(modelId: String, arch: VoiceModelArch) {
        if (sherpaLoadedTtsId == modelId && sherpaLoadedTtsArch == arch && sherpaTts != null) return
        releaseNativeTtsOnly()
        val dir = modelManager.modelDir(modelId)
        val onnx = (findFile(dir, "model.int8", ".onnx") ?: findFile(dir, ".onnx"))?.absolutePath
            ?: error("Missing TTS .onnx in $modelId")
        val tokens = findFile(dir, "tokens.txt")?.absolutePath ?: error("Missing tokens.txt in $modelId")
        val espeakDir = dir.walkTopDown().firstOrNull { it.isDirectory && it.name == "espeak-ng-data" }?.absolutePath.orEmpty()

        val modelCfg = if (arch == VoiceModelArch.KOKORO) {
            val voices = findFile(dir, "voices.bin")?.absolutePath ?: error("Missing voices.bin in $modelId")
            val dictDir = dir.walkTopDown().firstOrNull { it.isDirectory && it.name == "dict" }?.absolutePath.orEmpty()
            val lexicons = dir.walkTopDown()
                .filter { it.isFile && it.name.startsWith("lexicon", ignoreCase = true) && it.name.endsWith(".txt") }
                .map { it.absolutePath }
                .sorted()
                .joinToString(",")
            OfflineTtsModelConfig(
                kokoro = OfflineTtsKokoroModelConfig(
                    model = onnx,
                    voices = voices,
                    tokens = tokens,
                    dataDir = espeakDir,
                    lexicon = lexicons,
                    dictDir = dictDir,
                ),
                numThreads = 2,
                debug = false,
                provider = "cpu",
            )
        } else {
            OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = onnx,
                    tokens = tokens,
                    dataDir = espeakDir,
                ),
                numThreads = 2,
                debug = false,
                provider = "cpu",
            )
        }
        sherpaTts = OfflineTts(null, OfflineTtsConfig(model = modelCfg))
        sherpaLoadedTtsId = modelId
        sherpaLoadedTtsArch = arch
    }

    private fun findInstalledTtsSpec(preferredId: String) =
        VoiceModelCatalog.byId(preferredId)?.takeIf {
            it.kind == com.agenticos.app.domain.model.VoiceModelKind.TTS && modelManager.isInstalled(it.id)
        } ?: VoiceModelCatalog.models.firstOrNull {
            it.kind == com.agenticos.app.domain.model.VoiceModelKind.TTS && modelManager.isInstalled(it.id)
        }

    private fun ensureSystemTts(
        onError: () -> Unit = {},
        onReady: (TextToSpeech) -> Unit,
    ) {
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
                    systemTtsReady = false
                    runCatching { instance?.shutdown() }
                    if (systemTts === instance) systemTts = null
                    onError()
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
        private val DEFAULT_HOTWORDS = listOf(
            "SECRET", "TOKEN", "PASSWORD", "JARVIS", "ULTRON", "FRIDAY", "EDITH",
            "DEADPOOL", "ANDROID", "KOTLIN", "PYTHON", "SQLITE", "DOCKER", "SERVER", "API",
        )

        fun sanitizeSpeechText(raw: String): String = raw
            .replace(Regex("```[\\s\\S]*?```"), " code block ")
            .replace(Regex("[#*_`>]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        fun containsTeluguScript(text: String): Boolean =
            text.any { it.code in 0x0C00..0x0C7F }
    }
}
