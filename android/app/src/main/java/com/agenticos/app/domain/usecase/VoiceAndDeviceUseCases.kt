package com.agenticos.app.domain.usecase

import com.agenticos.app.data.plugin.DevicePluginExecutor
import com.agenticos.app.data.sync.BackgroundTurnKeepAlive
import com.agenticos.app.data.voice.OnDeviceVoiceCoordinator
import com.agenticos.app.data.voice.VoiceModelManager
import com.agenticos.app.data.voice.VoiceRuntimeStatus
import com.agenticos.app.domain.model.DevicePluginActionRequest
import com.agenticos.app.domain.model.DevicePluginActionResult
import com.agenticos.app.domain.model.VoiceModelItem
import com.agenticos.app.domain.model.VoicePreferences
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** Domain coordinator wrapping on-device STT, TTS, and downloadable voice model lifecycle. */
class VoiceAssistantUseCase @Inject constructor(
    private val voiceCoordinator: OnDeviceVoiceCoordinator,
    private val modelManager: VoiceModelManager,
) {
    val runtimeStatus: StateFlow<VoiceRuntimeStatus> get() = voiceCoordinator.status
    val models: StateFlow<List<VoiceModelItem>> get() = modelManager.models

    fun hasRecordPermission(): Boolean = voiceCoordinator.hasRecordPermission()

    fun isModelInstalled(modelId: String): Boolean = modelManager.isInstalled(modelId)

    fun startListening(prefs: VoicePreferences, hotwords: List<String> = emptyList(), onFinalText: (String) -> Unit) =
        voiceCoordinator.startListening(prefs, hotwords, onFinalText)

    fun stopListening(onFinalText: (String) -> Unit) =
        voiceCoordinator.stopListening(onFinalText)

    fun cancelListening() = voiceCoordinator.cancelListening()

    fun speak(messageId: String, text: String, prefs: VoicePreferences, personalityId: String = "jarvis") =
        voiceCoordinator.speak(messageId, text, prefs, personalityId)

    fun stopSpeaking() = voiceCoordinator.stopSpeaking()

    fun refreshSystemVoices() = voiceCoordinator.refreshSystemVoices()

    fun refreshModels() = modelManager.refreshCatalogState()

    suspend fun downloadOrUpdateModel(modelId: String) = modelManager.downloadOrUpdate(modelId)

    fun cancelModelDownload(modelId: String) = modelManager.cancelDownload(modelId)

    suspend fun deleteModel(modelId: String) = modelManager.deleteModel(modelId)
}

/** Domain facade for executing permission-aware local Android device plugins. */
class DevicePluginUseCase @Inject constructor(
    private val executor: DevicePluginExecutor,
) {
    fun execute(request: DevicePluginActionRequest): DevicePluginActionResult =
        executor.execute(request)

    fun readDeviceInfo(): DevicePluginActionResult =
        executor.readDeviceInfo()
}

/** Manages ForegroundService (`dataSync`) lifetime strictly around active turns/downloads. */
class BackgroundTurnUseCase @Inject constructor(
    private val keepAlive: BackgroundTurnKeepAlive,
) {
    fun acquire(label: String) = keepAlive.acquire(label)
    fun release() = keepAlive.release()
}
