package com.bhavishya.messenger.data

import android.content.Context
import android.os.Build
import com.bhavishya.messenger.core.CryptoManager
import com.bhavishya.messenger.core.StringNormalizer
import com.bhavishya.messenger.data.model.BetterUiConfig
import com.bhavishya.messenger.data.model.ChatMessage
import com.bhavishya.messenger.data.model.PrivateChannelSession
import com.bhavishya.messenger.data.model.UserSession
import com.bhavishya.messenger.data.model.UserSettingsData
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import javax.crypto.SecretKey

@Serializable
data class ToroshiaDailyCache(
    val dateKey: String = "",
    val messages: List<String> = emptyList(),
    val questions: List<String> = emptyList()
)

class PreferencesManager(private val context: Context) {

    private val prefs = context.getSharedPreferences("bhavishya_messenger_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val profileCacheDir: File by lazy {
        File(context.cacheDir, "profiles").apply { mkdirs() }
    }

    fun getOrCreateDeviceId(): String {
        val existing = prefs.getString("chat_device_id", null)
        if (!existing.isNullOrBlank()) return existing
        val model = (Build.MODEL ?: "Android").replace(Regex("[^A-Za-z0-9]"), "").take(16)
        val created = "android_${model}_${UUID.randomUUID().toString().take(12)}"
        prefs.edit().putString("chat_device_id", created).apply()
        return created
    }

    fun getDeviceLabel(): String {
        val mfg = (Build.MANUFACTURER ?: "").trim().replaceFirstChar { it.uppercase() }
        val model = (Build.MODEL ?: "Android").trim()
        val combined = if (model.startsWith(mfg, ignoreCase = true)) model else "$mfg $model"
        return combined.ifBlank { "Android App" }.take(60)
    }

    fun getOrCreateUserId(username: String): String {
        val key = "chat_userId_$username"
        val existing = prefs.getString(key, null)
        if (!existing.isNullOrBlank()) return existing
        val created = "user_${System.currentTimeMillis()}_${UUID.randomUUID().toString().replace("-", "").take(9)}"
        prefs.edit().putString(key, created).apply()
        return created
    }

    fun associateUserId(username: String, userId: String) {
        if (username.isBlank() || userId.isBlank()) return
        prefs.edit().putString("chat_userId_$username", userId).apply()
    }

    fun saveSession(session: UserSession) {
        prefs.edit()
            .putString("chat_username", session.username)
            .putString("chat_userId_${session.username}", session.userId)
            .putBoolean("user_is_admin", session.isAdmin)
            .putString("user_channel", session.userChannel)
            .putString("previous_user_channel", session.previousNonPrivateChannel)
            .putBoolean("valid_session", true)
            .apply()
    }

    fun getSavedSession(): UserSession? {
        if (!prefs.getBoolean("valid_session", false)) return null
        val username = prefs.getString("chat_username", null)?.takeIf { it.isNotBlank() } ?: return null
        val userId = getOrCreateUserId(username)
        val isAdmin = prefs.getBoolean("user_is_admin", false)
        val channel = prefs.getString("user_channel", "general") ?: "general"
        val prevChannel = prefs.getString("previous_user_channel", "general") ?: "general"
        return UserSession(
            username = username,
            userId = userId,
            isAdmin = isAdmin,
            userChannel = channel,
            previousNonPrivateChannel = prevChannel
        )
    }

    fun updateUsernameInSession(newUsername: String) {
        val oldId = prefs.getString("chat_username", null)?.let { prefs.getString("chat_userId_$it", null) }
        val editor = prefs.edit().putString("chat_username", newUsername)
        if (!oldId.isNullOrBlank()) {
            editor.putString("chat_userId_$newUsername", oldId)
        }
        editor.apply()
    }

    fun updateChannelInSession(channel: String) {
        val editor = prefs.edit().putString("user_channel", channel)
        if (!StringNormalizer.isPrivateChannelId(channel)) {
            editor.putString("previous_user_channel", channel)
        }
        editor.apply()
    }

    fun clearSession() {
        val currentUser = prefs.getString("chat_username", null)
        val editor = prefs.edit()
            .remove("chat_username")
            .remove("user_is_admin")
            .remove("user_channel")
            .putBoolean("valid_session", false)
        if (!currentUser.isNullOrBlank()) {
            editor.remove("chat_cache_session_key_${StringNormalizer.getFirebaseSafeUserKey(currentUser)}")
        }
        editor.apply()
    }

    fun saveChatCacheSessionKey(username: String, key: SecretKey) {
        val safeKey = StringNormalizer.getFirebaseSafeUserKey(username)
        prefs.edit().putString("chat_cache_session_key_$safeKey", CryptoManager.exportChatCacheKey(key)).apply()
    }

    fun getChatCacheSessionKey(username: String): SecretKey? {
        val safeKey = StringNormalizer.getFirebaseSafeUserKey(username)
        val encoded = prefs.getString("chat_cache_session_key_$safeKey", null) ?: return null
        return CryptoManager.importChatCacheKey(encoded)
    }

    fun getPrivateOtpCooldownUntil(channelId: String, purpose: String): Long {
        return prefs.getLong("private_channel_${channelId}_${purpose}_otp_resend_until", 0L)
    }

    fun setPrivateOtpCooldownUntil(channelId: String, purpose: String, untilMs: Long) {
        prefs.edit().putLong("private_channel_${channelId}_${purpose}_otp_resend_until", untilMs).apply()
    }

    fun savePrivateChannelSession(session: PrivateChannelSession) {
        val prefix = "private_channel_${session.channelId}_"
        prefs.edit()
            .putString("${prefix}token", session.roomToken)
            .putString("${prefix}key", session.roomKeyBase64Url)
            .putString("${prefix}warning", session.warning)
            .apply()
    }

    fun getPrivateChannelSession(channelId: String): PrivateChannelSession? {
        val prefix = "private_channel_${channelId}_"
        val token = prefs.getString("${prefix}token", null) ?: return null
        val key = prefs.getString("${prefix}key", null) ?: return null
        val warning = prefs.getString("${prefix}warning", null)
        return PrivateChannelSession(channelId, token, key, warning)
    }

    fun clearPrivateChannelSession(channelId: String) {
        val prefix = "private_channel_${channelId}_"
        prefs.edit()
            .remove("${prefix}token")
            .remove("${prefix}key")
            .remove("${prefix}warning")
            .apply()
    }

    fun isCurrentDeviceNotificationsEnabled(): Boolean =
        prefs.getBoolean("current_device_notifications", true)

    fun setCurrentDeviceNotificationsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("current_device_notifications", enabled).apply()
    }

    fun hasRequestedNotificationPermission(): Boolean =
        prefs.getBoolean("notification_permission_requested", false)

    fun markNotificationPermissionRequested() {
        prefs.edit().putBoolean("notification_permission_requested", true).apply()
    }

    fun saveCachedUserSettings(username: String, settings: UserSettingsData) {
        val safeKey = StringNormalizer.getFirebaseSafeUserKey(username)
        if (settings.profileImage.isNotBlank()) {
            saveCachedProfileImage(safeKey, settings.profileImage)
        }
        // Keep SharedPreferences XML lean by stripping large inline data URIs (stored in profile cache dir)
        val compact = if (settings.profileImage.startsWith("data:") && settings.profileImage.length > 4096) {
            settings.copy(profileImage = "")
        } else settings
        prefs.edit().putString("user_settings_$safeKey", json.encodeToString(compact)).apply()
    }

    fun getCachedUserSettings(username: String): UserSettingsData {
        val safeKey = StringNormalizer.getFirebaseSafeUserKey(username)
        val raw = prefs.getString("user_settings_$safeKey", null)
        val base = if (raw != null) runCatching { json.decodeFromString<UserSettingsData>(raw) }.getOrDefault(UserSettingsData()) else UserSettingsData()
        val cachedImg = getCachedProfileImage(safeKey)
        return if (base.profileImage.isBlank() && !cachedImg.isNullOrBlank()) {
            base.copy(profileImage = cachedImg)
        } else base
    }

    fun saveCachedProfileImage(usernameOrSafeKey: String, imageUrlOrData: String?) {
        val safeKey = StringNormalizer.getFirebaseSafeUserKey(usernameOrSafeKey)
        val file = File(profileCacheDir, "$safeKey.txt")
        if (imageUrlOrData.isNullOrBlank()) {
            runCatching { if (file.exists()) file.delete() }
            prefs.edit().remove("profile_image_$safeKey").apply()
            return
        }
        if (imageUrlOrData.length > 4096) {
            runCatching { file.writeText(imageUrlOrData, Charsets.UTF_8) }
            prefs.edit().putString("profile_image_$safeKey", "__FILE__").apply()
        } else {
            runCatching { if (file.exists()) file.delete() }
            prefs.edit().putString("profile_image_$safeKey", imageUrlOrData).apply()
        }
    }

    fun getCachedProfileImage(usernameOrSafeKey: String): String? {
        val safeKey = StringNormalizer.getFirebaseSafeUserKey(usernameOrSafeKey)
        val stored = prefs.getString("profile_image_$safeKey", null) ?: return null
        if (stored == "__FILE__") {
            val file = File(profileCacheDir, "$safeKey.txt")
            return runCatching { if (file.exists()) file.readText(Charsets.UTF_8).takeIf { it.isNotBlank() } else null }.getOrNull()
        }
        return stored.takeIf { it.isNotBlank() }
    }

    fun getRecentReactions(): List<String> {
        val raw = prefs.getString("recent_reactions", null)
        if (raw.isNullOrBlank()) return listOf("👍", "❤️", "😂", "😮", "😢", "🙏", "🔥", "👏")
        return runCatching { json.decodeFromString<List<String>>(raw) }
            .getOrDefault(listOf("👍", "❤️", "😂", "😮", "😢", "🙏", "🔥", "👏"))
    }

    fun saveRecentReaction(emoji: String) {
        val list = getRecentReactions().toMutableList()
        list.remove(emoji)
        list.add(0, emoji)
        prefs.edit().putString("recent_reactions", json.encodeToString(list.take(12))).apply()
    }

    // ---- Encrypted Chat Cache (latest 200 messages) ----

    fun saveEncryptedChatCache(username: String, channel: String, messages: List<ChatMessage>, key: SecretKey?) {
        if (key == null || StringNormalizer.isPrivateChannelId(channel)) return
        runCatching {
            val latest = messages.filter { !it.isGhost }.takeLast(200)
            val payloadJson = json.encodeToString(latest)
            val encrypted = CryptoManager.encryptCacheString(payloadJson, key)
            val storageKey = "chat_cache_${StringNormalizer.getFirebaseSafeUserKey(username)}_$channel"
            prefs.edit()
                .putString("${storageKey}_iv", encrypted.iv)
                .putString("${storageKey}_data", encrypted.payload)
                .apply()
        }
    }

    fun loadEncryptedChatCache(username: String, channel: String, key: SecretKey?): List<ChatMessage> {
        if (key == null || StringNormalizer.isPrivateChannelId(channel)) return emptyList()
        val storageKey = "chat_cache_${StringNormalizer.getFirebaseSafeUserKey(username)}_$channel"
        val iv = prefs.getString("${storageKey}_iv", null) ?: return emptyList()
        val data = prefs.getString("${storageKey}_data", null) ?: return emptyList()
        return runCatching {
            val decrypted = CryptoManager.decryptCacheString(iv, data, key)
            json.decodeFromString<List<ChatMessage>>(decrypted)
        }.getOrDefault(emptyList())
    }

    fun clearAllChatCaches() {
        val editor = prefs.edit()
        prefs.all.keys
            .filter { it.startsWith("chat_cache_") || it.startsWith("toroshia_cache_") }
            .forEach { editor.remove(it) }
        editor.apply()
    }

    // ---- Recent chat visits ----

    fun getRecentChatVisits(username: String): Map<String, Long> {
        val key = "recent_visits_${StringNormalizer.getFirebaseSafeUserKey(username)}"
        val raw = prefs.getString(key, null) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, Long>>(raw) }.getOrDefault(emptyMap())
    }

    fun saveRecentChatVisit(currentUsername: String, targetUsername: String, timestamp: Long = System.currentTimeMillis()) {
        val key = "recent_visits_${StringNormalizer.getFirebaseSafeUserKey(currentUsername)}"
        val map = getRecentChatVisits(currentUsername).toMutableMap()
        map[targetUsername] = maxOf(map[targetUsername] ?: 0L, timestamp)
        prefs.edit().putString(key, json.encodeToString(map)).apply()
    }

    // ---- Toroshia / Bug Mode ----

    fun getToroshiaIntroViews(username: String): Int =
        prefs.getInt("toroshia_intro_views_${StringNormalizer.getFirebaseSafeUserKey(username)}", 0)

    fun incrementToroshiaIntroViews(username: String): Int {
        val key = "toroshia_intro_views_${StringNormalizer.getFirebaseSafeUserKey(username)}"
        val next = prefs.getInt(key, 0) + 1
        prefs.edit().putInt(key, next).apply()
        return next
    }

    fun hasShownToroshiaIntroLifetime(username: String): Boolean =
        prefs.getBoolean("toroshia_intro_lifetime_v2_${StringNormalizer.getFirebaseSafeUserKey(username)}", false)

    fun markToroshiaIntroShownLifetime(username: String) {
        prefs.edit().putBoolean("toroshia_intro_lifetime_v2_${StringNormalizer.getFirebaseSafeUserKey(username)}", true).apply()
    }

    fun saveToroshiaCache(username: String, cache: ToroshiaDailyCache, key: SecretKey?) {
        val storageKey = "toroshia_cache_${StringNormalizer.getFirebaseSafeUserKey(username)}"
        val encoded = json.encodeToString(cache)
        if (key != null) {
            val enc = CryptoManager.encryptCacheString(encoded, key)
            prefs.edit()
                .putString("${storageKey}_iv", enc.iv)
                .putString("${storageKey}_data", enc.payload)
                .apply()
        } else {
            prefs.edit().putString("${storageKey}_plain", encoded).apply()
        }
    }

    fun loadToroshiaCache(username: String, key: SecretKey?): ToroshiaDailyCache? {
        val storageKey = "toroshia_cache_${StringNormalizer.getFirebaseSafeUserKey(username)}"
        if (key != null) {
            val iv = prefs.getString("${storageKey}_iv", null)
            val data = prefs.getString("${storageKey}_data", null)
            if (iv != null && data != null) {
                return runCatching {
                    val plain = CryptoManager.decryptCacheString(iv, data, key)
                    json.decodeFromString<ToroshiaDailyCache>(plain)
                }.getOrNull()
            }
        }
        val plainFallback = prefs.getString("${storageKey}_plain", null) ?: return null
        return runCatching { json.decodeFromString<ToroshiaDailyCache>(plainFallback) }.getOrNull()
    }

    fun clearToroshiaCache(username: String) {
        val storageKey = "toroshia_cache_${StringNormalizer.getFirebaseSafeUserKey(username)}"
        prefs.edit()
            .remove("${storageKey}_iv")
            .remove("${storageKey}_data")
            .remove("${storageKey}_plain")
            .apply()
    }
}
