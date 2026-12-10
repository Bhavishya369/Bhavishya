package com.bhavishya.callalerts

import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.onesignal.notifications.INotificationReceivedEvent
import com.onesignal.notifications.INotificationServiceExtension

class CallNotificationExtension : INotificationServiceExtension {
    override fun onNotificationReceived(event: INotificationReceivedEvent) {
        val notification = event.notification
        val data = notification.additionalData
        val callId = data?.optString("callId").orEmpty()
        if (!callId.matches(Regex("[A-Za-z0-9_-]{8,80}"))) {
            notification.display()
            return
        }

        event.preventDefault()
        val callUrl = data?.optString("url").orEmpty().ifBlank { notification.launchURL.orEmpty() }
        val callType = data?.optString("callType").orEmpty().ifBlank { "audio" }
        val caller = notification.title.orEmpty().substringBefore(" is calling").ifBlank { "Bhavishya user" }
        try {
            val serviceIntent = Intent(event.context, CallAlertService::class.java).apply {
                putExtra(CallAlertService.EXTRA_CALL_ID, callId)
                putExtra(CallAlertService.EXTRA_CALLER, caller)
                putExtra(CallAlertService.EXTRA_CALL_TYPE, callType)
                putExtra(CallAlertService.EXTRA_CALL_URL, callUrl)
            }
            ContextCompat.startForegroundService(event.context, serviceIntent)
        } catch (error: Exception) {
            Log.e("CallAlerts", "Unable to start incoming call alert", error)
            notification.display()
        }
    }
}
