package com.agenticos.app.ui.components

import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.agenticos.app.BuildConfig
import com.agenticos.app.data.notify.AppNotificationCoordinator
import com.agenticos.app.domain.model.OtaReleaseInfo
import com.agenticos.app.domain.usecase.PreferencesAndExtensionsUseCase
import com.agenticos.app.ui.theme.MonoTelemetryStyle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/**
 * Pure version and dismissal gate deciding whether an OTA release should prompt the user.
 */
object OtaUpdateEvaluator {
    fun shouldPromptUpgrade(
        release: OtaReleaseInfo,
        currentVersionCode: Int,
        dismissedVersionCode: Int?,
    ): Boolean = release.available &&
        release.versionCode > currentVersionCode &&
        release.versionCode != dismissedVersionCode
}

data class AppUpdateUiState(
    val availableRelease: OtaReleaseInfo? = null,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val downloadedApkFile: File? = null,
    val errorMessage: String? = null,
)

/**
 * Activity-scoped OTA update coordinator that fetches `/api/app/latest` on app launch
 * and every foreground resume (`ON_RESUME`) across all screens.
 */
@HiltViewModel
class AppUpdateViewModel @Inject constructor(
    private val prefsUseCase: PreferencesAndExtensionsUseCase,
    private val notificationCoordinator: AppNotificationCoordinator,
) : ViewModel() {

    private val _state = MutableStateFlow(AppUpdateUiState())
    val state: StateFlow<AppUpdateUiState> = _state.asStateFlow()

    private var checkJob: Job? = null
    private var downloadJob: Job? = null
    private var lastCheckedElapsedMs: Long = -MIN_RESUME_CHECK_INTERVAL_MS
    private var dismissedVersionCode: Int? = null
    private var downloadedVersionCode: Int? = null

    init {
        checkForUpdatesOnOpen(force = true)
    }

    fun openOtaFromNotification() {
        dismissedVersionCode = null
        checkForUpdatesOnOpen(force = true)
    }

    fun checkForUpdatesOnOpen(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && (now - lastCheckedElapsedMs) < MIN_RESUME_CHECK_INTERVAL_MS) return
        if (checkJob?.isActive == true || _state.value.isDownloading) return

        lastCheckedElapsedMs = now
        checkJob = viewModelScope.launch {
            runCatching { prefsUseCase.checkForAppUpdate() }.onSuccess { release ->
                val show = OtaUpdateEvaluator.shouldPromptUpgrade(
                    release = release,
                    currentVersionCode = BuildConfig.VERSION_CODE,
                    dismissedVersionCode = dismissedVersionCode,
                )
                if (show) {
                    val cachedFile = _state.value.downloadedApkFile
                        ?.takeIf { it.isFile && downloadedVersionCode == release.versionCode }
                    _state.update {
                        it.copy(
                            availableRelease = release,
                            downloadedApkFile = cachedFile,
                        )
                    }
                    notificationCoordinator.notifyOtaAvailable(release)
                }
            }
        }
    }

    fun dismissUpgradePrompt() {
        if (_state.value.isDownloading) return
        val version = _state.value.availableRelease?.versionCode
        dismissedVersionCode = version
        _state.update { it.copy(availableRelease = null, errorMessage = null) }
    }

    fun installOrDownloadUpdate(context: Context) {
        val release = _state.value.availableRelease ?: return
        val readyFile = _state.value.downloadedApkFile
            ?.takeIf { it.isFile && downloadedVersionCode == release.versionCode }
        if (readyFile != null) {
            launchVerifiedApk(context, readyFile)
            return
        }
        if (downloadJob?.isActive == true) return

        downloadJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isDownloading = true,
                    downloadProgress = 0f,
                    downloadedBytes = 0L,
                    totalBytes = release.byteSize,
                    errorMessage = null,
                )
            }
            notificationCoordinator.notifyOtaDownloading(release.versionName, 0f, 0L, release.byteSize)
            try {
                val apkFile = prefsUseCase.downloadVerifiedUpdateApk(release) { progress, downloaded, total ->
                    val effectiveTotal = if (total > 0L) total else release.byteSize
                    _state.update {
                        it.copy(
                            downloadProgress = progress,
                            downloadedBytes = downloaded,
                            totalBytes = effectiveTotal,
                        )
                    }
                    notificationCoordinator.notifyOtaDownloading(release.versionName, progress, downloaded, effectiveTotal)
                }
                downloadedVersionCode = release.versionCode
                notificationCoordinator.notifyOtaReadyToInstall(release.versionName, apkFile)
                _state.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgress = 1f,
                        downloadedApkFile = apkFile,
                    )
                }
                launchVerifiedApk(context, apkFile)
            } catch (ce: CancellationException) {
                notificationCoordinator.cancelOtaProgress()
                throw ce
            } catch (err: Exception) {
                notificationCoordinator.cancelOtaProgress()
                _state.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgress = 0f,
                        errorMessage = err.message ?: "Failed to download update APK.",
                    )
                }
            }
        }
    }

    private fun launchVerifiedApk(context: Context, apkFile: File) {
        val permOrLaunchError = ApkInstallerHelper.launchApkInstall(context, apkFile)
        if (permOrLaunchError == null) {
            _state.update { it.copy(availableRelease = null, errorMessage = null) }
        } else {
            _state.update { it.copy(errorMessage = permOrLaunchError) }
        }
    }

    companion object {
        private const val MIN_RESUME_CHECK_INTERVAL_MS = 15_000L
    }
}

@Composable
fun OtaUpgradePromptDialog(
    state: AppUpdateUiState,
    onDismiss: () -> Unit,
    onConfirmInstall: () -> Unit,
) {
    val ota = state.availableRelease ?: return
    val hasVerifiedFile = state.downloadedApkFile?.isFile == true
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update Available: v${ota.versionName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = ota.releaseNotes.ifBlank { "A newer signed release is ready to install." },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "Build ${ota.versionCode} · SHA-256: ${ota.sha256.take(16)}…",
                    style = MonoTelemetryStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.isDownloading) {
                    AosDownloadProgress(
                        label = "Downloading v${ota.versionName}…",
                        progress = state.downloadProgress,
                        downloadedBytes = state.downloadedBytes,
                        totalBytes = state.totalBytes,
                    )
                }
                state.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isDownloading,
            ) {
                Text("Later")
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmInstall,
                enabled = !state.isDownloading,
            ) {
                Text(
                    when {
                        state.isDownloading -> "Downloading…"
                        hasVerifiedFile -> "Install Now"
                        else -> "Download & Install"
                    }
                )
            }
        },
    )
}
