package com.agenticos.app.data.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.agenticos.app.MainActivity
import com.agenticos.app.R
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Short-lived foreground service (`dataSync`) active strictly while a chat turn, agent task,
 * or voice model download is in progress so Android/OEM battery savers do not freeze open sockets
 * when switching to another app.
 */
class ActiveTurnForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || activeCount.get() <= 0) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val label = intent?.getStringExtra(EXTRA_LABEL)?.takeIf { it.isNotBlank() }
            ?: "Completing active request in background…"

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (manager != null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Active Assistant Tasks",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                setShowBadge(false)
                description = "Shown briefly while Buddy completes an active response or download."
            }
            manager.createNotificationChannel(channel)
        }

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(label)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        val fgsType = if (Build.VERSION.SDK_INT >= 29) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL_ID = "aos_active_sync"
        private const val NOTIFICATION_ID = 2041
        private const val ACTION_START = "com.agenticos.app.action.START_SYNC"
        private const val ACTION_STOP = "com.agenticos.app.action.STOP_SYNC"
        private const val EXTRA_LABEL = "label"

        private val activeCount = AtomicInteger(0)

        fun acquire(context: Context, label: String) {
            activeCount.incrementAndGet()
            val intent = Intent(context, ActiveTurnForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_LABEL, label)
            }
            runCatching {
                ContextCompat.startForegroundService(context.applicationContext, intent)
            }
        }

        fun release(context: Context) {
            val remaining = activeCount.decrementAndGet().coerceAtLeast(0)
            if (remaining <= 0) {
                activeCount.set(0)
                val intent = Intent(context, ActiveTurnForegroundService::class.java).apply {
                    action = ACTION_STOP
                }
                runCatching { context.applicationContext.startService(intent) }
            }
        }
    }
}

@Singleton
class BackgroundTurnKeepAlive @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun acquire(label: String) = ActiveTurnForegroundService.acquire(context, label)
    fun release() = ActiveTurnForegroundService.release(context)
}
