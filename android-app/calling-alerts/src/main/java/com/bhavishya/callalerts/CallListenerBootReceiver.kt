package com.bhavishya.callalerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationManagerCompat

class CallListenerBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(
                Intent.ACTION_BOOT_COMPLETED,
                "android.intent.action.QUICKBOOT_POWERON",
                Intent.ACTION_MY_PACKAGE_REPLACED
            )
        ) return

        val preferences = context.getSharedPreferences(
            CallAlertsPreferences.FILE_NAME,
            Context.MODE_PRIVATE
        )
        val backgroundEnabled = preferences.getBoolean(
            CallAlertsPreferences.KEY_BACKGROUND_LISTENER_ENABLED,
            false
        )
        val autoStartEnabled = preferences.getBoolean(
            CallAlertsPreferences.KEY_AUTO_START_AFTER_BOOT,
            false
        )
        if (!backgroundEnabled || !autoStartEnabled ||
            !NotificationManagerCompat.from(context).areNotificationsEnabled()
        ) return

        try {
            CallListenerService.start(context)
        } catch (error: Exception) {
            Log.e(TAG, "Unable to restart the background call listener", error)
        }
    }

    companion object {
        private const val TAG = "CallAlerts"
    }
}
