package com.agenticos.app.domain.model

enum class DevicePluginId(val id: String, val title: String, val requiresConfirmation: Boolean) {
    DEVICE_INFO("android_device_info", "Device Info", false),
    CLIPBOARD_SHARE("android_clipboard_share", "Clipboard & Share", false),
    APP_LAUNCHER("android_app_launcher", "App & Settings Launcher", true),
    LOCAL_NOTIFICATIONS("android_notifications", "Local Reminders", true),
}

data class DevicePluginActionRequest(
    val pluginId: DevicePluginId,
    val title: String,
    val target: String = "",
    val detail: String = "",
)

data class DevicePluginActionResult(
    val pluginId: DevicePluginId,
    val success: Boolean,
    val message: String,
)
