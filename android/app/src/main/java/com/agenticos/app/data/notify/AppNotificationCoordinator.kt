package com.agenticos.app.data.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.agenticos.app.MainActivity
import com.agenticos.app.R
import com.agenticos.app.data.voice.SpeechScriptParser
import com.agenticos.app.domain.model.OtaReleaseInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates local Android notifications for completed background research/chat turns
 * and OTA update availability, download progress, and install readiness.
 */
@Singleton
class AppNotificationCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val _isAppInForeground = MutableStateFlow(true)
    val isAppInForeground: StateFlow<Boolean> = _isAppInForeground.asStateFlow()

    @Volatile
    private var lastNotifiedOtaVersionCode: Int = -1

    fun setAppInForeground(inForeground: Boolean) {
        _isAppInForeground.value = inForeground
    }

    fun hasNotificationPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    fun notifyResponseReady(
        conversationId: String,
        title: String,
        preview: String,
        isError: Boolean = false,
    ) {
        if (!hasNotificationPermission()) return
        val nm = notificationManager() ?: return
        ensureChannels(nm)

        val cleanBody = SpeechScriptParser.stripMarkupForDisplay(preview)
            .replace(Regex("```[\\s\\S]*?```"), " [code] ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(180)
            .ifBlank { if (isError) "Tap to inspect the request status." else "Tap to open the conversation." }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_CONVERSATION
            putExtra(EXTRA_CONVERSATION_ID, conversationId)
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            conversationId.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_RESPONSES)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(cleanBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(cleanBody))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        nm.notify(RESPONSE_NOTIFICATION_BASE + (conversationId.hashCode() and 0x7FFF), notification)
    }

    fun notifyOtaAvailable(release: OtaReleaseInfo) {
        if (!release.available || !hasNotificationPermission()) return
        if (lastNotifiedOtaVersionCode == release.versionCode) return
        val nm = notificationManager() ?: return
        ensureChannels(nm)
        lastNotifiedOtaVersionCode = release.versionCode

        val openIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_OTA
            putExtra(EXTRA_OPEN_OTA, true)
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_OTA_AVAILABLE_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val summary = release.releaseNotes.ifBlank { "Version ${release.versionName} is ready to download." }
        val notification = NotificationCompat.Builder(context, CHANNEL_OTA)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Update Available: v${release.versionName}")
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        nm.notify(NOTIFICATION_OTA_AVAILABLE_ID, notification)
    }

    fun notifyOtaDownloading(
        versionName: String,
        progress: Float,
        downloadedBytes: Long,
        totalBytes: Long,
    ) {
        if (!hasNotificationPermission()) return
        val nm = notificationManager() ?: return
        ensureChannels(nm)

        val indeterminate = totalBytes <= 0L
        val pct = (progress.coerceIn(0f, 1f) * 100f).toInt()
        val detail = if (indeterminate) {
            "Downloading v$versionName…"
        } else {
            val downMb = downloadedBytes / (1024f * 1024f)
            val totalMb = totalBytes / (1024f * 1024f)
            String.format(java.util.Locale.US, "v%s · %.1f / %.1f MB (%d%%)", versionName, downMb, totalMb, pct)
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_OTA_PROGRESS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Downloading Update")
            .setContentText(detail)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, pct, indeterminate)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        nm.notify(NOTIFICATION_OTA_DOWNLOAD_ID, notification)
    }

    fun notifyOtaReadyToInstall(versionName: String, apkFile: File) {
        val nm = notificationManager() ?: return
        nm.cancel(NOTIFICATION_OTA_DOWNLOAD_ID)
        if (!hasNotificationPermission()) return
        ensureChannels(nm)

        val tapIntent = if (context.packageManager.canRequestPackageInstalls()) {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(context, MainActivity::class.java).apply {
                action = ACTION_OPEN_OTA
                putExtra(EXTRA_OPEN_OTA, true)
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_OTA_AVAILABLE_ID + 1,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_OTA)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Update v$versionName Ready")
            .setContentText("Tap to install Personal Agentic OS v$versionName.")
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        nm.notify(NOTIFICATION_OTA_AVAILABLE_ID, notification)
    }

    fun cancelOtaProgress() {
        notificationManager()?.cancel(NOTIFICATION_OTA_DOWNLOAD_ID)
    }

    private fun notificationManager(): NotificationManager? =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    private fun ensureChannels(nm: NotificationManager) {
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_RESPONSES,
                "Responses & Research",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Alerts when an assistant response or deep research completes in the background."
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_OTA,
                "App Updates (OTA)",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Notifications when a new Buddy release is available or ready to install."
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_OTA_PROGRESS,
                "App Update Downloads",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                setShowBadge(false)
                description = "Shows progress while downloading an OTA APK update."
            }
        )
    }

    companion object {
        const val ACTION_OPEN_CONVERSATION = "com.agenticos.app.action.OPEN_CONVERSATION"
        const val ACTION_OPEN_OTA = "com.agenticos.app.action.OPEN_OTA"
        const val EXTRA_CONVERSATION_ID = "extra_conversation_id"
        const val EXTRA_OPEN_OTA = "extra_open_ota"

        private const val CHANNEL_RESPONSES = "aos_responses"
        private const val CHANNEL_OTA = "aos_ota_updates"
        private const val CHANNEL_OTA_PROGRESS = "aos_ota_progress"
        private const val RESPONSE_NOTIFICATION_BASE = 3100
        private const val NOTIFICATION_OTA_AVAILABLE_ID = 3201
        private const val NOTIFICATION_OTA_DOWNLOAD_ID = 3202
    }
}
