package com.bhavishya.messenger.core

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

object MorseCodeEngine {

    val MORSE_TO_CHAR: Map<String, String> = mapOf(
        ".-" to "A", "-..." to "B", "-.-." to "C", "-.." to "D", "." to "E",
        "..-." to "F", "--." to "G", "...." to "H", ".." to "I", ".---" to "J",
        "-.-" to "K", ".-.." to "L", "--" to "M", "-." to "N", "---" to "O",
        ".--." to "P", "--.-" to "Q", ".-." to "R", "..." to "S", "-" to "T",
        "..-" to "U", "...-" to "V", ".--" to "W", "-..-" to "X", "-.--" to "Y",
        "--.." to "Z",
        "-----" to "0", ".----" to "1", "..---" to "2", "...--" to "3", "....-" to "4",
        "....." to "5", "-...." to "6", "--..." to "7", "---.." to "8", "----." to "9",
        ".-.-.-" to ".", "--..--" to ",", "..--.." to "?", "-.-.--" to "!",
        "-..-." to "/", "-.--." to "(", "-.--.-" to ")", ".-..." to "&",
        "---..." to ":", "-.-.-." to ";", "-...-" to "=", ".-.-." to "+",
        "-....-" to "-", "..--.-" to "_", ".-..-." to "\"", "...-..-" to "$",
        ".--.-." to "@"
    )

    fun decode(morse: String): String? = MORSE_TO_CHAR[morse]

    fun formatBufferDisplay(morse: String): String {
        return morse.map { if (it == '.') '•' else if (it == '-') '—' else it }.joinToString("")
    }

    /**
     * Suggests common next characters from current input prefix.
     */
    fun getNextSuggestions(currentInput: String): List<String> {
        val lastWord = currentInput.substringAfterLast(' ').uppercase()
        if (lastWord.isEmpty()) return listOf("A", "I", "S", "T", "H", "E")
        val commonFollows = listOf("E", "T", "A", "O", "I", "N", "S", "R", "H", "L", "D")
        return commonFollows.take(4)
    }

    fun playBeep(scope: CoroutineScope, durationMs: Int, freqHz: Double = 650.0, enabled: Boolean = true) {
        if (!enabled || durationMs <= 0) return
        scope.launch(Dispatchers.Default) {
            try {
                val sampleRate = 22050
                val numSamples = (sampleRate * (durationMs / 1000.0)).toInt().coerceAtLeast(1)
                val samples = ShortArray(numSamples)
                val attackSamples = (sampleRate * 0.008).toInt().coerceAtLeast(1)
                val releaseSamples = (sampleRate * 0.015).toInt().coerceAtLeast(1)
                for (i in 0 until numSamples) {
                    val env = when {
                        i < attackSamples -> i.toDouble() / attackSamples
                        i > numSamples - releaseSamples -> ((numSamples - i).coerceAtLeast(0)).toDouble() / releaseSamples
                        else -> 1.0
                    }
                    val angle = 2.0 * PI * i * freqHz / sampleRate
                    samples[i] = (sin(angle) * env * 0.18 * Short.MAX_VALUE).toInt().toShort()
                }
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(maxOf(minBuf, samples.size * 2))
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(samples, 0, samples.size)
                track.play()
                kotlinx.coroutines.delay(durationMs.toLong() + 30L)
                track.stop()
                track.release()
            } catch (_: Throwable) {
            }
        }
    }
}
