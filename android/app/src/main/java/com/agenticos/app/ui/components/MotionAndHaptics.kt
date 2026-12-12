package com.agenticos.app.ui.components

import android.content.Context
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
fun rememberReducedMotion(userReducedMotionOverride: Boolean): Boolean {
    val context = LocalContext.current
    return remember(userReducedMotionOverride, context) {
        if (userReducedMotionOverride) {
            true
        } else {
            isSystemAnimationsDisabled(context)
        }
    }
}

private fun isSystemAnimationsDisabled(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) == 0f
}.getOrDefault(false)

fun View.triggerAosHaptic(enabled: Boolean, strong: Boolean = false) {
    if (!enabled) return
    val flag = if (strong) {
        HapticFeedbackConstants.CONFIRM
    } else {
        HapticFeedbackConstants.CLOCK_TICK
    }
    performHapticFeedback(flag)
}
