package com.agenticos.app.data.plugin

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.agenticos.app.R
import com.agenticos.app.domain.model.DevicePluginActionRequest
import com.agenticos.app.domain.model.DevicePluginActionResult
import com.agenticos.app.domain.model.DevicePluginId
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DevicePluginExecutor @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun execute(request: DevicePluginActionRequest): DevicePluginActionResult = when (request.pluginId) {
        DevicePluginId.DEVICE_INFO -> readDeviceInfo()
        DevicePluginId.CLIPBOARD_SHARE -> copyOrShare(request.title, request.detail)
        DevicePluginId.APP_LAUNCHER -> launchSafeTarget(request.target)
        DevicePluginId.LOCAL_NOTIFICATIONS -> postLocalReminder(request.title, request.detail)
    }

    fun readDeviceInfo(): DevicePluginActionResult {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

        val stat = StatFs(Environment.getDataDirectory().path)
        val availGb = stat.availableBytes / (1024.0 * 1024.0 * 1024.0)
        val totalGb = stat.totalBytes / (1024.0 * 1024.0 * 1024.0)

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val netLabel = when {
            caps == null -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Connected"
        }

        val summary = String.format(
            Locale.US,
            "Device: %s %s (Android %s / SDK %d)\nBattery: %s%s\nStorage: %.1f GB free / %.1f GB total\nNetwork: %s",
            Build.MANUFACTURER,
            Build.MODEL,
            Build.VERSION.RELEASE,
            Build.VERSION.SDK_INT,
            if (batteryPct >= 0) "$batteryPct%" else "Unknown",
            if (charging) " (charging)" else "",
            availGb,
            totalGb,
            netLabel,
        )
        return DevicePluginActionResult(DevicePluginId.DEVICE_INFO, true, summary)
    }

    private fun copyOrShare(label: String, text: String): DevicePluginActionResult {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) {
            return DevicePluginActionResult(DevicePluginId.CLIPBOARD_SHARE, false, "Nothing to copy or share.")
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label.ifBlank { "Agentic OS" }, cleanText))
        if (label.equals("share", ignoreCase = true)) {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, cleanText)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(sendIntent, "Share from Buddy").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            return DevicePluginActionResult(DevicePluginId.CLIPBOARD_SHARE, true, "Opened Android share sheet.")
        }
        return DevicePluginActionResult(DevicePluginId.CLIPBOARD_SHARE, true, "Copied snippet to clipboard.")
    }

    private fun launchSafeTarget(rawTarget: String): DevicePluginActionResult {
        val target = rawTarget.trim()
        if (target.isEmpty()) {
            return DevicePluginActionResult(DevicePluginId.APP_LAUNCHER, false, "No target specified.")
        }
        return runCatching {
            val intent = when {
                target.equals("settings:voice", ignoreCase = true) ||
                    target.equals("settings:tts", ignoreCase = true) ->
                    Intent("com.android.settings.TTS_SETTINGS")
                target.equals("settings:battery", ignoreCase = true) ->
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                target.equals("settings:notifications", ignoreCase = true) ->
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    }
                target.equals("settings:app", ignoreCase = true) ->
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                target.startsWith("https://", ignoreCase = true) || target.startsWith("http://", ignoreCase = true) ->
                    Intent(Intent.ACTION_VIEW, Uri.parse(target))
                target.matches(Regex("^[a-zA-Z0-9_]+(\\.[a-zA-Z0-9_]+)+$")) ->
                    context.packageManager.getLaunchIntentForPackage(target)
                        ?: throw IllegalArgumentException("App package '$target' is not installed.")
                else -> throw IllegalArgumentException("Unsupported launch target '$target'.")
            }.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            DevicePluginActionResult(DevicePluginId.APP_LAUNCHER, true, "Launched $target")
        }.getOrElse { err ->
            DevicePluginActionResult(DevicePluginId.APP_LAUNCHER, false, err.message ?: "Launch failed.")
        }
    }

    private fun postLocalReminder(title: String, detail: String): DevicePluginActionResult {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return DevicePluginActionResult(
                DevicePluginId.LOCAL_NOTIFICATIONS,
                false,
                "Notification permission is required on Android 13+.",
            )
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return DevicePluginActionResult(DevicePluginId.LOCAL_NOTIFICATIONS, false, "Notification service unavailable.")
        val channelId = "aos_local_reminders"
        val channel = NotificationChannel(
            channelId,
            "Buddy Local Reminders",
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        nm.createNotificationChannel(channel)
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title.ifBlank { "Buddy Reminder" })
            .setContentText(detail.ifBlank { "Scheduled reminder" })
            .setAutoCancel(true)
            .build()
        nm.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
        return DevicePluginActionResult(DevicePluginId.LOCAL_NOTIFICATIONS, true, "Reminder notification posted.")
    }
}
