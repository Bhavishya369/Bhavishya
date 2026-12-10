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

        val enabled = context.getSharedPreferences(
            CallAlertsPreferences.FILE_NAME,
            Context.MODE_PRIVATE
        ).getBoolean(CallAlertsPreferences.KEY_BACKGROUND_LISTENER_ENABLED, false)
        if (!enabled || !NotificationManagerCompat.from(context).areNotificationsEnabled()) return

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
