package com.bhavishya.callalerts

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.media.AudioAttributes
import android.os.Build
import android.util.Log
import com.onesignal.OneSignal

class CallAlertsApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        createCallChannel()
        try {
            OneSignal.initWithContext(this, ONESIGNAL_APP_ID)
        } catch (error: Exception) {
            Log.e(TAG, "OneSignal initialization failed", error)
        }
    }

    private fun createCallChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CallAlertService.CHANNEL_ID,
            "Incoming calls",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Incoming Bhavishya Calling alerts"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 400, 250, 400, 250, 800)
            setSound(null, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val listenerChannel = NotificationChannel(
            CallListenerService.CHANNEL_ID,
            "Background call listener",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows when the plugin is running in the background for calls"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(listenerChannel)
    }

    companion object {
        const val ONESIGNAL_APP_ID = "453e37ab-e655-4aee-a716-1234072cf2a8"
        const val PUSH_SERVER_URL = "https://bhavishya-messenger-api.bhavishya-frontend.workers.dev"
        const val CALLING_SITE_URL = "https://bhavishya369.github.io/Bhavishya/login.html"
        private const val TAG = "CallAlerts"
    }
}
