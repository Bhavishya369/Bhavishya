package com.bhavishya.callalerts

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

class CallAlertService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var ringtone: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var notificationId = NOTIFICATION_ID
    private val stopAfterTimeout = Runnable { stopSelf() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val callId = intent?.getStringExtra(EXTRA_CALL_ID).orEmpty()
        if (!callId.matches(Regex("[A-Za-z0-9_-]{8,80}"))) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        notificationId = NOTIFICATION_ID
        val caller = intent?.getStringExtra(EXTRA_CALLER).orEmpty().ifBlank { "Bhavishya user" }
        val callType = intent?.getStringExtra(EXTRA_CALL_TYPE).orEmpty()
        val callUrl = intent?.getStringExtra(EXTRA_CALL_URL).orEmpty()
        val notification = buildNotification(callId, caller, callType, callUrl)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(notificationId, notification)
        }
        acquireWakeLock()
        startRingtone()
        handler.removeCallbacks(stopAfterTimeout)
        handler.postDelayed(stopAfterTimeout, RING_TIMEOUT_MS)
        return START_NOT_STICKY
    }

    private fun buildNotification(callId: String, caller: String, callType: String, callUrl: String): Notification {
        val contentIntent = callActivityPendingIntent(callId, caller, callType, callUrl, null, 0)
        val acceptIntent = callActivityPendingIntent(callId, caller, callType, callUrl, IncomingCallActivity.ACTION_ACCEPT, 1)
        val rejectIntent = callActivityPendingIntent(callId, caller, callType, callUrl, IncomingCallActivity.ACTION_REJECT, 2)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle("$caller is calling")
            .setContentText("Incoming ${if (callType == "video") "video" else "voice"} call")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(contentIntent, true)
            .setContentIntent(contentIntent)
            .addAction(R.drawable.ic_call, "Accept", acceptIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Decline", rejectIntent)
            .setTimeoutAfter(RING_TIMEOUT_MS)
            .build()
    }

    private fun callActivityPendingIntent(
        callId: String,
        caller: String,
        callType: String,
        callUrl: String,
        action: String?,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(this, IncomingCallActivity::class.java).apply {
            putExtra(EXTRA_CALL_ID, callId)
            putExtra(EXTRA_CALLER, caller)
            putExtra(EXTRA_CALL_TYPE, callType)
            putExtra(EXTRA_CALL_URL, callUrl)
            if (action != null) this.action = action
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return PendingIntent.getActivity(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun startRingtone() {
        stopRingtone()
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: return
        try {
            ringtone = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                isLooping = true
                setDataSource(this@CallAlertService, uri)
                setOnPreparedListener { it.start() }
                setOnErrorListener { player, what, extra ->
                    Log.e(TAG, "Ringtone playback failed ($what/$extra)")
                    player.release()
                    if (ringtone === player) ringtone = null
                    true
                }
                prepareAsync()
            }
        } catch (error: Exception) {
            Log.e(TAG, "Could not start ringtone", error)
            stopRingtone()
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BhavishyaCallAlerts:incomingCall")
            .apply {
                setReferenceCounted(false)
                acquire(RING_TIMEOUT_MS + 5_000)
            }
    }

    private fun stopRingtone() {
        ringtone?.runCatching {
            if (isPlaying) stop()
            reset()
            release()
        }
        ringtone = null
    }

    override fun onDestroy() {
        handler.removeCallbacks(stopAfterTimeout)
        stopRingtone()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        NotificationManagerCompat.from(this).cancel(notificationId)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "bhavishya_incoming_calls"
        const val EXTRA_CALL_ID = "call_id"
        const val EXTRA_CALLER = "caller"
        const val EXTRA_CALL_TYPE = "call_type"
        const val EXTRA_CALL_URL = "call_url"
        const val NOTIFICATION_ID = 7401
        private const val RING_TIMEOUT_MS = 45_000L
        private const val TAG = "CallAlerts"
    }
}
