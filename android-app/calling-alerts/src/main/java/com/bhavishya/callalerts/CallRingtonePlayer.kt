package com.bhavishya.callalerts

import android.content.Context
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Plays the user's system ringtone when available, with a generated ring pattern
 * as a fallback for devices that cannot play a ringtone URI.
 */
class CallRingtonePlayer(context: Context) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var ringtone: Ringtone? = null
    private var toneGenerator: ToneGenerator? = null
    private var usingFallback = false

    private val legacyRingtoneLoop = object : Runnable {
        override fun run() {
            val current = ringtone ?: return
            try {
                if (!current.isPlaying) current.play()
                handler.postDelayed(this, LEGACY_RING_RESTART_MS)
            } catch (error: Exception) {
                Log.w(TAG, "Could not restart legacy system ringtone; switching to fallback", error)
                current.stop()
                ringtone = null
                playFallback()
            }
        }
    }

    private val fallbackRing = object : Runnable {
        override fun run() {
            val generator = toneGenerator ?: return
            generator.startTone(ToneGenerator.TONE_SUP_RINGTONE, 1100)
            handler.postDelayed(this, 2600)
        }
    }

    fun play(): Boolean {
        stop()
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        if (uri != null) {
            try {
                val candidate = RingtoneManager.getRingtone(appContext, uri)
                if (candidate != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        candidate.isLooping = true
                    }
                    candidate.play()
                    if (candidate.isPlaying) {
                        ringtone = candidate
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                            handler.postDelayed(legacyRingtoneLoop, LEGACY_RING_RESTART_MS)
                        }
                        return true
                    }
                }
            } catch (error: Exception) {
                Log.w(TAG, "System ringtone unavailable; using generated fallback", error)
            }
        }
        return playFallback()
    }

    private fun playFallback(): Boolean {
        return try {
            toneGenerator = ToneGenerator(AudioManager.STREAM_RING, 85)
            usingFallback = true
            fallbackRing.run()
            true
        } catch (error: Exception) {
            Log.e(TAG, "Could not start fallback ringtone", error)
            stop()
            false
        }
    }

    fun stop() {
        handler.removeCallbacks(fallbackRing)
        handler.removeCallbacks(legacyRingtoneLoop)
        try {
            ringtone?.stop()
        } catch (_: Exception) {
        }
        ringtone = null
        try {
            toneGenerator?.stopTone()
            toneGenerator?.release()
        } catch (_: Exception) {
        }
        toneGenerator = null
        usingFallback = false
    }

    companion object {
        private const val TAG = "CallRingtonePlayer"
        private const val LEGACY_RING_RESTART_MS = 4_000L
    }
}
