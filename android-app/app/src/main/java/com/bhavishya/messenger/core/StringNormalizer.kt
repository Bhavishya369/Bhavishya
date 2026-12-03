package com.bhavishya.messenger.core

import java.text.Normalizer
import java.util.Locale

object StringNormalizer {

    fun getFirebaseSafeUserKey(username: String?): String {
        val raw = (username ?: "").trim().lowercase(Locale.ROOT)
        val safe = raw
            .replace(Regex("\\.+"), "_")
            .replace(Regex("[#$\\[\\]]"), "_")
            .replace(Regex("\\s+"), "_")
        return if (safe.length > 100) safe.substring(0, 100) else safe.ifEmpty { "unknown" }
    }

    /**
     * Exact match to `getFirebaseSafeDeviceKey` in login.js: preserves character casing!
     */
    fun getFirebaseSafeDeviceKey(deviceId: String?): String {
        val raw = (deviceId ?: "").trim()
        val safe = raw
            .replace(Regex("\\.+"), "_")
            .replace(Regex("[#$\\[\\]]"), "_")
            .replace(Regex("\\s+"), "_")
        return if (safe.length > 100) safe.substring(0, 100) else safe.ifEmpty { "unknown_device" }
    }

    fun normalizeName(name: String?): String {
        if (name == null) return ""
        return try {
            Normalizer.normalize(name, Normalizer.Form.NFKC)
                .replace(Regex("[^\\p{L}\\p{N}\\s\\-_.@]"), " ")
                .replace(Regex("[\\p{C}\\p{Z}]+"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
                .lowercase(Locale.ROOT)
        } catch (_: Exception) {
            name.replace(Regex("\\s+"), " ").trim().lowercase(Locale.ROOT)
        }
    }

    fun extractChannel(roboId: String?): String {
        if (roboId.isNullOrBlank()) return "general"
        val trimmed = roboId.trim()
        val privateMatch = Regex("^p-(\\d{3})$", RegexOption.IGNORE_CASE).matchEntire(trimmed)
        if (privateMatch != null) {
            return "p-${privateMatch.groupValues[1]}"
        }
        val channelMatch = Regex("^ch-(\\d{3})$", RegexOption.IGNORE_CASE).matchEntire(trimmed)
        if (channelMatch != null) {
            return channelMatch.groupValues[1]
        }
        return "general"
    }

    fun isPrivateChannelId(channel: String?): Boolean {
        return !channel.isNullOrBlank() && Regex("^p-\\d{3}$").matches(channel)
    }

    fun getCrazyModeUserKey(name: String?): String {
        val normalized = normalizeName(name)
        return getFirebaseSafeUserKey(normalized.ifEmpty { name ?: "unknown" })
    }

    fun sanitizeChatFileName(name: String): String {
        return name
            .replace(Regex("[\\\\/#?%*:|\"<>]"), "_")
            .replace(Regex("\\s+"), "_")
            .ifEmpty { "file_${System.currentTimeMillis()}" }
    }
}
