package com.bhavishya.callalerts

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

internal object CallAlertsPreferences {
    const val FILE_NAME = "call_alerts"
    const val KEY_DEVICE_ID = "device_id"
    const val KEY_BACKGROUND_LISTENER_ENABLED = "background_listener_enabled"
    const val KEY_AUTO_START_AFTER_BOOT = "auto_start_after_boot"
    const val KEY_DEVICE_LINKED = "device_linked"
    const val KEY_LINKED_ACCOUNT = "linked_account"
    const val KEY_ONESIGNAL_PLAYER_ID = "onesignal_player_id"
}

class CallListenerService : Service() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            getSharedPreferences(CallAlertsPreferences.FILE_NAME, MODE_PRIVATE)
                .edit()
                .putBoolean(CallAlertsPreferences.KEY_BACKGROUND_LISTENER_ENABLED, false)
                .apply()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelfResult(startId)
            return START_NOT_STICKY
        }

        if (!getSharedPreferences(CallAlertsPreferences.FILE_NAME, MODE_PRIVATE)
                .getBoolean(CallAlertsPreferences.KEY_BACKGROUND_LISTENER_ENABLED, false)
        ) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_STICKY
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            REQUEST_OPEN,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            REQUEST_STOP,
            Intent(this, CallListenerService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle("Background call alerts active")
            .setContentText("Ready to receive calls while the plugin is closed")
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_media_pause, "Turn off", stopIntent)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "bhavishya_call_listener"
        private const val ACTION_STOP = "com.bhavishya.callalerts.STOP_LISTENER"
        private const val NOTIFICATION_ID = 7400
        private const val REQUEST_OPEN = 7400
        private const val REQUEST_STOP = 7401

        fun stop(context: Context) {
            val appContext = context.applicationContext
            appContext.getSharedPreferences(CallAlertsPreferences.FILE_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(CallAlertsPreferences.KEY_BACKGROUND_LISTENER_ENABLED, false)
                .apply()
            appContext.stopService(Intent(appContext, CallListenerService::class.java))
            NotificationManagerCompat.from(appContext).cancel(NOTIFICATION_ID)
        }

        fun start(context: Context) {
            val appContext = context.applicationContext
            appContext.getSharedPreferences(CallAlertsPreferences.FILE_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(CallAlertsPreferences.KEY_BACKGROUND_LISTENER_ENABLED, true)
                .apply()
            ContextCompat.startForegroundService(
                appContext,
                Intent(appContext, CallListenerService::class.java)
            )
        }
    }
}
